# VoxMotion Studio — Architecture & Platform Notes

## Module Graph

```
:app
 ├── :feature:home
 ├── :feature:projects
 ├── :feature:editor
 ├── :feature:studios
 ├── :feature:templates
 ├── :feature:assets
 ├── :feature:export
 ├── :feature:settings
 └── :core:data
      ├── :core:model       (Pure Kotlin/JVM: schema, timeline engine, easing, SRT, templates)
      ├── :core:common      (Android Keystore AES-256-GCM store, dispatchers, formatters)
      ├── :core:design      (Material 3 light design tokens & reusable studio components)
      ├── :core:database    (Room DB: projects, snapshots, folders, assets, exports + DataStore)
      ├── :core:storage     (SAF import, SHA-256 hashes, MediaStore gallery save, cache stats)
      ├── :core:media       (MediaMetadataRetriever, thumbnailer, PCM waveform extractor, MediaRecorder, encoder inspector)
      ├── :core:rendering   (CompositionFrameRenderer, GlEffectShaders/EGL, MultiTrackAudioPreviewPlayer)
      ├── :core:export      (VideoExportEngine: MediaCodec + Surface + PCM mixer + MediaMuxer, ExportWorker)
      └── :core:network     (Nominatim geocoding, OpenAI-compatible AI/Image/STT, ElevenLabs voice)
```

## Independent Preview & Export Architecture

VoxMotion Studio intentionally does **not** depend on Media3's early-preview `CompositionPlayer`. Instead:
- Media3 `ExoPlayer` handles synchronized multi-track audio playback during editing preview.
- `CompositionFrameRenderer` deterministically composites every active visual layer (`Video`, `Image`, `Shape`, `Text`, `MapScene`, `EvidenceBoard`, `ChronologyTimeline`, `Subtitle`) along with keyframe interpolation, 16 presets, color matrices, masks, vignettes, film grain, and transitions onto any Android `Canvas`.
- Both live preview AND `VideoExportEngine` (`MediaCodec` Surface encoder + `MediaMuxer`) invoke `CompositionFrameRenderer`, ensuring exported MP4 frames match the editor composition.

## Genuine Platform Limitations & Notes

- **AI Segmentation (2.5D Foreground/Background Separation)**: On-device semantic cutout is not bundled; when no external segmentation API is configured, Photo Animation Studio clearly states that manual mask framing is used instead of faking cutout results.
- **Map Offline Tiles**: Interactive OSMDroid maps and Nominatim location search require internet access for live tiles and geocoding. The rendered stylized atlas graticule, borders, pins, routes, and vehicles remain exportable offline.
- **Single-pass PCM Audio Mix Cap**: To avoid OOM on constrained smartphones, the in-memory PCM mix buffer caps single-pass export audio mixing at 240 seconds (`48 kHz` stereo float). Longer feature-length documentaries should be exported in chapters or extended to chunked streaming ring buffers in a future iteration.
- **Device Encoding Limits**: 1440p, 4K, 60fps, and H.265 export options are dynamically gated against `MediaCodecList` hardware/software capabilities reported by each device.
- **Optional Cloud Providers**: AI Script, AI Storyboard, AI Image, AI Video, Whisper STT, and ElevenLabs Voice require user-supplied API keys stored via Android Keystore. No responses are simulated.
- **OpenGL Shader Post-Processing**: `EglOffscreenProcessor` and `GlEffectShaders` provide a reusable GPU shader pipeline for effect passes alongside hardware-accelerated `Canvas` ColorMatrix compositing.
