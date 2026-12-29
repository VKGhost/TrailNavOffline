# TrailNav Offline

Standalone offline-first Android & Android Auto trail/overland navigation app built with **Kotlin**, **Jetpack Compose (Material 3)**, **MapLibre Native Android**, **Room**, and the **AndroidX Car App Library**.

## Features

- **100% Offline Vector & Raster Map Engine (`MapLibre 13.5.5`)**
  - Native `.pmtiles` rendering (`pmtiles://`) and multi-database embedded loopback SQLite server for local `.mbtiles` packs.
  - **Seamless Merged Multi-Layer Maps:** Every downloaded or imported map pack stays active and glued together simultaneously across province/region borders with automatic tile deduplication and overzoom preservation—no manual layer switching required.
  - Bundled offline NotoSans SDF font glyphs (`assets/fonts/`) for city, town, highway, regular road, and waypoint labels (while leaving backcountry trails unlabeled).
  - Three dark-first high-contrast outdoor/dash map styles: **Topo**, **Dark**, and **High-Contrast Trail**.
  - Scoped Storage / SAF (`OpenDocumentTree`) support for loading `.pmtiles`, `.mbtiles`, and `.gpx` files from microSD cards or internal folders, plus automatic discovery of files in the local `maps/` directory.
- **In-App Regional & Backcountry Map Downloads**
  - Country → Province / Territory / State dropdown auto-downloader streaming regional vector extracts from daily Protomaps OpenStreetMap builds (`Compact z0-z9`, `Trail z0-z10`, `Detailed z0-z11`, and full province-wide `Backcountry z0-z14`) with constant-memory 64×64 spatial blocks and Pause/Resume/Cancel.
  - Quick **28 km `z12–z14` High-Detail Trail Overlay** to add small backcountry trails, unpaved tracks, and creeks seamlessly on top of your offline maps.
  - Custom HTTP/HTTPS `.pmtiles` / `.mbtiles` URL downloader with Range-based pause/resume.
- **Active Driving View, 3-Route Selection, Voice Guidance & Auto-Rerouting**
  - **3-Route Selection Preview** with a live **5-second auto-start countdown** to the default fastest route before jumping into Active Driving Mode (on both phone and Android Auto via `RoutePreviewNavigationTemplate`), rendering all 3 route alternatives simultaneously on the map.
  - **Turn-by-Turn Voice Navigation & Route Chime**: Offline Android `TextToSpeech` spoken turn distances (Metric & Imperial) plus a synthesized confirmation chime whenever a new route is calculated, routed over Android's navigation guidance audio channel (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`) so prompts play cleanly on both phone and Android Auto speakers with music ducking and 1-tap mute/unmute.
  - **Automatic Off-Course Rerouting**: True point-to-segment cross-track monitoring that waits 2.5 seconds continuously off-route before automatically recalculating a new route to the destination and chiming/announcing the updated path.
  - 3D tilted course-up **Active Driving View** with turn-by-turn countdown banner (*"In 350 m • Turn right..."*), **"THEN"** next-turn preview, and bottom **Speedometer / ELEV / HDG / GNSS** telemetry dock.
  - Automatic best-route calculation (OpenStreetMap Valhalla with alternates + OSRM fallback) with persistent toggles for **Highways**, **Ferries**, and **Tolled Roads**.
  - Automatic **off-road dotted-line fallback** with live heading-relative directional pointer arrow when no road route exists or while completely offline.
  - 1-tap switching between **Driving Mode** and 2D North-Up **Overview Mode**.
- **Destination Search, Degrees & Multi-Waypoint Manager**
  - Always-available **main-view search bar** (on phone/tablet) plus Android Auto **Search screen** (`SearchTemplate`) for addresses, lakes, parks, coordinates, and saved waypoints (offline saved waypoints + built-in offline lake/park/city index + online Photon/Nominatim).
  - 100% offline **Destination Degrees** entry (Decimal, Hemisphere, DDM, and DMS) plus **long-press on map** to navigate or drop pins.
  - Multi-waypoint management: Edit, Category Filter, Visibility toggle, Up/Down route ordering, **Connect Waypoints as Route** with total distance, and GPX 1.1 import/export.
- **Background Foreground GNSS Recording & Clean Swipe-Away Quit**
  - `LocationTrackingService` (`foregroundServiceType="location"`, `stopWithTask="true"`) using `FusedLocationProviderClient` with native `LocationManager` fallback, logging tracks to Room SQLite while the screen sleeps or while projected to Android Auto, and shutting down cleanly when swiped away from Recents or via the notification **Quit** action.
- **Android Auto Projection (`TrailNavCarAppService`)**
  - Renders the live offline MapLibre map onto the vehicle head unit via `SurfaceCallback` → `VirtualDisplay` → `Presentation` under `NavigationTemplate` with full **Android Auto Navigation Mode** (`NavigationManager`, turn-by-turn `RoutingInfo` card, `TravelEstimate` ETA bar, `RoutePreviewNavigationTemplate` 3-route picker with 5s countdown, and automatic 3D course-up driving camera whether navigation is started from Auto or the phone).
  - Dynamically scaled and centered **SPEED • ELEV • HDG • GNSS** (+ **● REC** badge) HUD bar that adapts automatically to screen size, aspect ratio, and Coolwalk split-screen window bounds (`visibleArea` / `stableArea`) so it is never cut off.
  - Direct destination search (`CarSearchScreen`), saved waypoint navigation (`TrailListScreen`), Voice Mute/Unmute toggle, Zoom `+`/`-`, Recenter, Overview/Drive toggle, and GPX Track Recording.

## Build Targets & ABIs

- **Min SDK:** API 29 (Android 10)
- **Target / Compile SDK:** API 36 (Android 16, Java 17)
- **ABIs:** `arm64-v8a` and `x86_64` only (`armeabi-v7a` and `x86` excluded via `splits.abi` and `packaging.jniLibs.excludes`)

## Prerequisites

- **JDK 17** (required by Android Gradle Plugin 8.7 & AndroidX Car App Library 1.8.0)
- **Android SDK** with `platforms;android-36`, `build-tools;36.0.0`, and `platform-tools`

### Arch Linux Quick Setup

```bash
sudo pacman -S jdk17-openjdk android-tools
```

Install the Android SDK platform & build-tools if you haven't already:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"
sdkmanager --licenses
```

## Configure SDK Path (Required Before Building)

Choose **either** method below:

### Option 1: Set `ANDROID_HOME` (and `JAVA_HOME`) in your shell

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME="/usr/lib/jvm/java-17-openjdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
```

*(Add those lines to `~/.bashrc` or `~/.zshrc` so every new terminal picks them up automatically.)*

### Option 2: Create a local `local.properties` (git-ignored)

```bash
cp local.properties.example local.properties
# Or auto-generate it for the standard SDK path:
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
```

> `local.properties` is listed in `.gitignore` so your machine's local path will never be committed to GitHub.

## Building

```bash
./gradlew assembleDebug
```

Generated debug APKs in `app/build/outputs/apk/debug/`:
- `app-arm64-v8a-debug.apk` — ARM64 phones & rugged tablets
- `app-x86_64-debug.apk` — x86_64 Android emulators / Waydroid
- `app-universal-debug.apk` — Combined `arm64-v8a` + `x86_64` APK

Run unit tests:

```bash
./gradlew testDebugUnitTest
```

Install to a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

### Signed Release Builds (Google Play Internal App Sharing / Testing)

> Note: Physical Android Auto head units require Car App Library navigation apps to be installed via Google Play (such as **Internal App Sharing** or **Internal Testing**). Sideloaded builds work on the Android Auto Desktop Head Unit (DHU) for PC testing.

1. Generate a local upload keystore (never commit `.jks` or `keystore.properties` — both are git-ignored):

```bash
keytool -genkeypair -v -keystore trailnav-release.jks -storetype PKCS12 \
  -alias trailnav -keyalg RSA -keysize 4096 -validity 10000
cp keystore.properties.example keystore.properties
# Edit keystore.properties with your keystore password and alias
```

2. Build the signed App Bundle (`.aab`) and release APKs:

```bash
./gradlew bundleRelease assembleRelease
```

Outputs:
- `app/build/outputs/bundle/release/app-release.aab` — Upload to Google Play Internal App Sharing / Internal Testing
- `app/build/outputs/apk/release/app-arm64-v8a-release.apk` / `app-universal-release.apk`

## Privacy Policy

The TrailNav Offline Privacy Policy is published via GitHub Pages and linked inside the app's **Settings** tab:

- **Live Privacy Policy URL:** https://vkghost.github.io/TrailNavOffline/privacy-policy.html
