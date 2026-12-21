# Sudoic Player

[![Latest Release](https://img.shields.io/github/v/release/Apersonwithtoenail/Sudoic-Player?style=flat-square)](https://github.com/Apersonwithtoenail/Sudoic-Player/releases/latest)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(Liquid%20Glass%2013%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/Apersonwithtoenail/Sudoic-Player/releases)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=flat-square)](LICENSE)

A fast, lightweight (`~19 MB`) Android music player (`com.sudoic.app`) built on [MuwMx/YumaPlayer](https://github.com/MuwMx/YumaPlayer) and merged with [ItzSkyeYT/InterTune](https://github.com/ItzSkyeYT/InterTune)'s optical Liquid Glass UI, Living Blur visuals, and local library tooling — focused on **true offline audio ownership, studio-grade software DSP, and instant playback speed**.

---

## Highlights (v3.2.0)

### My Apps Ecosystem & OmniFetch Companion
* **Live OmniFetch Companion Bridge:** Auto-discover and connect to your PC's [OmniFetch](https://github.com/Apersonwithtoenail/OmniFetch) server over LAN/Tailscale to search & download tracks on PC (`Original / FLAC / MP3 / M4A`), stream PC tracks inside Sudoic with Living Blur + DSP + synced `.lrc`, pull tracks + `.lrc` to `Music/Sudoic/OmniFetch/`, or push the Now Playing track from `More ⋮` straight to OmniFetch.
* **OmniFetch Auto-Tagging on Exports:** Sudoic exports to `Music/Sudoic/` now embed `600×600` square JPEG cover art (`APIC` / `METADATA_BLOCK_PICTURE`), synced/plain lyrics (`USLT` / `LYRICS`), and `.lrc` sidecars automatically (toggleable in Storage Settings).
* **SystemEQ & ListenerMerge Sync:** Import/export Linux **SystemEQ** `.json` float-array presets directly in the Equalizer dialog, export listening history to **ListenerMerge** JSON, and explore Kavish's full **My Apps & Ecosystem** hub in Settings.

### InterTune Visual Engine & Liquid Glass UI
* **Optical Refractive Liquid Glass:** Powered by `io.github.kyant0:backdrop` AGSL GPU shaders on Android 13+ (with graceful frosted fallback on older devices) and live enable/intensity controls in Appearance & Player settings.
* **Audio-Reactive Living Blur:** Breathing album-art backdrop driven by a zero-allocation 3-band (Bass / Mid / High) PCM tap straight from the Media3 DSP chain.
* **Connected Full Player:** Minimalist header, connected `[ Share | ♥ Like ]` frosted pills, morphing Play/Pause squircle button, lit Shuffle/Repeat toggles, and a centered 5-segment quick-action row (`Queue | Lyrics | EQ | Sleep Timer | More ⋮`) keeping every Sudoic tool one tap away.
* **Floating Glass Chrome:** Separated floating glass Dock + floating glass MiniPlayer (with rounded-square art, borderless transport controls, and slim progress bar), plus a floating glass top Search bar & Account circle.
* **Glowing Synced Lyrics & Offline Cache:** Luminous active-line glow over Living Blur with soft vertical fade edges, frosted lyrics header with **Saved Offline** badge, and 1-tap batch offline lyrics caching for your entire library.
* **FOSS Casting (DLNA / UPnP + FCast):** Stream local & remote tracks with cover art and live volume/seek control to smart TVs, speakers, and FCast receivers on Wi-Fi — zero Google Play Services required.

### Studio-Grade Software DSP & Audio Pipeline
* **10-Band Media3 Biquad EQ:** Pure software biquad filter bank inside ExoPlayer/Media3's `AudioProcessor` chain — works consistently across Bluetooth, wired headphones, and speakers without OEM audio-effect bugs.
* **AutoEq Headphone Profiles:** Built-in AutoEq profile search and import applied directly to the 10-band EQ.
* **Preamp, Volume Boost (>100%) & Soft Limiter:** Clean software volume boost up to `200%` with soft-clipping protection.
* **Software Spatial Audio / Crossfeed & Per-Device Auto-EQ:** Headphone crossfeed stage and automatic EQ profile switching per output device.
* **Software Freeverb Stereo Reverb & Audio Vibes:** Zero-allocation 4-comb / 2-allpass stereo reverb paired with 1-tap **Slowed + Reverb**, **Deep Slowed**, **Nightcore**, **Sped Up**, and **Concert Hall** presets.
* **True ReplayGain / EBU R128 & Crossfade Curves:** Configurable loudness targets (`-18 / -14 / -11 LUFS`), real-time adaptive leveling for untagged local files, and selectable **Equal Power**, **Smooth S-Curve**, or **Clear Dip** crossfade curves.
* **Advanced Sleep Timer:** Smooth 15-second fade-out, plus *End of Track* and *End of Queue* options with live countdown on the player bar.

### Offline Ownership, Local Library & Backups
* **Direct Audio Exports (`Music/Sudoic/`):** Export downloads directly to `Music/Sudoic/<Artist>/<Album>/` via Android `MediaStore` in **Original, MP3, M4A, FLAC, or WAV**, plus **Prevent Fake Lossless** passthrough so lossy streams are never bloated into fake FLAC files, and **Share Audio File** from the song menu.
* **Live Download Speed & Wi-Fi-Only Mode:** Real-time `MB/s` / `KB/s` progress indicators and automatic pause/resume on mobile data.
* **1-Tap Offline Mode:** Instant toggle right on the Home quick bar to browse and play offline tracks seamlessly.
* **Local Media Scanner & Folder Tree Browser:** Multi-artist tag scanner and clean folder hierarchy browser for local music collections.
* **Automated Backups (SAF):** Scheduled background backups (`SudoicAutoBackupWorker`) to any Storage Access Framework folder with configurable schedule, retention, and manual trigger.

### Speed, Discovery & Footprint
* **Slim ~19.25 MB Arm64 APK:** Cut APK size by 43% (from ~35 MB) by replacing heavy bundled Japanese morphological dictionaries with pure-Kotlin Kana romanization and stripping unused ABIs.
* **Fast Covers & Instant Playback:** Capped thumbnail decode sizes, HTTP/2 OkHttp image loader with 30% RAM cache, persistent InnerTube/NewPipe disk cache, and a responsive `450ms` playback startup buffer.
* **On-Device Smart Taste Engine:** Private local listening intelligence that keeps Home shelves and `Similar to` recommendations fresh.

---

## Download & Install

1. Grab the latest signed `app-foss-mobile-arm64-release.apk` from [GitHub Releases](https://github.com/Apersonwithtoenail/Sudoic-Player/releases/latest).
2. Install directly on Android 8.0+ (`arm64-v8a`). Upgrades from previous Sudoic releases install cleanly in-place without losing your library or settings.

See [CHANGELOG.md](CHANGELOG.md) for the full release history from `v1.3.0` to `v3.2.2`.

---

## Credits & License

Sudoic Player is free and open-source software licensed under the **GNU General Public License v3.0** ([LICENSE](LICENSE)).

* Forked from [MuwMx/YumaPlayer](https://github.com/MuwMx/YumaPlayer) (and upstream ArchiveTune / InnerTune contributors).
* Optical Liquid Glass UI patterns, Living Blur background, and local scanner architecture inspired by and ported from [ItzSkyeYT/InterTune](https://github.com/ItzSkyeYT/InterTune) (GPL-3.0).
* AGSL Liquid Glass backdrop rendering powered by [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (`io.github.kyant0:backdrop`).
