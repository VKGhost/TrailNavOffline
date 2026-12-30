package com.trailnav.offline.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trailnav.offline.R
import com.trailnav.offline.TrailNavApp
import com.trailnav.offline.data.model.AppLocaleHelper
import com.trailnav.offline.data.model.LocalAppContext
import com.trailnav.offline.data.model.NavigationViewMode
import com.trailnav.offline.data.model.tr
import com.trailnav.offline.ui.components.ControlSheetContent
import com.trailnav.offline.ui.components.DrivingModeHud
import com.trailnav.offline.ui.components.HudOverlay
import com.trailnav.offline.ui.components.MapLibreView
import com.trailnav.offline.ui.components.RoutePreviewOverlay
import com.trailnav.offline.ui.theme.TrailNavTheme
import com.trailnav.offline.ui.theme.TrailSurface
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            TrailNavTheme {
                val settings by viewModel.settings.collectAsStateWithLifecycle()

                // Apply FLAG_KEEP_SCREEN_ON and Screen Brightness Lock to Activity Window
                LaunchedEffect(settings.keepScreenOn, settings.brightnessLockEnabled, settings.lockedBrightness) {
                    if (settings.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    val attrs = window.attributes
                    attrs.screenBrightness = if (settings.brightnessLockEnabled) {
                        settings.lockedBrightness.coerceIn(0.15f, 1.0f)
                    } else {
                        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    window.attributes = attrs
                }

                val localizedContext = remember(settings.appLanguageCode) {
                    AppLocaleHelper.localizedContext(this@MainActivity, settings.appLanguageCode)
                }

                CompositionLocalProvider(LocalAppContext provides localizedContext) {
                    TrailNavMainScreen(
                        viewModel = viewModel,
                        hasLocationPermission = { hasFineOrCoarseLocation() },
                        onPersistTreePermission = { uri ->
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    private fun hasFineOrCoarseLocation(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrailNavMainScreen(
    viewModel: MainViewModel,
    hasLocationPermission: () -> Boolean,
    onPersistTreePermission: (android.net.Uri) -> Unit
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeDestination by viewModel.activeDestination.collectAsStateWithLifecycle()
    val activeRoute by viewModel.activeRoute.collectAsStateWithLifecycle()
    val routePreview by viewModel.routePreview.collectAsStateWithLifecycle()
    val isComputingRoute by viewModel.isComputingRoute.collectAsStateWithLifecycle()
    val navigationMode by viewModel.navigationMode.collectAsStateWithLifecycle()
    val liveNavigation by viewModel.liveNavigation.collectAsStateWithLifecycle()
    val addressResults by viewModel.addressResults.collectAsStateWithLifecycle()
    val isSearchingAddress by viewModel.isSearchingAddress.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val renderableTracks by viewModel.renderableTracks.collectAsStateWithLifecycle()
    val waypoints by viewModel.waypoints.collectAsStateWithLifecycle()
    val mapPacks by viewModel.mapPacks.collectAsStateWithLifecycle()
    val activeMapPacks by viewModel.activeMapPacks.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val mapUpdateState by viewModel.mapUpdateState.collectAsStateWithLifecycle()
    val styleJson by viewModel.mapStyleJson.collectAsStateWithLifecycle()

    val activeMapsLabel = when (activeMapPacks.size) {
        0 -> null
        1 -> activeMapPacks.first().name
        else -> "${activeMapPacks.size} Merged Maps Active"
    }

    var locationGranted by remember { mutableStateOf(hasLocationPermission()) }
    var followGps by remember { mutableStateOf(true) }
    var showControlSheet by remember { mutableStateOf(false) }
    var controlSheetTab by remember { mutableIntStateOf(0) }
    var showQuickWaypointDialog by remember { mutableStateOf(false) }
    var longPressedPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var mapCenter by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

    val context = LocalContext.current
    var previousCrashLog by remember {
        mutableStateOf((context.applicationContext as? TrailNavApp)?.consumeLastCrashLog())
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        locationGranted = granted
        if (granted) {
            viewModel.startLocationMonitoring()
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            onPersistTreePermission(treeUri)
            viewModel.scanSafFolder(treeUri)
        }
    }

    val mapFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            viewModel.importMapFile(fileUri)
        }
    }

    val gpxFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { fileUri ->
        if (fileUri != null) {
            viewModel.importGpxFile(fileUri)
        }
    }

    fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    LaunchedEffect(Unit) {
        if (locationGranted) {
            viewModel.startLocationMonitoring()
        } else {
            requestPermissions()
        }
    }

    LaunchedEffect(viewModel.statusMessages) {
        viewModel.statusMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            MapLibreView(
                styleJson = styleJson,
                telemetry = telemetry,
                tracks = renderableTracks,
                waypoints = waypoints,
                connectWaypointsAsRoute = settings.connectWaypointsAsRoute,
                activeDestination = activeDestination,
                activeRoute = activeRoute,
                routePreview = routePreview,
                liveNavigation = liveNavigation,
                navigationMode = navigationMode,
                followGps = followGps,
                cameraCommands = viewModel.cameraCommands,
                onUserPanMap = { followGps = false },
                onMapCenterChanged = { lat, lon -> mapCenter = lat to lon },
                onMapLongClick = { lat, lon -> longPressedPoint = lat to lon },
                onMapReady = { mapRef = it },
                modifier = Modifier.fillMaxSize()
            )

            if (routePreview != null && activeDestination != null) {
                RoutePreviewOverlay(
                    preview = routePreview!!,
                    unitSystem = settings.unitSystem,
                    onSelectRoute = { idx -> viewModel.selectPreviewRoute(idx) },
                    onStartNow = {
                        followGps = true
                        viewModel.confirmRoutePreview()
                    },
                    onCancel = { viewModel.clearDestination() }
                )
            } else if (navigationMode == NavigationViewMode.DRIVING && activeDestination != null) {
                DrivingModeHud(
                    telemetry = telemetry,
                    settings = settings,
                    destination = activeDestination!!,
                    liveNav = liveNavigation,
                    isComputingRoute = isComputingRoute,
                    waypointCount = waypoints.count { it.visible },
                    followGps = followGps,
                    onSwitchToOverview = {
                        followGps = false
                        viewModel.setNavigationMode(NavigationViewMode.OVERVIEW)
                    },
                    onRecenter = { followGps = true },
                    onOpenMenu = {
                        controlSheetTab = 1
                        showControlSheet = true
                    },
                    onToggleRecording = {
                        if (locationGranted) {
                            viewModel.toggleRecording()
                        } else {
                            requestPermissions()
                        }
                    },
                    onToggleVoiceNavigation = { viewModel.toggleVoiceNavigation() },
                    onNextWaypoint = {
                        followGps = true
                        viewModel.advanceToNextWaypoint()
                    },
                    onExitNavigation = {
                        viewModel.clearDestination()
                    }
                )
            } else {
                HudOverlay(
                    telemetry = telemetry,
                    settings = settings,
                    activePackName = activeMapsLabel,
                    activeDestination = activeDestination,
                    activeRoute = activeRoute,
                    isComputingRoute = isComputingRoute,
                    addressResults = addressResults,
                    isSearchingAddress = isSearchingAddress,
                    waypointCount = waypoints.count { it.visible },
                    followGps = followGps,
                    hasLocationPermission = locationGranted,
                    onOpenDrawer = {
                        controlSheetTab = 0
                        showControlSheet = true
                    },
                    onOpenNavigate = {
                        controlSheetTab = 1
                        showControlSheet = true
                    },
                    onSearchAddress = { query ->
                        viewModel.searchAddress(query)
                    },
                    onClearAddressResults = {
                        viewModel.clearAddressResults()
                    },
                    onSetDestination = { name, lat, lon, wptId ->
                        followGps = true
                        viewModel.setDestination(name, lat, lon, wptId)
                    },
                    onSaveSearchResultAsWaypoint = { res ->
                        viewModel.addWaypointAt(
                            name = res.title,
                            category = "Destination",
                            latitude = res.latitude,
                            longitude = res.longitude,
                            elevationMeters = null,
                            description = res.subtitle
                        )
                    },
                    onStartDrivingView = {
                        followGps = true
                        viewModel.setNavigationMode(NavigationViewMode.DRIVING)
                    },
                    onNextWaypoint = {
                        followGps = true
                        viewModel.advanceToNextWaypoint()
                    },
                    onClearDestination = { viewModel.clearDestination() },
                    onToggleRecording = {
                        if (locationGranted) {
                            viewModel.toggleRecording()
                        } else {
                            requestPermissions()
                        }
                    },
                    onRecenter = {
                        followGps = true
                        viewModel.recenterOnGps()
                    },
                    onZoomIn = { mapRef?.animateCamera(CameraUpdateFactory.zoomIn(), 250) },
                    onZoomOut = { mapRef?.animateCamera(CameraUpdateFactory.zoomOut(), 250) },
                    onToggleKeepScreenOn = { viewModel.updateKeepScreenOn(!settings.keepScreenOn) },
                    onQuickWaypoint = { showQuickWaypointDialog = true },
                    onRequestLocationPermission = { requestPermissions() }
                )
            }
        }
    }

    if (showControlSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        fun dismissSheetSafely() {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            coroutineScope.launch {
                runCatching { sheetState.hide() }
                showControlSheet = false
            }
        }

        ModalBottomSheet(
            onDismissRequest = { dismissSheetSafely() },
            sheetState = sheetState,
            containerColor = TrailSurface
        ) {
            ControlSheetContent(
                initialTab = controlSheetTab,
                telemetry = telemetry,
                settings = settings,
                activeDestination = activeDestination,
                activeRoute = activeRoute,
                isComputingRoute = isComputingRoute,
                addressResults = addressResults,
                isSearchingAddress = isSearchingAddress,
                mapPacks = mapPacks,
                downloadStates = downloadStates,
                mapUpdateState = mapUpdateState,
                tracks = tracks,
                waypoints = waypoints,
                onPickSafFolder = { safFolderLauncher.launch(null) },
                onPickMapFile = { mapFileLauncher.launch(arrayOf("*/*")) },
                onFocusMapPack = {
                    followGps = false
                    viewModel.focusMapPack(it)
                    dismissSheetSafely()
                },
                onDeleteMapPack = { viewModel.deleteMapPack(it) },
                onUpdateAllMaps = { viewModel.updateAllInstalledMaps() },
                onUpdateSingleMapPack = { viewModel.updateSingleMapPack(it) },
                onCancelMapUpdates = { viewModel.cancelMapUpdates() },
                onStartOrResumeDownload = { viewModel.startOrResumeDownload(it) },
                onStartOrResumeRegionDownload = { region, detail ->
                    viewModel.startOrResumeRegionDownload(region, detail)
                },
                onDownloadTrailDetailHere = {
                    val center = mapCenter ?: (telemetry.latitude to telemetry.longitude)
                    viewModel.downloadTrailDetailAround("Map Area", center.first, center.second, 28.0)
                },
                onDownloadTrailDetailDestination = {
                    activeDestination?.let { dest ->
                        viewModel.downloadTrailDetailAround(dest.name, dest.latitude, dest.longitude, 28.0)
                    }
                },
                onCancelRegionDownload = { viewModel.cancelRegionDownload(it) },
                onPauseDownload = { viewModel.pauseDownload(it) },
                onSearchAddress = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    viewModel.searchAddress(it)
                },
                onSetDestination = { name, lat, lon, wptId ->
                    followGps = true
                    dismissSheetSafely()
                    viewModel.setDestination(name, lat, lon, wptId)
                },
                onClearDestination = { viewModel.clearDestination() },
                onNextWaypoint = {
                    followGps = false
                    viewModel.advanceToNextWaypoint()
                },
                onImportGpx = { gpxFileLauncher.launch(arrayOf("*/*")) },
                onToggleTrackVisibility = { id, vis -> viewModel.toggleTrackVisibility(id, vis) },
                onCycleTrackColor = { viewModel.cycleTrackColor(it) },
                onExportTrack = { viewModel.exportTrack(it) },
                onDeleteTrack = { viewModel.deleteTrack(it) },
                onDropQuickWaypoint = { cat, label -> viewModel.dropQuickWaypoint(cat, label) },
                onAddWaypointAt = { name, cat, lat, lon, desc ->
                    viewModel.addWaypointAt(name, cat, lat, lon, null, desc)
                },
                onUpdateWaypoint = { viewModel.updateWaypoint(it) },
                onToggleWaypointVisibility = { id, vis -> viewModel.toggleWaypointVisibility(id, vis) },
                onMoveWaypoint = { id, up -> viewModel.moveWaypoint(id, up) },
                onFocusWaypoint = {
                    followGps = false
                    dismissSheetSafely()
                    viewModel.focusWaypoint(it)
                },
                onDeleteWaypoint = { viewModel.deleteWaypoint(it) },
                onDeleteAllWaypoints = { viewModel.deleteAllWaypoints() },
                onExportAllWaypoints = { viewModel.exportAllWaypoints() },
                onUpdateConnectWaypointsAsRoute = { viewModel.updateConnectWaypointsAsRoute(it) },
                onUpdateAllowHighways = { viewModel.updateAllowHighways(it) },
                onUpdateAllowFerries = { viewModel.updateAllowFerries(it) },
                onUpdateAllowTolls = { viewModel.updateAllowTolls(it) },
                onUpdateVoiceNavigation = { viewModel.updateVoiceNavigation(it) },
                onUpdateAppLanguage = { viewModel.updateAppLanguage(it) },
                onUpdateVoiceLanguage = { viewModel.updateVoiceLanguage(it) },
                onTestNavigationVoice = { viewModel.testNavigationVoice() },
                onUpdateUnits = { viewModel.updateUnitSystem(it) },
                onUpdateMapStyle = { viewModel.updateMapStyle(it) },
                onUpdateKeepScreenOn = { viewModel.updateKeepScreenOn(it) },
                onUpdateBrightnessLock = { enabled, level -> viewModel.updateBrightnessLock(enabled, level) }
            )
        }
    }

    if (showQuickWaypointDialog) {
        AlertDialog(
            onDismissRequest = { showQuickWaypointDialog = false },
            title = { Text(tr(R.string.dialog_quick_waypoint)) },
            text = {
                Column {
                    Text("Save a waypoint at your current GPS position:")
                    Row {
                        listOf("Camp", "Hazard", "Fuel").forEach { category ->
                            TextButton(onClick = {
                                viewModel.dropQuickWaypoint(category)
                                showQuickWaypointDialog = false
                            }) { Text(category) }
                        }
                    }
                    Row {
                        listOf("Water", "Trailhead", "Destination").forEach { category ->
                            TextButton(onClick = {
                                viewModel.dropQuickWaypoint(category)
                                showQuickWaypointDialog = false
                            }) { Text(category) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQuickWaypointDialog = false }) {
                    Text(tr(R.string.action_close))
                }
            }
        )
    }

    longPressedPoint?.let { (lat, lon) ->
        val coordLabel = String.format(Locale.US, "%.5f°, %.5f°", lat, lon)
        AlertDialog(
            onDismissRequest = { longPressedPoint = null },
            title = { Text(tr(R.string.dialog_map_point)) },
            text = {
                Column {
                    Text(coordLabel)
                    Text("Navigate directly here or save as a waypoint:")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    followGps = true
                    viewModel.setDestination(coordLabel, lat, lon, null)
                    longPressedPoint = null
                }) { Text(tr(R.string.dialog_navigate_here)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        viewModel.addWaypointAt("Map Pin", "Trailhead", lat, lon, null, coordLabel)
                        longPressedPoint = null
                    }) { Text(tr(R.string.dialog_save_waypoint)) }
                    TextButton(onClick = { longPressedPoint = null }) { Text(tr(R.string.action_cancel)) }
                }
            }
        )
    }

    previousCrashLog?.let { trace ->
        AlertDialog(
            onDismissRequest = { previousCrashLog = null },
            title = { Text(tr(R.string.dialog_previous_crash)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(trace.take(2500))
                }
            },
            confirmButton = {
                TextButton(onClick = { previousCrashLog = null }) { Text(tr(R.string.action_dismiss)) }
            }
        )
    }
}
