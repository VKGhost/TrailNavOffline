# TrailNav Offline

Standalone offline-first Android & Android Auto trail/overland navigation app built with **Kotlin**, **Jetpack Compose (Material 3)**, **MapLibre Native Android**, **Room**, and the **AndroidX Car App Library**.

## Features

- **100% Offline Vector & Raster Map Engine (`MapLibre 13.5.5`)**
  - Native `.pmtiles` rendering (`pmtiles://`) and embedded loopback SQLite server for local `.mbtiles` packs.
  - Bundled offline NotoSans SDF font glyphs (`assets/fonts/`) for city, town, highway, regular road, and waypoint labels (while leaving backcountry trails unlabeled).
  - Three dark-first high-contrast outdoor/dash map styles: **Topo**, **Dark**, and **High-Contrast Trail**.
  - Scoped Storage / SAF (`OpenDocumentTree`) support for loading `.pmtiles`, `.mbtiles`, and `.gpx` files from microSD cards or internal folders.
- **In-App Regional & Backcountry Map Downloads**
  - Country → Province / Territory / State dropdown auto-downloader streaming regional vector extracts from daily Protomaps OpenStreetMap builds (`Compact z0-z9`, `Trail z0-z10`, `Detailed z0-z11`, and full province-wide `Backcountry z0-z14`) with constant-memory 64×64 spatial blocks and Pause/Resume/Cancel.
  - Quick **28 km `z12–z14` High-Detail Trail Merger** to merge small backcountry trails, unpaved tracks, and creeks directly into your active map pack.
  - Custom HTTP/HTTPS `.pmtiles` / `.mbtiles` URL downloader with Range-based pause/resume.
- **Active Driving View & Overview Mode**
  - 3D tilted course-up **Active Driving View** with turn-by-turn countdown banner (*"In 350 m • Turn right..."*), **"THEN"** next-turn preview, and bottom **Speedometer / ELEV / HDG / GNSS** telemetry dock.
  - Automatic best-route calculation (OpenStreetMap Valhalla with OSRM fallback) with persistent toggles for **Highways**, **Ferries**, and **Tolled Roads**.
  - Automatic **off-road dotted-line fallback** with live heading-relative directional pointer arrow when no road route exists or while completely offline.
  - 1-tap switching between **Driving Mode** and 2D North-Up **Overview Mode**.
- **Destination Search, Degrees & Multi-Waypoint Manager**
  - Always-available **main-view search bar** (on phone/tablet) plus Android Auto **Search screen** (`SearchTemplate`) for addresses, lakes, parks, coordinates, and saved waypoints (offline saved waypoints + built-in offline lake/park/city index + online Photon/Nominatim).
  - 100% offline **Destination Degrees** entry (Decimal, Hemisphere, DDM, and DMS) plus **long-press on map** to navigate or drop pins.
  - Multi-waypoint management: Edit, Category Filter, Visibility toggle, Up/Down route ordering, **Connect Waypoints as Route** with total distance, and GPX 1.1 import/export.
- **Background Foreground GNSS Recording**
  - `LocationTrackingService` (`foregroundServiceType="location"`) using `FusedLocationProviderClient` with native `LocationManager` fallback, logging tracks to Room SQLite even when the screen sleeps or while projected to Android Auto.
- **Android Auto Projection (`TrailNavCarAppService`)**
  - Renders the live offline MapLibre map onto the vehicle head unit via `SurfaceCallback` → `VirtualDisplay` → `Presentation` under `NavigationTemplate` with full **Android Auto Navigation Mode** (`NavigationManager`, turn-by-turn `RoutingInfo` card, `TravelEstimate` ETA bar, and automatic 3D course-up driving camera whether navigation is started from Auto or the phone).
  - Driver-readable **SPEED • ELEV • HDG • GNSS** (+ **● REC** badge) HUD bar overlaid safely inside Android Auto's unobscured `visibleArea`.
  - Direct destination search (`CarSearchScreen`), saved waypoint navigation (`TrailListScreen`), Zoom `+`/`-`, Recenter, Overview/Drive toggle, and GPX Track Recording.

## Build Targets & ABIs

- **Min SDK:** API 29 (Android 10)
- **Target / Compile SDK:** API 34 (Java 17)
- **ABIs:** `arm64-v8a` and `x86_64` only (`armeabi-v7a` and `x86` excluded via `splits.abi` and `packaging.jniLibs.excludes`)

## Prerequisites

- **JDK 17** (required by Android Gradle Plugin 8.7 & AndroidX Car App Library 1.8.0)
- **Android SDK** with `platforms;android-34`, `build-tools;34.0.0`, and `platform-tools`

### Arch Linux Quick Setup

```bash
sudo pacman -S jdk17-openjdk android-tools
```

Install the Android SDK platform & build-tools if you haven't already:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
sdkmanager "platforms;android-34" "build-tools;34.0.0" "platform-tools"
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
