<div align="center">
  <img src="assets/pikadj-icon.png" width="220" alt="PikaDJ icon">
  <h1>PikaDJ</h1>
  <p><strong>AI Auto-DJ Party Mixer &amp; Android Music Player by Saurav Verse — Hook-First Remix Playback, Beat-Matched Crossfades, Dual-Deck Console &amp; Liquid Glass UI.</strong></p>
  <p>
    <a href="https://sauravverse1-ship-it.github.io/PikaDJ/">
      <img src="https://img.shields.io/badge/Website-PikaDJ-38BDF8?style=for-the-badge&logo=googlechrome&logoColor=white" alt="PikaDJ Website">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/releases/latest">
      <img src="https://img.shields.io/github/v/release/sauravverse1-ship-it/PikaDJ?display_name=tag&style=for-the-badge&color=FA2D48&logo=android&logoColor=white" alt="Latest PikaDJ Release">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/releases">
      <img src="https://img.shields.io/github/downloads/sauravverse1-ship-it/PikaDJ/total?label=Downloads&style=for-the-badge&logo=github&logoColor=white" alt="Total PikaDJ Downloads">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/actions">
      <img src="https://img.shields.io/github/actions/workflow/status/sauravverse1-ship-it/PikaDJ/build.yml?style=for-the-badge&label=APK%20Build&logo=githubactions&logoColor=white" alt="Build Status">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/blob/main/LICENSE">
      <img src="https://img.shields.io/badge/License-GPL--3.0-1C1C1E?style=for-the-badge" alt="GPL-3.0">
    </a>
  </p>
</div>

**PikaDJ** merges **[Pika Music](https://github.com/sauravverse1-ship-it/PikaMusic)**'s authentic Jetpack Compose + `hig/` Liquid Glass interface, `AppleColors`/`AppleTokens` theming, Media3 engine, and InnerTube music backend with autonomous Auto-DJ beat/key mixing, Hook-First playback, and a Dual-Deck DJ console.

- **Official Website &amp; App Page:** [https://sauravverse1-ship-it.github.io/PikaDJ/](https://sauravverse1-ship-it.github.io/PikaDJ/)
- **Companion Standard Player:** **[Pika Music](https://github.com/sauravverse1-ship-it/PikaMusic)** ([Website](https://sauravverse1-ship-it.github.io/PikaMusic/))

---

## Full Features Review

### 1. Autonomous Auto-DJ & Beat-Matched Mixing (`CrossfadeController`, `DjEngine`, `TransitionPlanner`)
- **Dual-Player Beatmatch & Harmonic Alignment:** `TrackAnalyzer`, `BeatTracker`, `KeyDetector`, and `EnergyProfile` analyze BPM, beat grids, phrase boundaries, and Camelot musical keys so `TransitionPlanner` picks the strongest transition tier (`BEATMATCHED`, `DJ_ASSISTED`, `PLAIN_CROSSFADE`).
- **Beat & Phrase Crossfading:** Continuous auto-mixing across queued streams with smooth tempo stretch/recovery, bass-swap EQ handoffs, vocal-clash separation filtering, and filter sweeps.
- **Instant Toggle Control (`DJ Remix Mode`):** Turning DJ Remix Mode off cleanly disables crossfade, Auto-DJ mixing, and hook jumping for normal full-song playback while keeping console shortcuts visible and accessible across Home, Now Playing, and the Player Menu.

### 2. Hook-First DJ Playback & Seekbar Visualization (`HookWindowPlanner`, `PlayerSlider`)
- **Smart Hook / Chorus Entry:** Jumps past slow intros into each song's chorus, drop, or energy step-up (`sectionEntryCandidate`, sustained energy peaks, `mixInCandidates`, or structured track fallback), with proactive queue pre-warming for seamless multi-song playlists.
- **Configurable Hook Playback Time:** Pick **`45s`**, **`65s` (Default)**, **`85s`**, **`105s`**, or **`Full Song`** directly inside the **DJ Remix Console** or **Settings -> Song Transitions**.
- **Seekbar Highlight & Live Timer:** Every seekbar style (`Default`, `Wavy`, `Slim`, `Waveform`, and `Player_v2`) highlights the exact active `[start .. end]` hook segment with boundary markers and displays a live `HOOK mm:ss–mm:ss · Duration (-Remaining)` badge.

### 3. Pro Dual-Deck DJ Console (`DjConsoleScreen`, `DjRemixDeckController`, `DjSamplerSynth`)
- **Dual Independent Decks (Deck A & Deck B):** Load any track from the queue to Deck A or Deck B with live waveform/phase alignment bars, vinyl jog wheel scrubbing, pitch/tempo sliders, Split Cue panning, and `LOOP` / beat `ROLL` controls.
- **Channel DSP, Stems & 3-Band EQ Kills:** Real-time stem separation (`Demucs` / fast vocal suppression mode via `VocalSuppressionAudioProcessor`), 3-band EQ kills, low/high-pass filters (`DjFilterAudioProcessor`), and crossfader curves (`SMOOTH`, `EQ PWR`, `CUT`).
- **Live Performance FX & 8-Pad Sampler:** Beat-synced **Reverb Bloom**, **Delay Blend**, **Echo Freeze**, **Tape Stop**, **Flanger**, and **Bitcrush** (`DjAmbienceAudioProcessor`, `DelayAudioProcessor`, `DjModulationAudioProcessor`), plus an interactive **8-Pad DJ Sampler** (`DjSamplerSynth`).
- **Stereo Mix Recorder (`DjMixRecorderAudioProcessor`, `DjMixTapeRecorder`):** Record live mixed sets to M4A, browse recorded mixes inside the console, and share or replay them.

### 4. AI DJ Set Builder & Harmonic Sorting (`AiDjSetBuilder`, `DjSetOrderer`)
- **One-Tap Party Set Presets & Prompt Builder:** Generate full harmonic playlists inside **AI DJ Set** (`AiDjSetBuilder`) and reorder queues by Camelot key & BPM (`AUTO-SORT`).

### 5. Liquid Glass UI, Audio Engine & Connectivity
- **PikaMusic Liquid Glass Interface:** Built with custom Cupertino primitives (`hig/`), adaptive `AppleColors` artwork chrome, `DEFAULT` / `WAVY` / `SLIM` / `WAVEFORM` seekbars, floating tab bar, Player V2, and DIY player theming.
- **InnerTube Streaming + Offline Library:** Multi-client InnerTube resolver with `ChunkedDataSource` caching, offline downloads, Android Auto (`MusicService`), local storage scanner, parametric EQ (`CustomEqualizerAudioProcessor`), bit-perfect audio mode, spatial audio (`SpatialAudioProcessor`), and loudness watchdog.
- **Lyrics, Canvas & Third-Party Integrations:** Synchronized & word-timed TTML/LRC lyrics (`lyrics/`), animated canvas artwork (`canvas/`), **Spotify** playlist import (`spotify/`), **Listen Together** party sync rooms (`listen-together-server/`), **SMB / WebDAV** network shares (`network-storage/`), **Discord Rich Presence**, **Last.fm / ListenBrainz** scrobbling, and song recognition (`integrations/`).
- **Companion Web DJ Studio (`web/`):** Express + WebSocket + React/Vite Web Audio dual-deck DJ web studio in `web/`.

---

## Screenshots

<div align="center">
  <img src="screenshots/DjConsoleUI.jpg" width="30%" alt="PikaDJ Remix Console screen">
  <img src="screenshots/DjNowPlayingUI.jpg" width="30%" alt="PikaDJ Now Playing screen with DJ Console">
  <img src="screenshots/AiDjMixUI.jpg" width="30%" alt="PikaDJ AI DJ Mix screen">
</div>

<br>

<div align="center">
  <img src="screenshots/HomeUI.png" width="30%" alt="PikaDJ Home screen">
  <img src="screenshots/AlbumUI.png" width="30%" alt="PikaDJ Album screen">
  <img src="screenshots/PlayingUI.png" width="30%" alt="PikaDJ Now Playing screen">
</div>

---

## Download PikaDJ APK

**[Download the Latest Signed PikaDJ Android APK](https://github.com/sauravverse1-ship-it/PikaDJ/releases/latest)** | **[View All Releases](https://github.com/sauravverse1-ship-it/PikaDJ/releases)**

Open the Releases page, choose the latest version (e.g., `v1.0.0.17`), and download `pikadj-<version>.apk` from **Assets**.

The **Downloads** badge at the top tracks the total number of release-asset downloads across all PikaDJ GitHub releases. Supports Android 8.0 (API 26) and later (`com.pikadj.music`).

---

## Project Structure

| Path | Responsibility |
| --- | --- |
| `app/` | Native Android Kotlin + Jetpack Compose app, screens, ViewModels, Media3 `MusicService`, `DjEngine`, and Room/DataStore |
| `hig/` | Shared Cupertino controls and Liquid Glass surfaces |
| `innertube/` | InnerTube client, search, browse, and stream models |
| `lyrics/` | Synchronized lyrics providers and TTML parser |
| `canvas/` & `artwork/` | Animated canvas and album-art extraction/caching |
| `spotify/` & `integrations/` | Spotify import, Discord RPC, Last.fm, recognition |
| `network-storage/` & `spine/` | SMB/WebDAV sources and add-on modules |
| `web/` | Companion React + Node.js Web Audio DJ Studio |

## Build Locally

```bash
./gradlew :app:assembleUniversalGmsRelease
```

## Frequently Asked Questions

- **How do I download PikaDJ APK for Android?** Open the [Latest Release](https://github.com/sauravverse1-ship-it/PikaDJ/releases/latest) or [sauravverse1-ship-it.github.io/PikaDJ](https://sauravverse1-ship-it.github.io/PikaDJ/) and download `pikadj-<version>.apk` (Android 8.0+ / API 26+).
- **What is Hook-First Remix Playback in PikaDJ?** PikaDJ automatically skips slow intros into each song's high-energy hook/chorus for a selectable `45s`, `65s`, `85s`, `105s`, or `Full Song` duration, highlighted directly on every seekbar style with a live countdown badge.
- **Can I switch back to normal full-song playback?** Yes — toggle **DJ Remix Mode** off in the DJ Console or **Settings -> Song Transitions** to resume normal full-track playback while keeping all DJ Console and AI DJ Set shortcuts accessible.

## License

Distributed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Built on top of [PikaMusic](https://github.com/sauravverse1-ship-it/PikaMusic).
