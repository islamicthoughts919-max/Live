# PulseTV — Dedicated Android Mobile & TV Live TV Player for Stremio Add-ons

PulseTV is a modern Kotlin + Jetpack Compose Android application built specifically for **Live TV channel surfing** and **Electronic Program Guide (EPG)** navigation powered by **Stremio Live TV add-on manifests** (plus M3U playlists and XMLTV EPG feeds).

Unlike general VOD-focused media apps, PulseTV delivers a dedicated broadcast TV experience across **phones, tablets, foldables, and Android TV** from a single responsive APK.

---

## Key Features

### Stremio Add-on & EPG Engine
- **Stremio Manifest Parser**: Paste any `https://.../manifest.json` or `stremio://` add-on link. Automatically discovers catalogs, genre extras, channel metadata, stream URLs, and `behaviorHints.proxyHeaders`.
- **M3U / M3U8 & XMLTV EPG Support**: Also parses standard M3U playlists and optional external `.xml` / `.xml.gz` XMLTV program guides with automatic channel ID matching and structured EPG timeline fallback.
- **2D Broadcast EPG Grid**: Synchronized sticky channel column, 12-hour horizontal broadcast time ruler, live current-time red indicator needle, "Jump to Now", live program progress bars, and bottom sheet program inspector.
- **Rich Filtering & Search**: Filter channels live by **Quality (`4K`, `FHD`, `HD`, `SD`)**, **Category/Genre**, **Language**, **Favorites**, and instant text/channel-number search.

### Low-Latency Broadcast Video Player (Jetpack Media3 / ExoPlayer)
- **Hardware-Accelerated Decoding**: Uses `DefaultRenderersFactory` with asynchronous MediaCodec queueing, optional **Tunneled Video Playback** for Android TV 4K HDR boxes, and automatic software fallback.
- **Low-Latency Live Tuning**: Configurable buffer profiles (*Ultra-Low Latency*, *Balanced Live*, *High Stability*), `DefaultLivePlaybackSpeedControl`, and automatic recovery from `ERROR_CODE_BEHIND_LIVE_WINDOW`.
- **Smooth Channel Zapping**:
  - Background prefetching of adjacent channel stream endpoints for faster switching.
  - Vertical swipe-to-zap gestures on touch devices.
  - Fullscreen quick channel drawer overlay without leaving playback.
  - Hardware TV remote support: `CH+`, `CH-`, `Play/Pause`, `Guide`, and direct `0–9` numeric channel zapping with OSD indicator.
- **Customizable Playback Speed**: Quick presets (`0.25x` to `2.5x`) plus fine-grained `0.25x–3.0x` slider for both timeshift streams and local videos.
- **Multi-Stream, Quality, Audio & Subtitle Switcher**: Switch between multiple Stremio stream servers, adaptive HLS/DASH video tracks, audio languages, closed captions, and aspect ratio modes (`Fit`, `Fill`, `Zoom`, `16:9`, `4:3`).
- **Live Telemetry HUD**: Displays HW/SW decoder state, resolution, codec (`H.264`, `HEVC`, `AV1`), FPS, and live edge latency.

### Google Cast & External Playback
- Integrated **Jetpack Media3 Cast** (`DefaultCastOptionsProvider` + `CastPlayer`) and **MediaRouter** LAN receiver discovery.
- Graceful external DLNA / Smart TV / media player handoff fallback on non-GMS devices.

### Local Video Playback
- Zero-permission **Storage Access Framework (SAF)** and **Android Photo Picker** integration (Google Play policy compliant).
- Persistent Room playback history with automatic resume position and playback speed controls.

### Adaptive Mobile, Tablet & Android TV UI
- **Auto-Detection + Device Mode Selector**: Automatically detects Android TV (`FEATURE_LEANBACK` / `UI_MODE_TYPE_TELEVISION`), Tablet/Wide screen, or Mobile Phone on first launch, with manual override anytime in Settings.
- **10-Foot TV Experience**: `LEANBACK_LAUNCHER` manifest support, `NavigationRail`, split-pane live preview, and high-visibility D-Pad focus rings.

---

## Architecture

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Edge-to-edge adaptive Mobile/TV shell & remote KeyEvent router
├── data/
│   ├── model/Models.kt              # Room entities, EPG models, telemetry & Cast states
│   ├── local/
│   │   ├── PulseTvDao.kt            # Reactive Flow DAOs for addons, channels, EPG, local media
│   │   ├── PulseTvDatabase.kt       # Room database
│   │   └── UserPreferencesRepository.kt  # Jetpack DataStore preferences
│   ├── remote/
│   │   └── StremioManifestParser.kt # Stremio manifest/catalog/stream, M3U & XMLTV (.xml/.gz) parser
│   └── repository/
│       └── TvRepository.kt          # Caching, stream prefetching & sync coordinator
├── player/
│   ├── TvPlayerManager.kt           # Low-latency Media3 ExoPlayer, HW decoding & telemetry
│   └── CastManager.kt               # MediaRouter + Media3 CastPlayer session manager
└── ui/
    ├── theme/                       # Material 3 Obsidian Broadcast Dark & Daylight themes + bundled fonts
    ├── viewmodel/PulseTvViewModel.kt
    ├── components/                  # VideoPlayerSurface, AddManifestDialog, CastDeviceSheet, tvFocusable
    └── screens/                     # Onboarding, LiveTv, EpgGuide, LocalMedia, SourcesAndSettings
```

---

## Getting Started

### Prerequisites
- Android Studio Ladybug / Narwhal or newer
- JDK 21 (required by AGP 9.x)
- Android SDK 36 (Min SDK 24)

### Build & Run
```bash
# Restore or generate debug.keystore (once after cloning)
if [ -f debug.keystore.base64 ]; then
  tr -d '\r\n' < debug.keystore.base64 | base64 -d > debug.keystore
else
  keytool -genkeypair -v -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi

# Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug

# Build Release AAB
./gradlew :app:bundleRelease
```

### Connecting Your Stremio Live TV Add-on
1. Launch **PulseTV** and confirm your device mode (*Mobile*, *Tablet*, or *Android TV*).
2. Tap **Add Manifest** (link icon in the top bar or inside the **Sources** tab).
3. Paste your Stremio add-on URL (e.g. `https://your-addon.domain/manifest.json` or `stremio://...`).
4. *(Optional)* Add an XMLTV EPG URL (`.xml` or `.xml.gz`) to map external guide schedules.
5. Tap **Parse & Load EPG** — channels are immediately indexed with HD/SD/4K quality badges, categories, languages, and a live 2D EPG timeline.

---

## License

Released under the [MIT License](LICENSE).
