# PAPYDJ-MUSIC — Professional DJ Engine Upgrade

## Architecture decision

This repository already contains a substantial native Android DJ implementation. The upgrade must strengthen that implementation rather than introduce a second player or a parallel DJ engine.

The current architecture observed on the `main` branch includes:

- Android playback through Media3 / ExoPlayer.
- Two-player handoff and overlap through `CrossfadeController`.
- DJ state, player registration, analysis-aware mixing and transition effects through `DjEngine`.
- Persistent beat/key/structure analysis through `TrackAnalyzer` and the native `nexamusic_analysis` C++ library.
- Transition planning through `TransitionPlanner`.
- Prompt/seed-based song selection through `AiDjSetBuilder`.
- Existing native CMake build at `app/src/main/cpp/analyzer/CMakeLists.txt`.

These are the correct foundations for a mobile autonomous DJ. Do not replace them with Mixxx or run two competing playback stacks.

## Recommended production stack

| Capability | Production choice | Integration point |
|---|---|---|
| Decode, stream, queue and playback | Existing Media3 / ExoPlayer | `MusicService` |
| Two-deck mixing and handoff | Existing active + standby ExoPlayers | `CrossfadeController` |
| Beat grid, tempo and musical structure | Existing C++ analyzer + `TrackAnalyzer` | `TrackAnalysis`, `BeatGrid` |
| Key-aware set ordering | Existing `DjSetOrderer` / `TransitionPlanner` | AI set creation and transition planning |
| EQ, filters, delay, reverb and tails | Existing Media3 audio processors + `DjEngine` | DJ processor chain |
| AI selection and set building | Existing `AiDjSetBuilder` | Candidate discovery and queue creation |
| Low-latency native live input/output (only if a future feature needs it) | Android Oboe, Apache-2.0 | Separate native monitor/scratch subsystem; not a replacement for Media3 |
| Optional advanced time-stretching | Rubber Band only after licensing and device benchmarks | Native PCM processor; do not add until the app has a supported PCM insertion point |

## Why Essentia, aubio and Mixxx are not added as dependencies here

The repository already has a native analysis pipeline and analysis-driven transition planning. Adding Essentia or aubio now would duplicate BPM/beat analysis, increase APK size and CPU/RAM use, and introduce additional license obligations. Mixxx is a desktop DJ application and its GPL code is not a drop-in Android audio engine. Its workflow and UX are useful references, not a library to blindly embed.

Rubber Band's open-source licensing and native integration requirements must be reviewed before bundling it in a distributed build. A commercial license may be required depending on distribution and the selected license. Do not ship it until that review is complete.

Oboe is Apache-2.0, but it is not automatically an improvement to the current Media3 playback path. Use it only for a concrete low-latency native feature that Media3 cannot provide, such as live microphone/instrument monitoring. Keep the existing player as the music playback authority.

## Required engineering upgrades

### 1. Make analysis confidence explicit

Every automatic mix decision should consume analysis confidence, not just a BPM/key value. When confidence is low or missing, fall back to a safe transition instead of forcing beat sync or harmonic mixing.

### 2. Protect playback on modest Android devices

- Keep expensive analysis off the playback thread.
- Reuse the existing bounded/background analysis executors and persistent analysis cache.
- Limit concurrent analysis and refine tracks opportunistically.
- Do not hold decoded full-track PCM buffers in memory.
- Degrade gracefully to ordinary crossfade when thermal state, battery saver, memory pressure or analysis availability requires it.

### 3. Keep the mix musically safe

- Match tempo only within a bounded range; avoid extreme pitch/time changes.
- Prefer compatible keys only when both key estimates are trusted.
- Align transitions to phrase/downbeat information when confidence permits.
- Keep a transparent/equal-power fallback for missing or unreliable structure data.
- Never allow DJ effects to leave the player in a permanently filtered or muted state after a handoff.

### 4. Autonomous set behaviour

The AI set builder should generate a queue from authorised sources and the user's available library. The engine should maintain a rolling queue, pre-analyse upcoming tracks, select transitions from measured track data, and adapt the next selections to user commands and energy targets. Catalogue access remains subject to each source's availability and terms; do not promise unrestricted commercial streaming or downloads.

### 5. Real-device validation

Before calling this production-ready, validate:

- Two-player overlap and handoff with local files and supported streams.
- No gaps, duplicated audio, clipping or stuck filters during transition.
- BPM/key confidence fallback and tracks with missing analysis.
- Long continuous sessions, queue exhaustion and failed/unavailable sources.
- Bluetooth route changes, audio focus interruptions, calls and headset disconnects.
- Thermal throttling, Battery Saver and low-memory devices (including 4 GB RAM).
- Recording/export output, if enabled, against the actual mixed PCM output.
- All supported ABIs and Android API levels declared by the app.

## Licensing gate

The app's current project license is GPL-3.0. Before adding third-party native code, record the exact version, license text, source offer/notice obligations, ABI coverage and distribution impact. Apache-2.0 Oboe is generally a simpler fit. Do not assume GPL-only or AGPL libraries can be embedded without reviewing compatibility and distribution obligations. Keep any proprietary/commercially licensed DSP optional and document its license requirements.

## Acceptance criteria

A feature is complete only when it changes real audio or real set selection, has automated tests for its decision logic, builds for the supported Android variants, and passes device playback tests. A screen, mock control, metadata-only BPM label or concatenation of MP3 files is not an implementation of professional DJ mixing.

## Current scope of this change

This document records the architecture and dependency decision for the professional DJ upgrade. It does not claim that Oboe, Essentia, Rubber Band or any other new third-party DSP library has been integrated, nor does it claim a successful APK build. The existing native analyzer and Media3 DJ pipeline remain the production playback path.
