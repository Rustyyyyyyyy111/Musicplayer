# Music Player (Android)

> **Personal Offline-First & Cloud-Backed Android Music Player**  
> Built with Kotlin, Jetpack Compose (Material 3), Media3 / ExoPlayer, Room, TDLib, and NewPipeExtractor — featuring a Vietnamese-localized (`vi-VN`) Apple Music & Liquid Glass interface.

---

## 1. Project Overview

**Music Player** is an Android audio player application (`com.laughing.musicplayer`) designed around personal music libraries across three integrated sources:

- **Telegram (Personal Account via TDLib)**: Stream and download audio files (`FLAC`, `MP3`, `M4A`, `ALAC`, `WAV`, `OGG`, `OPUS`, `AAC`, `APE`) from personal Telegram chats, groups, channels, and **Forum Topics** (mapped like artists/collections).
- **YouTube Music / YouTube (via NewPipeExtractor + Optional WebView Cookie Session)**: Search tracks, channels, and playlists, explore mood/genre shelves, stream audio-only (`OPUS` / `M4A`), cache streams temporarily, and download tracks offline via WorkManager.
- **Local / Offline Device Library**: Index tracks from Android `MediaStore`, `/sdcard/Music/Musicplayer/`, `/sdcard/Music Player/YouTube/`, or any user-chosen folder via Storage Access Framework (`SAF`), and edit embedded audio tags (`MP3`, `FLAC`, `M4A`).

### Verified Core Capabilities vs. Platform / Optional Behavior

- **Verified Core Features**: 10-band Biquad Equalizer with soft-clipping limiter, ReplayGain & BPM extraction, dual-player crossfade engine, synced `.lrc` & LRCLIB lyrics with Hangul/Hiragana romanization, local on-device AI Smart Mix (`AiSmartMixEngine`), smart playlists, duplicate detector, LRU stream cache manager, activity logger, 3 themes (`Light`, `Dark OLED`, `Liquid Glass`), adaptive `NavigationBar` / `NavigationRail`, and Car Mode UI.
- **Platform-Specific / Optional Integrations**:
  - **Telegram TDLib (`arm64-v8a` only)**: Native `libtdjni.so` is filtered to `arm64-v8a` in `app/build.gradle.kts`; non-ARM64 emulators/devices do not load TDLib.
  - **Chromecast (`CastPlaybackCoordinator`)**: Uses Media3 `CastPlayer` + `MediaRouter` dynamically when Google Play Services Cast framework is available; falls back to enumerating local audio output routes and launching Android's system output switcher / Bluetooth settings.
  - **Android Auto (`MusicLibraryService`)**: Exposes a `MediaLibraryService` browse tree (`Library`, `Artists`, `Albums`, `Favorites`, `Queue`, voice/search) and lock-screen live lyric subtitles; see [Known Limitations](#15-known-limitations) for current browse/stream caveats.
  - **Home Screen Widgets (`Glance`)**: `MiniPlayerGlanceWidget` and `LiquidGlassPlaylistGlanceWidget` using Jetpack Glance.

---

## 2. Features

### Interface & Experience
- **Apple Music-Inspired Adaptive UI (`vi-VN`)**: Switches automatically between a bottom `NavigationBar` (`< 600.dp`) and a side `NavigationRail` (`>= 600.dp`) with edge-to-edge insets, persistent `FloatingMiniPlayer`, and expandable `NowPlayingSheet`.
- **3 Visual Themes**:
  - **Light**: Clean light surface with `#FA243C` accent.
  - **Dark OLED**: True black (`#000000`) & `#1C1C1E` cards.
  - **Liquid Glass**: Extracts dynamic accent/gradient palettes from track artwork using `androidx.palette` and renders frosted translucent surfaces (`ArtworkEffectsCache`).
- **Car Mode (`CarModeScreen`)**: Large touch-target playback controls with oversized artwork, queue navigation, and quick Sleep Timer/Shuffle/Repeat controls.

### Multi-Source Discovery & Playback
- **Telegram Source (`TelegramCore`, `TelegramChatBrowser`, `TelegramMessageScanner`)**:
  - Multi-account slot support (`SecureCredentialStore`), phone + OTP + 2FA login, strictly read-only client policy (does not send messages or mutate chats).
  - Supports private chats, Saved Messages, basic groups, supergroups, channels, and **Forum Topics**.
  - Progressive audio streaming via custom `tg://` `DataSource` (`TelegramAudioDataSource`) and Room delta sync checkpoints (`SyncCheckpointEntity`).
- **YouTube Music Source (`YouTubeMusicRepository`)**:
  - Live NewPipeExtractor search across tracks (`videos`), `channels`, and `playlists`, plus `YouTubePlaylistDetailScreen` and mood/trending browse shelves.
  - Optional Google/YouTube Music WebView login (`YouTubeAuthScreen`) with encrypted cookie persistence (`YouTubeSessionCookieManager`).
  - Automatic continuous queue ("Up Next" radio suggestions) and Opus-first audio stream selection.
- **Offline & Local Scanning (`OfflineMusicRepository`)**:
  - Dual-mode scanner (`LocalMusicScannerSheet`): full-device `MediaStore` scan + recursive SAF `DocumentFile` folder scan.
  - Deterministic IDs (`local_<uri>`) preserving user favorites, play counts, and manual genres across rescans.
  - Vietnamese diacritic-insensitive search normalization (`VietnameseTextNormalizer`).

### Audio Engine, DSP & Now Playing Suite
- **Dual-Player Crossfade (`DualPlayerCrossfadeController`)**: Manages `playerA` and lazy `playerB` `ExoPlayer` instances with equal-power (`cos`/`sin`) volume curves (`OFF`, `2s`, `4s`, `6s`).
- **10-Band Biquad EQ & Loudness (`BiquadEqAudioProcessor`, `ReplayGainExtractor`)**:
  - `31 Hz – 16 kHz` peaking EQ bands, `-12..+12 dB` preamp, 9 presets, Auto-EQ by 13 genres, soft-clipping limiter, and ReplayGain/EBU R128 loudness normalization (`ID3v2` `TXXX`/`TBPM` & FLAC `VORBIS_COMMENT`).
- **Lyrics (`LyricsEngine`)**: Reads sidecar/app-managed `.lrc` files, searches [LRCLIB](https://lrclib.net), adjusts lyric offset (`±0.5s`), displays active synced lines on lock-screen media notifications, and romanizes Hangul/Hiragana.
- **Now Playing `•••` Overflow Controls**:
  - **Sleep Timer**: Presets (`15m`, `30m`, `45m`, `1h`, `End of track`), custom minutes or track count, and optional 30-second quadratic fade-out.
  - **Sleep Mode Calm Lock**: Dims Now Playing with a 1.5s hold-to-unlock overlay to prevent accidental touches.
  - **Technical Track Info (`TrackMetadataInspector`)**: Codec, bitrate, sample rate, channel count, file size, and path.
  - **Offline Audio Tag Editor (`AudioTagEditor`)**: Edits title, artist, album, album artist, genre, and year in `MP3` (ID3v2.3 UTF-16), `FLAC` (VorbisComment), and `M4A` (`moov/udta/meta/ilst` atoms).

### Library Intelligence & Utilities
- **On-Device AI Smart Mix (`AiSmartMixEngine`)**: Scores local tracks (and optional YouTube Music discovery when enabled) using time-of-day listening buckets, artist/keyword affinity, completion rate, and early-skip penalties stored in `ListeningBehaviorStore`.
- **Smart Playlists (`PlaylistAndSmartMixManager`)**: *Recently Added*, *Not Played in 30 Days*, *Most Played This Month*, *High Energy (>=130 BPM)*, and genre playlists.
- **User Playlists & M3U Import/Export**: Create user playlists in Room and import/export `.m3u` files (`LibraryScreen` & `PlaylistAndSmartMixManager` — see [Known Limitations](#15-known-limitations) regarding track detail navigation).
- **Duplicate Detector (`DuplicateDetector`)**: Groups duplicate tracks by normalized title/artist/duration while separating remixes/covers, recommending the highest-quality format (`FLAC > ALAC > WAV > APE > OPUS > M4A > AAC > MP3 > OGG`).
- **Network Proxy (`NetworkProxyManager`)**: Supports `DIRECT`, `HTTP`, and `SOCKS5` proxy configuration for OkHttp API/download/lyrics calls.

---

## 3. Screenshots / UI Preview

> Add captured emulator or physical-device screenshots under `docs/screenshots/` before publishing on GitHub.

| Listen Now (Liquid Glass) | Library (`Telegram \| YouTube Music \| Offline`) | Now Playing & Synced Lyrics |
| :---: | :---: | :---: |
| ![Listen Now](docs/screenshots/listen_now.png) | ![Library](docs/screenshots/library.png) | ![Now Playing](docs/screenshots/now_playing.png) |

| 10-Band Equalizer | Telegram Sources & Forum Topics | Settings & Downloads Manager |
| :---: | :---: | :---: |
| ![Equalizer](docs/screenshots/equalizer.png) | ![Telegram Sources](docs/screenshots/telegram_sources.png) | ![Settings](docs/screenshots/settings.png) |

---

## 4. Technology Stack

All versions below are verified against `gradle/libs.versions.toml` and `app/build.gradle.kts`:

| Category | Technology / Library | Version |
| :--- | :--- | :--- |
| **Language** | Kotlin (with `kotlinx-coroutines`, `kotlinx-serialization-json`) | `2.2.10` / Coroutines `1.10.2` / Serialization `1.8.0` |
| **Build System** | Android Gradle Plugin (AGP) + Gradle + KSP + Secrets Plugin | AGP `9.1.1` / Gradle `9.3.1` / KSP `2.3.5` / Secrets `2.0.1` |
| **SDK Targets** | `minSdk` 24 / `targetSdk` 36 / `compileSdk` 36 (minor 1) | Java 17 + `desugar_jdk_libs_nio` `2.1.4` |
| **UI Framework** | Jetpack Compose BOM, Material 3, Material Icons Extended, Navigation Compose | BOM `2024.09.00` / Navigation `2.8.9` |
| **Widgets** | Jetpack Glance (`glance-appwidget`, `glance-material3`) | `1.1.1` |
| **Audio & Media** | AndroidX Media3 (`exoplayer`, `session`, `ui`, `datasource`, `extractor`, `cast`) & `mediarouter` | Media3 `1.11.1` / MediaRouter `1.7.0` |
| **Persistence** | Room (`room-runtime`, `room-ktx`, KSP) & Preferences DataStore | Room `2.7.0` / DataStore `1.1.7` |
| **Background Tasks** | AndroidX WorkManager (`work-runtime-ktx`) | `2.10.0` |
| **Telegram** | TDLib Android (`com.github.tdlibx:td` via JitPack) | `1.8.56` (`arm64-v8a`) |
| **YouTube** | NewPipeExtractor (`com.github.TeamNewPipe:NewPipeExtractor` via JitPack) | `v0.27.0` |
| **Networking & Images** | OkHttp (`okhttp`), Coil (`coil-compose`), Palette (`palette-ktx`) | OkHttp `4.10.0` / Coil `2.7.0` / Palette `1.0.0` |
| **Testing** | JUnit4, Robolectric, AndroidX Compose UI Test, Coroutines Test | JUnit `4.13.2` / Robolectric `4.16.1` |

> **Note on `app/build.gradle.kts` Unused Dependencies**: `retrofit` (`2.12.0`), `converter-moshi` (`2.12.0`), `moshi-kotlin` / `moshi-kotlin-codegen` (`1.15.2`), and `logging-interceptor` (`4.10.0`) are declared in `app/build.gradle.kts`, but are not referenced in `app/src/`. Networking uses `OkHttpClient`, `NewPipeExtractor`, and `TDLib`.

---

## 5. Project Architecture

The app follows a pragmatic **single-module MVVM + Manual Container Dependency Injection (`AppContainer`)** pattern rooted in `MusicPlayerApplication`. `MusicPlayerViewModel` coordinates UI state across screens and delegates to repositories, storage managers, and the singleton `DualPlayerCrossfadeController`.

```mermaid
flowchart TB
    subgraph UI["UI Layer (Jetpack Compose & Glance)"]
        MA[MainActivity + Type-Safe Navigation Compose]
        SCR["Screens: ListenNow / Library / Search / Settings / EQ / CarMode / Auth"]
        NP["NowPlayingSheet + More/Queue/Tag/Cast Sheets"]
        WDG["Glance Widgets: MiniPlayer & LiquidGlassPlaylist"]
    end

    subgraph VM["State Layer"]
        MPVM["MusicPlayerViewModel (StateFlows + UI Actions)"]
        APP["MusicPlayerApplication.AppContainer (Singletons)"]
    end

    subgraph AUDIO["Audio, Media3 & Background Layer"]
        DPC["DualPlayerCrossfadeController (playerA / lazy playerB)"]
        EQ["BiquadEqAudioProcessor (10-Band EQ + Limiter)"]
        MLS["MusicLibraryService (MediaLibraryService + Lock-Screen Lyrics)"]
        CAST["CastPlaybackCoordinator (MediaRouter + CastPlayer)"]
        WKM["YouTubeDownloadWorker (WorkManager Foreground DataSync)"]
    end

    subgraph DATA["Repositories, Integrations & Persistence"]
        TG["Telegram Stack: TelegramCore (TDLib) / Auth / FileResolver / TelegramAudioDataSource / Scanners"]
        YT["YouTube Stack: YouTubeMusicRepository (NewPipe) / CookieManager / DownloadManager"]
        STG["Storage Stack: OfflineMusicRepository / UnifiedStorageManager / CacheManager / AudioTagEditor"]
        INT["Integrations & Lyrics: AiSmartMixEngine / PlaylistAndSmartMixManager / LyricsEngine / NetworkProxyManager"]
        DB["Persistence: Room (music_player.db v6) / SettingsDataStore / ListeningBehaviorStore / SecureCredentialStore"]
    end

    MA --> SCR
    MA --> NP
    SCR --> MPVM
    NP --> MPVM
    WDG --> APP
    MPVM --> APP
    MPVM --> DPC
    MPVM --> TG
    MPVM --> YT
    MPVM --> STG
    MPVM --> INT
    DPC --> EQ
    DPC --> TG
    DPC --> YT
    DPC --> STG
    MLS --> DPC
    MLS --> INT
    CAST --> DPC
    WKM --> YT
    WKM --> STG
    TG --> DB
    YT --> DB
    STG --> DB
    INT --> DB
```

---

## 6. Project Structure

```text
.
├── .env.example                                   # Telegram API credential keys template
├── .github/workflows/main.yml                     # GitHub Actions APK build workflow
├── build.gradle.kts                               # Root Gradle plugins
├── gradle.properties                              # JVM heap, parallel, nonTransitiveRClass, config cache
├── gradle/libs.versions.toml                      # Centralized dependency & plugin catalog
├── metadata.json                                  # AI Studio metadata descriptor
├── settings.gradle.kts                            # Repositories (google, mavenCentral, jitpack) & :app module
└── app/
    ├── build.gradle.kts                           # App config (SDK 36, arm64-v8a, Secrets plugin, signing)
    ├── proguard-rules.pro                         # ProGuard rules
    └── src/
        ├── androidTest/java/com/laughing/musicplayer/
        │   └── ExampleInstrumentedTest.kt
        ├── test/java/com/laughing/musicplayer/    # Unit & Robolectric test suites (10 files)
        └── main/
            ├── AndroidManifest.xml                # Permissions, services, widgets, FileProvider, Auto/Cast meta
            ├── res/
            │   ├── drawable/                      # Launcher assets, widget icons, default/hero JPEGs
            │   ├── font/                          # be_vietnam_pro.ttf, plus_jakarta_sans.ttf
            │   ├── mipmap-*/                      # Adaptive launcher mipmaps
            │   ├── values/                        # strings.xml, colors.xml, themes.xml
            │   └── xml/                           # automotive_app_desc, backup/extraction rules, file_paths, widget XMLs
            └── java/com/laughing/musicplayer/
                ├── MainActivity.kt                # Single-activity Compose host & type-safe NavHost
                ├── MusicPlayerApplication.kt      # Application + AppContainer manual DI graph
                ├── audio/                         # Playback, DSP, MediaLibraryService, Cast
                │   ├── BiquadEqAudioProcessor.kt
                │   ├── CastPlaybackCoordinator.kt
                │   ├── DualPlayerCrossfadeController.kt
                │   └── MusicLibraryService.kt
                ├── core/
                │   ├── model/MusicModels.kt       # Domain models, enums, AudioQualityDisplay
                │   └── util/                      # Logger, format/duplicate/ReplayGain/Vietnamese/KeyStore utils
                ├── data/
                │   ├── local/                     # Room DB (v6), Entities, DAOs, DataStores
                │   ├── storage/                   # UnifiedStorageManager, CacheManager, OfflineRepo, AudioTagEditor
                │   ├── telegram/                  # TDLib core, auth, file resolver, tg:// DataSource, chat/topic scanners
                │   └── youtube/                   # NewPipe repo, CookieManager, DownloadManager, WorkManager worker
                ├── integrations/                  # AiSmartMixEngine, NetworkProxyManager, PlaylistAndSmartMixManager
                ├── lyrics/LyricsEngine.kt         # LRC parser, local storage, LRCLIB search, romanization
                ├── ui/
                │   ├── components/                # MiniPlayer, TrackRows, Cast/Scan/More/Permission sheets
                │   ├── screens/                   # All top-level & detail Compose screens
                │   ├── theme/                     # Color, Type, Theme, AppleMotion, ArtworkEffectsCache
                │   └── viewmodel/MusicPlayerViewModel.kt
                └── widget/                        # Glance home widgets, actions, and SharedPreferences state
```

---

## 7. Music Source Architecture

### Telegram (`data/telegram/`)
- **Client & Session (`TelegramCore`)**: Wraps `org.drinkless.tdlib.Client` on a dedicated executor, configuring `tdlib/session_<slotId>` directories (up to 3 account slots). API ID and API Hash are loaded from `BuildConfig.TELEGRAM_API_ID` / `BuildConfig.TELEGRAM_API_HASH` or encrypted overrides in `SecureCredentialStore` (`TelegramAuthScreen`).
- **Authentication (`TelegramAuthentication`)**: Normalizes Vietnamese phone numbers (`09...` → `+849...`), handles phone number, 5-digit OTP, and 2FA password states, and clears Telegram Room records on logout.
- **Discovery & Delta Sync (`TelegramChatBrowser`, `TelegramForumTopics`, `TelegramMessageScanner`)**:
  - Scans 8 chat categories (`Private`, `Saved Messages`, `Basic Group`, `Supergroup`, `Forum Group`, `Channel`, `Bot`, `Unknown`).
  - Fetches `ForumTopic` lists (`getForumTopics`) for supergroup forums and persists topic metadata as artist-like groupings.
  - Uses `SyncCheckpointEntity` (`oldestScannedMessageId`, `newestScannedMessageId`) for incremental delta sync and indexes tracks with `AudioFormatDetector` + `AutoGenreClassifier` + `VietnameseTextNormalizer`.
- **Progressive Streaming & Recovery (`TelegramFileResolver`, `TelegramAudioDataSource`)**:
  - Custom `tg://file/<fileId>?size=...&chatId=...&msgId=...&remoteId=...` Media3 `DataSource`.
  - Resolves stale TDLib `fileId`s across app restarts via `getRemoteFile(remoteId)` and `getMessage(chatId, messageId)` fallback.
  - Polls contiguous downloaded ranges via `downloadFile(offset, limit)` and strictly clamps read lengths against TDLib sparse preallocated files to avoid reading zero-filled holes.

### YouTube Music / YouTube (`data/youtube/`)
- **Extraction (`YouTubeMusicRepository`)**: Initializes NewPipeExtractor (`NewPipe.init(...)`) using `NetworkProxyManager.getHttpClient()` and `YouTubeSessionCookieManager`.
- **Search & Shelves**: Searches YouTube tabs (`Videos`, `Channels`, `Playlists`), extracts playlist/channel contents, fetches "Up Next" / related tracks, and filters playable streams without artificial duration caps (supports shorts, full albums, DJ mixes, and live streams).
- **Audio Stream Selection**: Strictly prioritizes highest-bitrate **Opus (`WEBMA_OPUS`)**, falling back to **`M4A`** and other audio streams.
- **Authenticated Cookies (`YouTubeSessionCookieManager`)**: Captures Google/YouTube Music session cookies from an in-app `WebView` (`YouTubeAuthScreen`), encrypts the cookie header in `SecureCredentialStore`, and injects it on `youtube.com`, `music.youtube.com`, and `googlevideo.com` requests.
- **Offline Downloads (`YouTubeDownloadManager`, `YouTubeDownloadWorker`)**: Enqueues unique WorkManager tasks running as foreground `dataSync` notifications with live `%` progress, cancellation support, MediaStore/SAF saving, and Room updates.

### Local / Offline (`data/storage/OfflineMusicRepository`)
- Queries `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` (`IS_MUSIC != 0` or audio MIME types), scans direct app-managed folders, and recursively traverses user-picked SAF `DocumentFile` trees.
- Parses `"Artist - Title"` filenames, inspects embedded audio tags (`MediaMetadataRetriever`), estimates bit depth/codec (`ALAC` vs `AAC` in `.m4a`), extracts `ReplayGain` + `BPM`, and migrates legacy `offline_file_*` IDs to deterministic `local_<uri>` keys without overwriting favorites or play counts.

---

## 8. Playback System

- **Dual-Slot Crossfade (`DualPlayerCrossfadeController`)**:
  - Routes `tg://` to `TelegramAudioDataSource`, `http(s)://` to `DefaultHttpDataSource` (with YouTube session cookies), and `file://` / `content://` to `DefaultDataSource`.
  - Runs a `250ms` position ticker emitting high-frequency `PlaybackProgress` separately from `PlaybackState` to minimize Compose recompositions, saves playback checkpoints every ~2.5 seconds to `SettingsDataStore`, and initiates equal-power crossfade (`cos`/`sin` over 20 steps) when approaching track end.
  - Includes a `7.5s` URI resolution timeout, `7.5s` buffering stall watchdog, and 1 automatic retry for online/Telegram streams.
- **DSP Pipeline (`BiquadEqAudioProcessor`)**: Custom Media3 `AudioProcessor` supporting 16-bit PCM and 32-bit float PCM across 10 biquad peaking bands (`31Hz`–`16kHz`), preamp + ReplayGain/fallback loudness gain (`-4.5 dB` default fallback for YouTube Music / `-2.0 dB` for Telegram when no tag exists), and `tanh` soft-clipping protection.
- **Media Session & Android Auto (`MusicLibraryService`)**:
  - Hosts `MediaLibrarySession` with `LyricsForwardingPlayer` (always exposing Next/Previous transport buttons even on 1-track queues) and `LyricsMediaNotificationProvider` (replacing notification/lock-screen subtitle with live `♪ <lyric>` when enabled).
  - Handles audio focus (`USAGE_MEDIA`, `AUDIO_CONTENT_TYPE_MUSIC`, `handleAudioBecomingNoisy = true`).
- **Chromecast & Audio Routing (`CastPlaybackCoordinator`)**: Wraps `MediaRouter` callbacks and reflective Media3 `CastPlayer` / `CastContext` initialization, switching active playback between local ExoPlayer and Cast devices cleanly when available.

---

## 9. Offline Storage & File Management

### Directory & Storage Routing (`UnifiedStorageManager`)

| Artifact Type | Primary Path (With All Files Access) | Scoped Storage / Default Fallback (Android 10+) |
| :--- | :--- | :--- |
| **Telegram Downloads** | `/sdcard/Music/Musicplayer/<filename>` | `MediaStore` (`Music/Musicplayer/<filename>`) → SAF tree → `Android/data/com.laughing.musicplayer/files/Music/Musicplayer/Telegram/` |
| **YouTube Downloads** | `/sdcard/Music Player/YouTube/<filename>` *(unless SAF tree set first)* | SAF `<tree>/YouTube/` → `MediaStore` (`Music/Music Player/YouTube/`) → `Android/data/.../files/Music/Musicplayer/YouTube/` |
| **Telegram Verified Cache** | `filesDir/music_cache/telegram/` (internal app storage) | `filesDir/music_cache/telegram/` |
| **Stream Temp Cache** | `cacheDir/stream_cache/` (`yt_<id>.*`, `tg_<fileId>.cache`) | LRU-evicted by `CacheManager` (default 1 GB cap); permanent offline files are excluded from eviction |
| **Artwork & Lyrics** | `Android/data/com.laughing.musicplayer/files/Music/Musicplayer/Artwork/` & `.../Lyrics/` | Same external app-managed directory |

### Tagging & Analysis
- **`AudioTagEditor`**: Rewrites metadata directly into files (or temp copies streamed back to `content://` URIs, capped at 80 MB) for `MP3` (ID3v2.3 UTF-16), `FLAC` (preserving `STREAMINFO` and audio frames), and `M4A` (updating `ilst` atoms and `stco`/`co64` chunk offsets when `moov` shifts), then triggers `MediaScannerConnection` and updates Room + `DualPlayerCrossfadeController`.
- **`ReplayGainExtractor`**: Reads `TXXX:REPLAYGAIN_TRACK_GAIN` / `TBPM` in ID3v2 headers and `VORBIS_COMMENT` blocks in FLAC headers (reading up to the first 256 KB).

---

## 10. Installation & Build Instructions

### Prerequisites
- **JDK 17** (required by `compileOptions` in `app/build.gradle.kts` and `.github/workflows/main.yml`)
- **Android SDK Platform 36** (`compileSdk` 36, minor API level 1) & Android Build-Tools
- **Gradle 9.3.1** (defined in `gradle/wrapper/gradle-wrapper.properties`)
- **Device / Emulator ABI**: Physical **ARM64 (`arm64-v8a`)** device recommended if testing Telegram TDLib; `x86_64` / `armeabi-v7a` builds install and run Offline + YouTube features without native TDLib support.

### 1. Clone & Configure Secrets
```bash
git clone https://github.com/Rustyyyyyyyy111/Musicplayer.git
cd Musicplayer
cp .env.example .env
```
> **Important Build Requirement:** `.env.example` contains blank unquoted keys (`TELEGRAM_API_ID=` and `TELEGRAM_API_HASH=`). Without valid values or quoted empty strings in `.env` (for example `TELEGRAM_API_ID=""` and `TELEGRAM_API_HASH=""`), the Secrets Gradle Plugin emits invalid Java (`public static final String TELEGRAM_API_ID = ;`) in `BuildConfig.java` and `:app:compileDebugJavaWithJavac` will fail.

Edit `.env` and populate your Telegram API credentials from [my.telegram.org](https://my.telegram.org), or set quoted empty strings if you prefer to enter credentials later inside the app's Telegram login screen:
```properties
TELEGRAM_API_ID="12345678"
TELEGRAM_API_HASH="0123456789abcdef0123456789abcdef"
```

### 2. Debug Keystore
Debug builds require `debug.keystore` at the repository root (referencing `androiddebugkey` / password `android`, configured in `app/build.gradle.kts`). In AI Studio environments, `debug.keystore` is provisioned automatically; locally or in CI, generate one if missing:
```bash
keytool -genkey -v -keystore debug.keystore -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US"
```

### 3. Build & Run Commands
> Use `gradle` directly in environments without a generated `gradlew` script, or `./gradlew` after generating the wrapper locally.

```bash
# Run JVM unit & Robolectric UI tests
gradle :app:testDebugUnitTest

# Build debug APK (arm64-v8a)
gradle :app:assembleDebug

# Build release APK (requires KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD env vars)
gradle :app:assembleRelease
```

---

## 11. Configuration & Secrets

- **Secrets Gradle Plugin (`com.google.android.libraries.mapsplatform.secrets-gradle-plugin`)**: Reads `.env` (falling back to `.env.example`) into `BuildConfig.TELEGRAM_API_ID` and `BuildConfig.TELEGRAM_API_HASH`. Ensure `.env` has non-empty or quoted string values (`""`) so generated `BuildConfig.java` compiles cleanly.
- **In-App Credential Entry**: If `BuildConfig` values are blank strings, `TelegramAuthScreen` prompts the user to save `API ID` and `API Hash` directly into `SecureCredentialStore`.
- **Proxy Configuration**: Configurable in `Settings -> Proxy mạng` (`DIRECT`, `HTTP`, `SOCKS5`, host, port, optional username/password stored encrypted in `SecureCredentialStore`).
- **CI Workflow Note (`.github/workflows/main.yml`)**: The existing GitHub Actions workflow still contains a legacy placeholder step generating a dummy `app/google-services.json` (unused, as the project has no Firebase plugin/dependencies), does not create `.env` with quoted defaults before running `./gradlew assembleDebug`, and runs on JDK 17.

---

## 12. Database & Persistence

### Room Database (`music_player.db`, Schema Version `6`, `exportSchema = false`)

| Table | Entity | Purpose & Key Columns |
| :--- | :--- | :--- |
| `tracks` | `TrackEntity` | Unified track catalog (`OFFLINE`, `TELEGRAM`, `YOUTUBE_MUSIC`), specs, `albumArtist`, `releaseYear`, `channelCount`, `audioCodec`, `loudnessGainDb`, `bpm`, `normalizedSearchBlob`. Unique index on `(telegramChatId, telegramMessageId)`. |
| `telegram_sources` | `TelegramSourceEntity` | Subscribed chats/channels/groups, unread/audio counts, forum flag, sync status & cursor. |
| `forum_topics` | `ForumTopicEntity` | Forum topic threads per chat (`(chatId, threadId)` PK), icons, track counts. |
| `sync_checkpoints` | `SyncCheckpointEntity` | Delta sync watermarks (`oldestScannedMessageId`, `newestScannedMessageId`). |
| `playlists` | `PlaylistEntity` | User playlists (`id`, `name`, `description`, `artworkUri`, `createdAtEpochMs`). |
| `playlist_tracks` | `PlaylistTrackCrossRef` | Ordered playlist-track join table (`(playlistId, trackId)` PK, `position`). |
| `download_tasks` | `DownloadTaskEntity` | Download queue state, progress bytes, local path, error messages. |
| `download_cache` | `CacheEntryEntity` | Cache entries with `isPermanentOffline` flag and `lastAccessedEpochMs` for LRU eviction. |
| `activity_logs` | `ActivityLogEntity` | Structured local operational logs (`category`, `level`, `message`). |

- **Verified Migration Path**: Explicit Room migrations exist for `1→2` (`bpm`), `2→3` (`telegramRemoteFileId` + duplicate Telegram cleanup + unique index), `3→4` (`public_channels` & metadata fields), `4→5` (removes deprecated `public_channels` data while preserving personal Telegram tracks), and `5→6` (`albumArtist`, `releaseYear`, `channelCount`, `audioCodec`).

### DataStore & Encrypted Storage
- **`SettingsDataStore` (`user_settings.preferences_pb`)**: Stores theme mode, crossfade duration, EQ preset & 10 band gains, preamp, clipping protection, Auto-EQ, loudness normalization, shuffle/repeat, sleep fade-out toggle, lock-screen lyrics toggle, lyric offset, active Telegram account slot, proxy settings, cache cap, SAF tree URI, playback checkpoint (`lastTrackId`, `lastPositionMs`), and login flags.
- **`ListeningBehaviorStore` (`listening_behavior.preferences_pb`)**: JSON-serialized behavioral signals per track (starts, completions, early skips), artist/keyword affinity, and time-of-day genre histogram (`Morning`, `Afternoon`, `Evening`, `Late Night`).
- **`SecureCredentialStore`**: Uses AndroidKeyStore (`AES/GCM/NoPadding`) via `SharedPreferences` (`music_player_secure_store`) to encrypt Telegram API credentials, proxy password, and YouTube session cookies.

---

## 13. Permissions

Declared in `app/src/main/AndroidManifest.xml`:

| Permission | Type | Why It Is Requested |
| :--- | :--- | :--- |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Normal | Telegram TDLib MTProto, YouTube Music extraction/downloads, LRCLIB lyrics |
| `WAKE_LOCK`, `FOREGROUND_SERVICE` | Normal | Keep background audio playback and active downloads alive |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Normal (Android 14+) | `MusicLibraryService` background playback & lock-screen media controls |
| `FOREGROUND_SERVICE_DATA_SYNC` | Normal (Android 14+) | `SystemForegroundService` for WorkManager YouTube downloads |
| `POST_NOTIFICATIONS` | Runtime (Android 13+) | Playback media notification & download progress notifications |
| `READ_MEDIA_AUDIO` | Runtime (Android 13+) | Scan and read local device music files via `MediaStore` |
| `READ_EXTERNAL_STORAGE` (`maxSdkVersion="32"`) | Runtime (<= Android 12) | Legacy local audio scanning |
| `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="29"`) | Runtime (<= Android 9) | Legacy saving and direct audio tag editing |
| `MANAGE_EXTERNAL_STORAGE` | Special App Access (Android 11+) | Optional All Files Access for direct `/sdcard/Music/Musicplayer/` & tag edits |

- **Onboarding Helper (`FirstLaunchPermissionsDialog`, `PermissionOnboardingHelper`)**: Guides users through audio, notification, and optional All Files Access permissions, plus Xiaomi/MIUI/HyperOS special permissions (*Show on Lock Screen*, *Display pop-up windows while running in background*, *Home screen shortcuts*).

---

## 14. Troubleshooting

- **Build Fails in `BuildConfig.java` (`illegal start of expression` on `TELEGRAM_API_ID` / `TELEGRAM_API_HASH`)**: Create `.env` at the project root with quoted values (e.g., `TELEGRAM_API_ID=""` and `TELEGRAM_API_HASH=""`) because `.env.example` leaves those keys unquoted and empty.
- **Telegram Login Unavailable / Native Error**: Confirm you are running on an **`arm64-v8a`** device/emulator (`app/build.gradle.kts` excludes `armeabi-v7a`, `x86`, and `x86_64`), and ensure valid `TELEGRAM_API_ID` & `TELEGRAM_API_HASH` are configured in `.env` or entered in-app.
- **YouTube Playback Stalls or 403 / Expired URLs**: YouTube Music stream URLs expire periodically and may fail on restricted networks; retry the track, clear temporary stream cache in Settings, or configure an HTTP/SOCKS5 proxy under `Cài đặt > Proxy mạng`. Note that YouTube playback streaming via ExoPlayer currently bypasses the app proxy (see [Known Limitations](#15-known-limitations)).
- **Android 10+ Tag Editing Fails on Scoped Files**: Editing tags on `content://` MediaStore URIs owned by other apps can fail if `RecoverableSecurityException` is thrown by the OS or if the file exceeds 80 MB. Grant **All Files Access** or move files into app-owned / SAF folders if needed.
- **Lock-Screen Controls or Background Playback Killed on Xiaomi/Redmi/POCO**: Open Settings → Permissions onboarding / App Info → enable *Autostart*, *No battery restrictions*, and MIUI *Show on Lock screen*.
- **TDLib Flood-Wait / Slow Sync**: Rapid repeated syncs across large channels can trigger Telegram rate limits. Use incremental sync (`Đồng bộ ngay`) instead of frequent full rescans.

---

## 15. Known Limitations

Verified from source inspection:

1. **Singleton `ExoPlayer` Released in `ViewModel.onCleared()`**: `MusicPlayerViewModel.onCleared()` calls `container.playerController.release()`, even though `playerController` is an `Application`-scoped singleton shared with `MusicLibraryService` and home widgets. Swiping/finishing `MainActivity` while the app process remains alive tears down the shared `ExoPlayer` instances.
2. **Shared Stateful `BiquadEqAudioProcessor` During Crossfade**: Both `playerA` and `playerB` share a single stateful `BiquadEqAudioProcessor` instance (carrying filter delay buffers `x1/x2/y1/y2`). Overlapping crossfades process two concurrent PCM streams through one filter state, which can cause brief audio artifacts during transitions.
3. **`TelegramRateLimiter` Not Wired in `AppContainer`**: `TelegramRateLimiter` exists in `data/telegram/`, and TDLib repositories accept `rateLimiter: TelegramRateLimiter? = null`, but `MusicPlayerApplication.AppContainer` does not instantiate or inject it—leaving metadata spacing, cooldowns, and flood circuit-breaking inactive at runtime (only `TelegramFileResolver` implements its own retry backoff).
4. **User Playlists UI Is Incomplete**: While `PlaylistAndSmartMixManager` and `LibraryScreen` support creating playlists and importing/exporting `.m3u` files, user playlist cards in `LibraryScreen` have no click handler or track-list view, and `addTrackToPlaylist()` is not wired to track rows or `NowPlayingMoreSheet`.
5. **Android Auto Browse / Playback Gaps (`MusicLibraryService`)**:
   - `NODE_PLAYLISTS` in `LibraryCallback.onGetChildren()` returns `emptyList()`.
   - `onAddMediaItems()` assigns `track.localPath ?: track.streamUri` without calling `youTubeMusicRepository.resolveAudioStreamUrl(...)`, so un-downloaded YouTube search items (`https://www.youtube.com/watch?v=...`) cannot stream directly from Android Auto.
6. **ExoPlayer HTTP Streaming Bypasses App Proxy**: `DualPlayerCrossfadeController.routingDataSourceFactory` uses `DefaultHttpDataSource.Factory()` instead of an `OkHttpDataSource` backed by `NetworkProxyManager`, so HTTP/SOCKS5 proxy settings apply to metadata extraction, artwork palette, lyrics, and WorkManager downloads, but not live ExoPlayer HTTP streaming.
7. **Widget Remote Artwork Placeholder**: `WidgetStateManager.decodeWidgetArtwork()` only decodes local file paths and returns `null` for `https://` URLs, so un-downloaded YouTube Music tracks display default placeholder artwork on Glance home-screen widgets.
8. **Google Cast Availability**: Cast requires Google Play Services (`CastContext`). Devices without GMS fall back to local audio route inspection and Android's system output switcher.
9. **ABI Restriction**: Only `arm64-v8a` native binaries are packaged in APKs (`ndk { abiFilters += "arm64-v8a" }`).
10. **Fresh-Clone / CI Build Dependency on `.env`**: Because `.env.example` defines bare `TELEGRAM_API_ID=` and `TELEGRAM_API_HASH=` without quotes, fresh builds fail in `:app:compileDebugJavaWithJavac` unless a populated `.env` is provided.

---

## 16. Testing

The repository includes **10 JVM / Robolectric test files** (`app/src/test/java/com/laughing/musicplayer/`) and **1 instrumented test** (`app/src/androidTest/`):

| Test File | Verified Coverage |
| :--- | :--- |
| `ExampleUnitTest.kt` | Template sanity test (`2 + 2 == 4`) |
| `MusicPlayerEngineTests.kt` | Vietnamese text normalization, audio format & magic-byte detection, genre classification, duplicate detection, 10-band Biquad EQ PCM16 & clipping limiter, phone/error normalization, FLAC/ID3v2 ReplayGain + BPM parsing, quality badges, YouTube cookie merge, Opus-first selection |
| `TelegramStreamingBoundsRobolectricTest.kt` | Sparse file read bounds (`computeAvailableBytesAtPosition`, `clampReadLength`), MediaItem `tg://` extras parity between search & library |
| `YouTubeUpgradeRobolectricTest.kt` | YouTube search tabs & duration filtering, Opus-first selection, progress/completed download notifications, duplicate WorkManager guard, NowPlaying download button states |
| `AiSmartPlaylistAndYouTubeRadioRobolectricTest.kt` | On-device AI Smart Mix scoring & skip penalty, `appendTracksToQueue` stale-seed rejection, Listen Now AI card & sheet UI |
| `LocalMusicScannerRobolectricTest.kt` | QAAC/ALAC badges, recursive SAF scan deduplication & metadata preservation, dual-mode scanner sheet UI |
| `NowPlayingCastAndTagRobolectricTest.kt` | MP3 ID3v2 & FLAC VorbisComment tag writing, `TrackMetadataInspector` stream fallback, Cast fallback notice, `NowPlayingMoreSheet` & `NowPlayingQueueSheet` UI |
| `OnboardingAndLiquidGlassModalRobolectricTest.kt` | Liquid Glass color tokens, Xiaomi/MIUI/All Files intent builders, `FirstLaunchPermissionsDialog`, Vietnamese voice search intent |
| `PerformanceAuditRobolectricTest.kt` | `ArtworkEffectsCache` blur/LRU caching, sleep timer & seek progress sync, bulk Room queries, immediate local search filtering |
| `ExampleRobolectricTest.kt` | End-to-end navigation, Settings consolidation, `CacheManager` eviction, LRC parsing & Hangul romanization, Telegram auth UI, Room migrations `v2→v3`, `v3→v4`, `v4→v5`, `TelegramFileResolver` recovery & progressive URI resolution, timeout assertions |
| `ExampleInstrumentedTest.kt` | Basic package context verification (`androidTest`) |

Run all JVM & Robolectric tests locally (requires a valid `.env` first):
```bash
gradle :app:testDebugUnitTest
```
> **Note**: In the clean repository state without `.env`, `:app:compileDebugKotlin` succeeds (with deprecation warnings) while `:app:compileDebugJavaWithJavac` fails on the empty `BuildConfig` fields from `.env.example`, so unit test execution requires configuring `.env` first.

---

## 17. Privacy & Security

- **Local-First Architecture**: Track metadata, listening signals, logs, and downloaded files remain on the user's device. There is no developer-hosted telemetry or analytics backend.
- **Encrypted Credentials (`SecureCredentialStore`)**: Telegram `API ID`/`API Hash`, proxy passwords, and YouTube cookie strings are stored using `AES/GCM/NoPadding` keys backed by `AndroidKeyStore`.
- **Read-Only Telegram Policy**: TDLib client code only fetches chats, topics, messages, and file bytes; it does not send messages or perform destructive account writes.
- **Cleartext Disabled**: `android:usesCleartextTraffic="false"` is enforced in `AndroidManifest.xml`.
- **Important Security Caveats (Audit Findings)**:
  - **Plaintext `cookies.txt` Export**: `YouTubeSessionCookieManager` writes session cookies in plaintext to `filesDir/cookies.txt` alongside the encrypted `SecureCredentialStore` copy, even though nothing in the networking layer reads `cookies.txt`.
  - **Cloud Backup Enabled (`allowBackup="true"`)**: `AndroidManifest.xml` enables backup while `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` currently contain only commented-out template rules, risking inclusion of Room DB, TDLib session artifacts, and `cookies.txt` in device backups.
  - **WebView Auth Domain Scope**: `YouTubeAuthScreen` enables JavaScript and `MIXED_CONTENT_COMPATIBILITY_MODE` without a domain allowlist on `shouldOverrideUrlLoading`.
  - **Never Commit Secrets**: Keep `.env`, `debug.keystore`, `.jks` signing keys, and `tdlib/` session data out of version control.

---

## 18. Roadmap / Future Improvements

- **P0 (Critical Build, Reliability & Lifecycle)**
  - Fix `.env.example` (`TELEGRAM_API_ID=""`, `TELEGRAM_API_HASH=""`) and update `.github/workflows/main.yml` to supply `.env` defaults so fresh clones and CI builds compile cleanly.
  - Remove `container.playerController.release()` from `MusicPlayerViewModel.onCleared()` so `MainActivity` destruction does not kill `MusicLibraryService` background playback; release players only if playback is idle/stopped or on service shutdown.
  - Give `playerA` and `playerB` independent `BiquadEqAudioProcessor` instances (synchronized to shared `EqState` settings) to prevent crossfade filter state corruption.
  - Instantiate and inject `TelegramRateLimiter` inside `MusicPlayerApplication.AppContainer`.
- **P1 (Security, Correctness & Feature Completion)**
  - Remove unused plaintext `cookies.txt` export from `YouTubeSessionCookieManager` and add explicit exclusions in `backup_rules.xml` / `data_extraction_rules.xml` (or set `allowBackup="false"`).
  - Route ExoPlayer HTTP/HTTPS streams through `OkHttpDataSource` backed by `NetworkProxyManager.getStreamHttpClient()`.
  - Complete User Playlists UX (`PlaylistDetailScreen`, click handler in `LibraryScreen`, and "Add to Playlist" action in `TrackRowItem` / `NowPlayingMoreSheet`) + enforce `CASCADE` foreign key on `PlaylistTrackCrossRef.trackId` and prune deleted local files during scans.
  - Resolve YouTube stream URLs in `MusicLibraryService.LibraryCallback.onAddMediaItems()` and populate `NODE_PLAYLISTS` for Android Auto.
- **P2 (Maintainability & CI Hygiene)**
  - Split `MusicPlayerViewModel.kt` (~1,512 lines) and `DualPlayerCrossfadeController.kt` (~1,325 lines) into focused feature coordinators/managers.
  - Remove unused `retrofit`/`moshi`/`logging-interceptor` dependencies and clean up the unused dummy `google-services.json` step in `.github/workflows/main.yml`.
  - Dispatch `activityLogger.exportFormattedLogs()` asynchronously instead of `runBlocking` on the main thread, and handle `RecoverableSecurityException` UI intents in `AudioTagEditor`.

---

## 19. Contributing & Maintenance

1. Preserve `signingConfigs` (`release`, `debugConfig`) in `app/build.gradle.kts` and never commit `debug.keystore`, `.env`, or release keystores.
2. Any Room entity changes require incrementing `@Database(version = ...)` in `MusicPlayerDatabase.kt` and adding an explicit `Migration` + Robolectric migration test (never rely on destructive fallback).
3. Key feature entry points for maintainers:
   - **Playback & Crossfade**: `audio/DualPlayerCrossfadeController.kt`, `audio/BiquadEqAudioProcessor.kt`
   - **Background Session & Android Auto**: `audio/MusicLibraryService.kt`
   - **Telegram TDLib**: `data/telegram/TelegramCore.kt`, `TelegramFileResolver.kt`, `TelegramAudioDataSource.kt`
   - **YouTube Music**: `data/youtube/YouTubeMusicRepository.kt`, `YouTubeDownloadWorker.kt`, `YouTubeSessionCookieManager.kt`
   - **Storage & Tags**: `data/storage/UnifiedStorageManager.kt`, `CacheManager.kt`, `OfflineMusicRepository.kt`, `AudioTagEditor.kt`
   - **UI State & Navigation**: `ui/viewmodel/MusicPlayerViewModel.kt`, `MainActivity.kt`

---

## 20. License

No `LICENSE` file is currently present in the repository root. All rights belong to the repository author (`Rustyyyyyyyy111/Musicplayer`) until an open-source license (such as MIT or Apache-2.0) is explicitly added.
