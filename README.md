# Dhvani

**Dhvani** (`in.satishyadav.dhvani`, v1.0.0) is a 100% standalone, offline-only native Android MP3 audio recorder with zero backend servers, zero cloud dependencies, zero analytics SDKs, and no `INTERNET` permission.

## Features
- **Native LAME MP3 Engine (`libdhvanilame.so`)**: Compiles `libmp3lame 3.100` via CMake 3.22.1 (`-O3`) for `arm64-v8a` and `armeabi-v7a`, exposed through `LameEncoderJni`.
- **Foreground Studio Recording**: Real-time PCM capture via `AudioRecord` inside `RecordingService` (`foregroundServiceType="microphone"`), supporting Pause, Resume, Stop & Save, Discard, live amplitude waveform visualization, and configurable MP3 bitrate (128–320 kbps), sample rate (44.1 / 48 kHz), and Mono/Stereo channels.
- **Offline Library & Media3 Playback**: Local Room 2.7.1 SQLite database (WAL mode) with search, star filtering, rename, `FileProvider` MP3 sharing, `MediaStore` export, and Media3 ExoPlayer (`media3-exoplayer` + `media3-ui`) playback with speed control and scrubbing.
- **5-Family Paired Day/Night Theme Engine**: Coffee (default: Daylight Latte / Night Espresso), Aquatic Blue (Mist / Abyss), Lavender (Lilac / Velvet), Emerald Sage (Mint / Forest), and Crimson Slate (Alabaster / Obsidian), with automatic 06:00 / 18:00 scheduling and instant top-bar toggling.

## Cloud / CLI Build
```bash
./gradlew assembleRelease
```
The release APK is exported to `app/build/outputs/dhvani/release/dhvani.apk` (with R8 minification and resource shrinking enabled).
