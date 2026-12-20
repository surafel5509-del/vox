# VoxMotion Studio

Professional native Android documentary & motion graphics editor inspired by modern editorial storytelling studios.

Built with **Kotlin 2.0**, **Jetpack Compose**, **Material 3** (Premium Light Mode with optional dark editing canvas), **Room**, **DataStore**, **Hilt**, **WorkManager**, **Android Media3 (ExoPlayer)**, **MediaCodec / MediaMuxer**, **OpenGL ES 2.0**, **OSMDroid (OpenStreetMap)**, **Coil**, and **OkHttp**.

## Key Implemented Capabilities

- **19-Module Clean Architecture**:
  - `core/`: `:core:model`, `:core:common`, `:core:design`, `:core:database`, `:core:storage`, `:core:media`, `:core:rendering`, `:core:export`, `:core:network`, `:core:data`
  - `feature/`: `:feature:home`, `:feature:projects`, `:feature:editor`, `:feature:studios`, `:feature:templates`, `:feature:assets`, `:feature:export`, `:feature:settings`
  - `:app` (Android entry point, HiltWorkerFactory, Navigation, FileProvider, adaptive launcher icon)
- **Project Management**: Create, rename, duplicate, delete with confirmation, folders, search, sort (Recent/Name/Duration), 16:9 / 9:16 / 1:1 / 4:5 / Custom formats, autosave, version snapshots, and crash-recovery checkpoints.
- **10-Track Non-Destructive Multitrack Editor**: Main Video, Secondary Video, Images, Maps, Shapes & Graphics, Text, Subtitles, Voice-Over, Music, Sound Effects — with lock/hide/mute controls, drag-to-move, magnetic snapping, left/right trim handles, split at playhead, duplicate, delete, real RMS waveform peaks, zoomable timeline, undo/redo history, fullscreen preview, and drag-to-position overlay stage.
- **Motion Graphics & Keyframe Engine**: 16 animation presets (Fade In/Out, Slide In/Out, Zoom In/Out, Pop In, Typewriter, Tracking Reveal, Mask Reveal, Wipe, Rotate In, Scale Bounce, Camera Push/Pull, Parallax Reveal), keyframe editor with Linear / Ease In / Ease Out / Ease In Out / Cubic Bézier (with live curve preview) / Hold easing, and 9 rendered visual effects + 9 transition types.
- **8 Specialized Documentary Studios**:
  1. **Documentary Map Studio** — Real OSMDroid interactive map + OpenStreetMap Nominatim location search (with offline error handling & attribution), 4 styles, pins, regions, dotted/solid routes, moving airplane/ship/train/pulse-dot markers, animated camera keyframes.
  2. **Documentary Typography Studio** — All 10 Vox-style documentary presets, 13 text animations (including typewriter, counter, highlight sweep, underline draw, animated quotes), outline/shadow/background styling, full Unicode & Amharic support.
  3. **Historical Photo 2.5D Animation Studio** — Real SAF import, Ken Burns camera motion, crop/rotate/masks, brightness/contrast/saturation/grayscale/sepia/grain/vignette/vintage paper/blur, honest manual mask / external segmentation note.
  4. **Evidence Board Builder** — Corkboard canvas, photos/documents/notes/dates/location cards, pins, animated red-string Bezier connections & camera zoom.
  5. **Chronology Timeline Builder** — Horizontal & vertical animated timelines with milestones, dates, stats, and line-draw reveals.
  6. **Audio & Voice-Over Studio** — Real `MediaRecorder` AAC/M4A microphone recording (permission handling, pause/resume, timer, live amplitude meter, playback, retake, save to timeline), SAF import, plus optional **ElevenLabs** real API integration.
  7. **Subtitle & Caption Studio** — Manual cues, Unicode/Amharic SRT import & export (`SrtCodec`), cue splitting, styling, plus optional Whisper-compatible STT hook.
  8. **AI Documentary Assistant & Storyboard** — Script & outline prompts, structured JSON storyboard generation & direct application to project tracks, AI image asset generation (strictly requires user API key; never fakes output).
- **12 Editable Documentary Templates**: Historical, Mystery, Crime Investigation, Geography, Biography, Science, Military History, Political History, Aviation History, Timeline Explainer, Map Explainer, Evidence Investigation — each constructs a real editable multi-track `DocumentaryProject`.
- **Real MP4 Video & Audio Export Engine**:
  - Shared `CompositionFrameRenderer` used identically by live preview AND MP4 export so video, images, text, shapes, maps, evidence boards, chronologies, effects, transitions, and subtitles all render into the exported video.
  - Real `MediaExtractor` + `MediaCodec` PCM multi-track audio mixer (volume, dB gain, stereo pan, fade in/out, looping, voice-over ducking, EQ gains, soft limiter) -> AAC-LC encoding -> `MediaMuxer`.
  - Hardware capability check via `MediaCodecList` & storage check via `StatFs` before export starts.
  - Persistent background `WorkManager` (`ExportWorker`) with foreground notification, frame/ETA progress, safe cancellation, MediaStore Gallery save, SAF Save-to-Folder, Play, and Share.
- **Security**: Zero hardcoded API keys. All optional provider credentials are encrypted locally using **Android Keystore AES-256-GCM**. Uses Storage Access Framework (no broad storage permissions on Android 10+).

## Build Instructions

### Prerequisites
- Android Studio Ladybug (2024.2+) or newer
- JDK 17
- Android SDK 35 (Build Tools 35.0.0)

### CLI Build & Test
```bash
# Run JVM & Android unit tests
./gradlew :core:model:test testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug
```
The generated debug APK is written to:
`app/build/outputs/apk/debug/app-debug.apk`

## CI / Automated Verification

GitHub Actions workflow `.github/workflows/android-ci.yml` runs on pushes to `main` and `arena/**`:
1. Installs JDK 17 & Android SDK
2. Runs `./gradlew :core:model:test testDebugUnitTest`
3. Runs `./gradlew :app:assembleDebug`
4. Uploads `VoxMotionStudio-debug-apk` as a downloadable workflow artifact.

## Documentation
- See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for module responsibilities, rendering design, and genuine platform limitations.
