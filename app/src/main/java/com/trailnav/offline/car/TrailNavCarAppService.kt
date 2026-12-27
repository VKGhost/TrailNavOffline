package com.trailnav.offline.car

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.core.content.ContextCompat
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

class TrailNavCarSession : Session() {

    private var surfaceRenderer: CarMapSurfaceRenderer? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val repo = (carContext.applicationContext as TrailNavApp).repository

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
}
