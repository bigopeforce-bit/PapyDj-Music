<div align="center">
  <img src="assets/pikadj-icon.png" width="220" alt="PikaDJ icon">
  <h1>PikaDJ</h1>
  <p><strong>AI Auto-DJ Party Mixer &amp; Music Player — 100% PikaMusic Liquid Glass Design + InnerTube Backend + NAUX Party Mixing.</strong></p>
  <p>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/releases">
      <img src="https://img.shields.io/github/v/release/sauravverse1-ship-it/PikaDJ?display_name=tag&style=for-the-badge&color=FA2D48&logo=android&logoColor=white" alt="Latest PikaDJ Release">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/actions">
      <img src="https://img.shields.io/github/actions/workflow/status/sauravverse1-ship-it/PikaDJ/build.yml?style=for-the-badge&label=APK%20Build&logo=githubactions&logoColor=white" alt="Build Status">
    </a>
    <a href="https://github.com/sauravverse1-ship-it/PikaDJ/blob/main/LICENSE">
      <img src="https://img.shields.io/badge/License-GPL--3.0-1C1C1E?style=for-the-badge" alt="GPL-3.0">
    </a>
  </p>
</div>

**PikaDJ** merges **PikaMusic**'s authentic Jetpack Compose + `hig/` Liquid Glass interface, `AppleColors`/`AppleTokens` theming, Media3 engine, and InnerTube music backend with **NAUX**-style autonomous Auto-DJ party mixing enabled out of the box.

---

## Features

### Auto-DJ & Mixing Engine (Enabled by Default)
- **Beat-Matched Crossfade & AutoMix**: `DjEngine`, `BeatTracker`, `KeyDetector` (Camelot harmonic wheel), and `EnergyProfile` match tempo and keys across tracks automatically.
- **Creative Transition DSP**: Reverb Bloom, Delay Blend, Echo Freeze, Tape Stop, bass-swap EQ, and sweep filters built natively into ExoPlayer/Media3 audio processors.
- **NAUX Party Vibe Generator**: One-tap party presets inside **AI DJ Mix** (`Bollywood Party Bangers`, `Punjabi Club Hits`, `Desi Hip-Hop`, `EDM Festival Drops`, `Late Night Romantic`, `Bollywood Retro`, `Sufi Chill`) ordered by `DjSetOrderer`.
- **Hook-Aware Cueing**: `TransitionPlanner` cues incoming tracks past quiet intros straight toward energetic hooks.

### PikaMusic Liquid Glass UI & Playback
- **Full PikaMusic Design System**: Frosted refractive Liquid Glass surfaces (`hig/`), Cupertino controls, adaptive `AppleColors` album-art backgrounds, and **Home**, **Album/Playlist**, and **Now Playing** screens.
- **InnerTube Streaming + Chunked CDN Proxy**: Multi-client fallback (`ANDROID_VR`, `VISIONOS`, `IOS`, `WEB_REMIX`) with `ChunkedDataSource` bounded-range streaming.
- **Lyrics, Artwork & Integrations**: Word-timed lyrics, animated canvas artwork, Spotify import, SMB/WebDAV shares, Discord RPC, Last.fm, and Listen Together rooms.
- **Companion Web Studio (`web/`)**: Express + React Web Audio DJ Studio included in `web/`.

---

## Screenshots

<div align="center">
  <img src="screenshots/HomeUI.png" width="30%" alt="PikaDJ Home screen">
  <img src="screenshots/AlbumUI.png" width="30%" alt="PikaDJ Album screen">
  <img src="screenshots/PlayingUI.png" width="30%" alt="PikaDJ Now Playing screen">
</div>

---

## Download PikaDJ APK

**[View PikaDJ Releases & Download the Full Signed Android APK](https://github.com/sauravverse1-ship-it/PikaDJ/releases)**

Supports Android 8.0 (API 26) and later (`com.pikadj.music`).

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

## License

Distributed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE). Built on top of [PikaMusic](https://github.com/sauravverse1-ship-it/PikaMusic).
