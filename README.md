# Dhvani

**Dhvani** (`in.satishyadav.dhvani`, v1.0.0) is a 100% standalone, offline-only native Android audio recorder with zero backend servers, zero cloud dependencies, zero analytics SDKs, and no `INTERNET` permission.

## Architecture & Features
- **Auto-Naming & MediaStore Storage (`RecordingFileNameGenerator`)**: Automatically names finished recordings `YYYYMMDD_REC0xx.<ext>` (scanning both Room and MediaStore to avoid collisions) and commits them atomically (`IS_PENDING`) to the device's public `Music/Dhvani/` directory.
- **Dual Recording Pipelines (`DhvaniRecordingService`)**:
  - **Basic Mode (Default)**: Hardware `MediaRecorder` (`AudioSource.MIC`, `OutputFormat.OGG`, `AudioEncoder.OPUS`, `48000` Hz, `64000` bps) producing `.ogg` files with `start`, `pause`, `resume`, `stop`, and `delete`.
  - **Advance Mode**: Dedicated `Dispatchers.IO` 16-bit PCM `AudioRecord` loop with:
    - **Multi-Mic Noise Cancellation**: `AudioManager.getMicrophones()` primary/beamforming selection, `VOICE_COMMUNICATION`, hardware `NoiseSuppressor` + `AcousticEchoCanceler`, and real-time RMS `SpectralNoiseGate` fallback.
    - **Auto-Gain Control (AGC)**: Hardware `AutomaticGainControl` toggle.
    - **5 Streaming Formats**: OPUS (`.ogg`, 48 kHz, 64 kbps), AAC (`.m4a`, 44.1 kHz, 128 kbps), MP3 (`.mp3`, 44.1 kHz, 128 kbps via native `libmp3lame 3.100`), AMR-WB (`.awb`, 16 kHz, 23.85 kbps), and OPUS Lite (`.ogg`, 16 kHz, 24 kbps).
- **Offline Audio Format Converter (`AudioConverterEngine`)**: Pick any `audio/*` file via Android's document picker (`OpenDocument`), decode to 16-bit PCM with `MediaExtractor` + `MediaCodec` (with automatic channel mapping and sample-rate resampling), re-encode to OPUS (`.ogg`), AAC (`.m4a`), MP3 (`.mp3` via LAME), WAV (`.wav`), or AMR-WB (`.awb`), and save `<originalBaseName>_converted.<ext>` directly into `Music/Dhvani/` + Room.
- **Built-in In-App Audio Player (`DhvaniAudioPlayer`) & Room WAL Storage**: Local SQLite index (`DhvaniDatabase`) with Media3 ExoPlayer (`media3-exoplayer` + `media3-ui`) playing directly from `MediaStore` URIs with reactive progress, speed controls (`1.0x`, `1.25x`, `1.5x`, `2.0x`), and auto-pause on recording start.
- **5-Family Paired Day/Night Theme Engine**: Coffee (default: Daylight Latte / Night Espresso), Aquatic Blue, Lavender, Emerald Sage, and Crimson Slate with 06:00 / 18:00 auto-scheduling and instant top-bar toggling.

## Cloud / CLI Build
```bash
./gradlew assembleRelease
```
The release APK is exported to `app/build/outputs/dhvani/release/dhvani.apk` (with R8 minification and resource shrinking enabled).
