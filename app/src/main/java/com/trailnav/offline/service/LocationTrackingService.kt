package com.trailnav.offline.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.trailnav.offline.R
import com.trailnav.offline.TrailNavApp
import com.trailnav.offline.data.repository.TrailRepository
import com.trailnav.offline.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

/**
 * Persistent foreground location service (foregroundServiceType="location") that keeps
 * GNSS telemetry streaming and logs track points to Room SQLite even when the screen
 * sleeps or while projected to Android Auto.
 */
class LocationTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: TrailRepository
    private var locationManager: LocationManager? = null
    private var fusedClient: FusedLocationProviderClient? = null
    private var isLocationStarted = false
    private var lastNotificationUpdateMs = 0L
    private var lastAcceptedElapsedNanos = 0L
    private var lastAcceptedAccuracyMeters = Float.MAX_VALUE

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val best = result.locations.maxByOrNull { it.elapsedRealtimeNanos } ?: result.lastLocation
            best?.let { handleNewLocation(it) }
        }
    }

    private val legacyListener = LocationListener { location ->
        handleNewLocation(location)
    }

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        repository = (application as TrailNavApp).repository
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!hasLocationPermission()) {
            Log.w(TAG, "Location permission not granted; stopping LocationTrackingService")
            stopSelf()
            return START_NOT_STICKY
        }

        promoteToForeground(isRecording = repository.telemetry.value.isRecording)
        startLocationUpdates()

        when (intent?.action) {
            ACTION_START_RECORDING -> {
                serviceScope.launch {
                    repository.startNewRecordingTrack()
                    updateNotification(force = true)
                }
            }
            ACTION_STOP_RECORDING -> {
                serviceScope.launch {
                    repository.stopRecordingTrack()
                    updateNotification(force = true)
                }
            }
            ACTION_TOGGLE_RECORDING -> {
                serviceScope.launch {
                    if (repository.telemetry.value.isRecording) {
                        repository.stopRecordingTrack()
                    } else {
                        repository.startNewRecordingTrack()
                    }
                    updateNotification(force = true)
                }
            }
            ACTION_STOP_SERVICE -> {
                quitServiceCleanly(terminateProcess = true)
                return START_NOT_STICKY
            }
            else -> {
                serviceScope.launch {
                    repository.resumeExistingRecordingIfAny()
                    updateNotification(force = true)
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "App task swiped away; shutting down LocationTrackingService and app process")
        quitServiceCleanly(terminateProcess = true)
        super.onTaskRemoved(rootIntent)
    }

    private fun quitServiceCleanly(terminateProcess: Boolean = false) {
        isServiceRunning = false
        stopLocationUpdates()
        runCatching {
            runBlocking(Dispatchers.IO) {
                repository.stopRecordingTrack()
            }
        }
        runCatching { repository.shutdown() }
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        }
        stopSelf()
        if (terminateProcess) {
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isServiceRunning) {
                    Process.killProcess(Process.myPid())
                }
            }, 150L)
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        stopLocationUpdates()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFICATION_ID)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        if (isLocationStarted || !hasLocationPermission()) return
        isLocationStarted = true

        // 1. Seed immediately with last known location from LocationManager if available
        try {
            val providers = locationManager?.getProviders(true).orEmpty()
            val bestLast = providers
                .mapNotNull { runCatching { locationManager?.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
            if (bestLast != null) {
                handleNewLocation(bestLast, recordPoint = false)
            }
        } catch (e: Exception) {
            Log.w(TAG, "LastKnownLocation unavailable: ${e.message}")
        }

        // 2. Register FusedLocationProviderClient with zero batching for rapid turn-by-turn updates
        var fusedOk = false
        try {
            val client = LocationServices.getFusedLocationProviderClient(this)
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
                .setMinUpdateIntervalMillis(250L)
                .setMaxUpdateDelayMillis(0L)
                .setMinUpdateDistanceMeters(0f)
                .setGranularity(Granularity.GRANULARITY_FINE)
                .setWaitForAccurateLocation(false)
                .build()
            client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            fusedClient = client
            fusedOk = true
            Log.i(TAG, "FusedLocationProviderClient high-rate updates started (500ms / 0m)")
        } catch (e: Exception) {
            Log.w(TAG, "FusedLocationProvider unavailable (${e.message}); relying on LocationManager")
        }

        // 3. Always register native GPS_PROVIDER at 500ms/0m so every 1Hz+ GNSS epoch arrives immediately
        try {
            val lm = locationManager
            if (lm != null) {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        500L,
                        0f,
                        legacyListener,
                        Looper.getMainLooper()
                    )
                }
                if (!fusedOk && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        2000L,
                        0f,
                        legacyListener,
                        Looper.getMainLooper()
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "LocationManager registration error: ${e.message}")
        }
    }

    private fun stopLocationUpdates() {
        if (!isLocationStarted) return
        isLocationStarted = false
        runCatching { fusedClient?.removeLocationUpdates(fusedCallback) }
        runCatching { locationManager?.removeUpdates(legacyListener) }
    }

    private fun handleNewLocation(location: Location, recordPoint: Boolean = true) {
        if (!location.latitude.isFinite() || !location.longitude.isFinite()) return

        val elapsedNanos = location.elapsedRealtimeNanos
        val accuracy = if (location.hasAccuracy()) location.accuracy else null

        // Arbitrate between Fused and raw GPS_PROVIDER using monotonic hardware timestamps
        // so a delayed/smoothed fix never overwrites a fresher, more accurate GNSS fix.
        if (recordPoint && elapsedNanos > 0L && lastAcceptedElapsedNanos > 0L) {
            val ageDiffNanos = elapsedNanos - lastAcceptedElapsedNanos
            // Reject stale fixes (>250ms older than latest accepted fix)
            if (ageDiffNanos < -250_000_000L) return
            // Within the same epoch (<300ms), reject significantly worse accuracy
            if (ageDiffNanos < 300_000_000L &&
                accuracy != null &&
                lastAcceptedAccuracyMeters.isFinite() &&
                accuracy > lastAcceptedAccuracyMeters * 2.0f + 12f
            ) {
                return
            }
            // Reject coarse spikes (>120m) when we already have a fresh accurate fix (<25m within 3s)
            if (ageDiffNanos < 3_000_000_000L &&
                accuracy != null &&
                accuracy > 120f &&
                lastAcceptedAccuracyMeters < 25f
            ) {
                return
            }
        }
        if (elapsedNanos > 0L) {
            lastAcceptedElapsedNanos = maxOf(lastAcceptedElapsedNanos, elapsedNanos)
        }
        if (accuracy != null && accuracy.isFinite()) {
            lastAcceptedAccuracyMeters = accuracy
        }

        val altitude = if (location.hasAltitude()) location.altitude else null
        val speed = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else 0f
        val bearing = if (location.hasBearing()) location.bearing else null
        val timestamp = if (location.time > 0L) location.time else System.currentTimeMillis()

        repository.updateLocationTelemetry(
            latitude = location.latitude,
            longitude = location.longitude,
            altitudeMeters = altitude,
            speedMps = speed,
            accuracyMeters = accuracy,
            bearingDegrees = bearing,
            provider = location.provider ?: "GNSS",
            timestampMillis = timestamp
        )

        if (recordPoint && repository.telemetry.value.isRecording) {
            serviceScope.launch {
                repository.appendRecordingPoint(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    altitudeMeters = altitude,
                    speedMps = speed,
                    accuracyMeters = accuracy,
                    timestampMillis = timestamp
                )
            }
        }
        updateNotification(force = false)
    }

    private fun promoteToForeground(isRecording: Boolean) {
        val notification = buildNotification(isRecording)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to promote LocationTrackingService to foreground: ${e.message}")
        }
    }

    private fun updateNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdateMs < 3000L) return
        lastNotificationUpdateMs = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(repository.telemetry.value.isRecording))
    }

    private fun buildNotification(isRecording: Boolean): Notification {
        val state = repository.telemetry.value
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LocationTrackingService::class.java).apply {
                action = if (isRecording) ACTION_STOP_RECORDING else ACTION_START_RECORDING
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopServiceIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LocationTrackingService::class.java).apply {
                action = ACTION_STOP_SERVICE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val km = state.recordedDistanceMeters / 1000.0
        val kmh = state.speedMps * 3.6f
        val title = if (isRecording) "Recording GPX Track" else "TrailNav GNSS Active"
        val content = if (isRecording) {
            String.format(Locale.US, "%.2f km • %.1f km/h • %d pts", km, kmh, state.recordedPointsCount)
        } else if (state.hasFix) {
            String.format(Locale.US, "%.5f, %.5f • %.1f km/h", state.latitude, state.longitude, kmh)
        } else {
            "Acquiring offline GNSS fix..."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_arrow)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setContentIntent(openAppIntent)
            .addAction(
                if (isRecording) R.drawable.ic_car_stop else R.drawable.ic_car_record,
                if (isRecording) "Stop Track" else "Record GPX",
                toggleIntent
            )
            .addAction(
                R.drawable.ic_car_close,
                "Quit",
                stopServiceIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_tracking),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_tracking_desc)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "LocationTrackingService"
        private const val CHANNEL_ID = "trailnav_gnss_channel"
        private const val NOTIFICATION_ID = 1042

        @Volatile
        private var isServiceRunning = false

        const val ACTION_START_MONITORING = "com.vkghost.trailnavoffline.action.START_MONITORING"
        const val ACTION_START_RECORDING = "com.vkghost.trailnavoffline.action.START_RECORDING"
        const val ACTION_STOP_RECORDING = "com.vkghost.trailnavoffline.action.STOP_RECORDING"
        const val ACTION_TOGGLE_RECORDING = "com.vkghost.trailnavoffline.action.TOGGLE_RECORDING"
        const val ACTION_STOP_SERVICE = "com.vkghost.trailnavoffline.action.STOP_SERVICE"

        fun startMonitoring(context: Context) {
            dispatchAction(context, ACTION_START_MONITORING)
        }

        fun startRecording(context: Context) {
            dispatchAction(context, ACTION_START_RECORDING)
        }

        fun stopRecording(context: Context) {
            dispatchAction(context, ACTION_STOP_RECORDING)
        }

        fun toggleRecording(context: Context) {
            dispatchAction(context, ACTION_TOGGLE_RECORDING)
        }

        private fun dispatchAction(context: Context, action: String) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, LocationTrackingService::class.java).apply {
                this.action = action
            }
            val started = try {
                if (isServiceRunning) {
                    appContext.startService(intent)
                } else {
                    ContextCompat.startForegroundService(appContext, intent)
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to dispatch $action to LocationTrackingService: ${e.message}")
                false
            }

            if (!started) {
                val repo = (appContext as? TrailNavApp)?.repository ?: return
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    when (action) {
                        ACTION_START_RECORDING -> repo.startNewRecordingTrack()
                        ACTION_STOP_RECORDING -> repo.stopRecordingTrack()
                        ACTION_TOGGLE_RECORDING -> {
                            if (repo.telemetry.value.isRecording) {
                                repo.stopRecordingTrack()
                            } else {
                                repo.startNewRecordingTrack()
                            }
                        }
                    }
                }
            }
        }
    }
}
