package com.trailnav.offline.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.trailnav.offline.TrailNavApp
import com.trailnav.offline.service.LocationTrackingService

/**
 * Android Auto CarAppService declared with CATEGORY_NAVIGATION_APP in AndroidManifest.xml.
 */
class TrailNavCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(): Session {
        return TrailNavCarSession()
    }
}

class TrailNavCarSession : Session(), DefaultLifecycleObserver {

    private var surfaceRenderer: CarMapSurfaceRenderer? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        (carContext.applicationContext as? TrailNavApp)?.isAndroidAutoSessionActive = true
    }

    override fun onDestroy(owner: LifecycleOwner) {
        (carContext.applicationContext as? TrailNavApp)?.isAndroidAutoSessionActive = false
        surfaceRenderer = null
    }

    override fun onCreateScreen(intent: Intent): Screen {
        val app = carContext.applicationContext as TrailNavApp
        app.isAndroidAutoSessionActive = true
        val repo = app.repository

        // Ensure foreground GNSS monitoring is active while projected to Android Auto
        val hasLocation = ContextCompat.checkSelfPermission(
            carContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                carContext,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        if (hasLocation) {
            runCatching { LocationTrackingService.startMonitoring(carContext) }
        }

        val renderer = CarMapSurfaceRenderer(carContext, repo).also {
            lifecycle.addObserver(it)
            it.attachToHost()
            surfaceRenderer = it
        }

        return TrailNavCarScreen(
            carContext = carContext,
            repository = repo,
            surfaceRenderer = renderer
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Force a fresh template invalidation whenever Android Auto brings TrailNav back to focus
        runCatching {
            val sm = carContext.getCarService(ScreenManager::class.java)
            if (sm.stackSize > 0) {
                sm.top.invalidate()
            }
        }
    }
}
