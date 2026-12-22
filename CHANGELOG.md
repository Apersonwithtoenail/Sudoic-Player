# Changelog

All notable changes to **Sudoic Player** (`com.sudoic.app`) are documented here.

---

## [v3.5.0] — Faster DNS, Studio Audio Priority, Song-First Search & Offline Filter (`versionCode = 32`)
* **IPv4-Preferred DNS with IPv6 Fallback:** Wraps system and custom DoH DNS lookups in `InnerTubeHttp` so IPv4 connects immediately when broken IPv6 stalls, with automatic fallback on IPv6-only networks.
* **Official / Original Audio Track Priority:** Added optional `audioTrack` parsing in `PlayerResponse` and updated `PlaybackFormatSelector` to prioritize original/default audio tracks over dubbed or alternate tracks.
* **Song-Over-Music-Video Search Priority:** Stably ranks official studio audio tracks (`MUSIC_VIDEO_TYPE_ATV`) ahead of music videos (`OMV`/`UGC`) in search summary and default result lists.
* **Library `Offline` (Cached) Songs Filter:** Added an **Offline** filter chip next to **Downloaded** showing every track playable offline from either `downloadCache` or `playerCache`.
* **Download Storage-Full & Corrupt Index Safety:** Pauses downloads cleanly on `ENOSPC` / low-storage failures, guards download index cursor reads against unreadable entries, and checks free storage (`StatFs`) before exporting to MediaStore.

## [v3.4.0] — InterTune-Grade Smart Radio & Version Dedup (`versionCode = 31`)
* **New `InterTuneRadioEngine` (Ported from InterTune's `RadioPage` & `SkipSimilar`):**
  * Normalizes song titles to a canonical `versionKey` (strips `(Official Video)`, `[Lyrics]`, `(Live)`, `feat.`, etc.) so duplicate uploads of the same song never repeat in your radio queue or Home shelves.
  * Tracks session-level kept vs skipped songs/artists (`<22s` / `<35%` = skip, `>=55%` / `>=60s` = keep) to down-rank skipped songs/artists and boost artists you enjoy.
* **`RadioLadder`-Style Auto-Radio Fallback:** If `YouTube.next()` returns only 1 song on a song radio, `YouTubeQueue` automatically falls back to `YouTube.related(relatedEndpoint)` and re-ranks incoming items through `InterTuneRadioEngine`.
* **Smarter Home "Because you played" Shelves:** Prefers kept (non-skipped) recent plays as seeds (`MAX_SONG_SEEDS = 4`), filters out recently skipped songs, and deduplicates recommendations by `versionKey`.

## [v3.3.0] — Audio Stability, Auto-Radio Queues & Personalized Home (`versionCode = 30`)
* **Fixed Audio Distortion / Static:** Restored safe ExoPlayer buffer thresholds (`minBuffer = 10s`, `playback = 750ms`, `rebuffer = 1500ms`), moved `ByteOrder.nativeOrder()` before `AudioLevelMeter.analyzePcm`, added NaN/Inf/denormal guards to biquad EQ and Freeverb comb states, and tamed Freeverb feedback (`max 0.92`) and wet gain (`2.2 → 1.4`) to prevent long-track buildup.
* **Automatic InterTune-Style Radio Queues:** Enabled `followAutomixPreview = true` by default on single-song `YouTubeQueue` playback (keeping `false` for explicit playlists) so tapping any song automatically builds a full related-tracks radio queue instead of ending after one song.
* **Personalized Home & Carousel Mood Chips:**
  * Seeded `HomeSimilarRecommendationsUseCase` from recent listening history (`database.events()`) as well as `mostPlayedSongs`, dropped the overly strict `album != null` filter, bumped song seeds (`2 → 3`), and shortened cache TTL (`15m → 3m`).
  * Renamed the recommendation label to **"Because you played"**, guarded null album clicks in `SimilarRecommendationsTitle`, and moved those shelves directly below Quick Picks so they appear above generic seasonal YouTube shelves.
  * Exposed the Home mood/genre chips (`Relax`, `Feel good`, etc.) directly under the **Carousel** (`HERO`) Quick Picks default mode.

## [v3.2.2] — Bigger Home Layout, Speed Boost & Link Cleanup (`versionCode = 29`)
* **Bigger, More Explorable Home Screen:** Enlarged Home shelf cards (`156–188dp`), artist avatars (`136–168dp`), Quick Picks hero height (`340–410dp`), hero carousel height (`470–580dp`), and section spacing (`24dp`) for a bolder, easier-to-browse layout.
* **Faster Cover Art & Playback Startup:** Disabled Coil's 80ms crossfade transition for instant pop-in during fast scrolling, expanded Coil's RAM cache (`30% → 35%`) and HTTP/2 pool (`maxRequests = 80`, `maxRequestsPerHost = 32`, `24` kept-alive connections for `5 min`, `5s` connect timeout), and tuned ExoPlayer startup buffer down to `350ms` (`800ms` after rebuffer).
* **Upstream Link Cleanup:** Updated remaining `MuwMx/Sudoic` links in Onboarding, Discord RPC/Settings/Experimental, and AI OpenRouter referer to `Apersonwithtoenail/Sudoic-Player`, and removed leftover MuwMix Telegram/Ko-fi onboarding links.

## [v3.2.1] — About Section & Upstream Credits (`versionCode = 28`)
* **Creator & Maintainer Credits:** Updated the About screen lead developer card, repository links, contributors feed, and translation attribution endpoints to **Apersonwithtoenail** (`Apersonwithtoenail/Sudoic-Player`).
* **Removed Upstream Donation/Social Links:** Removed inherited MuwMix Telegram, Ko-fi, and Solana wallet links from the About identity card.
* **Visible Credits & Upstream Section:** Added a dedicated **Credits & Upstream** card list right in About crediting **MuwMix** (`YumaPlayer`), **ItzSkyeYT** (`InterTune`), **Rukamori** (`ArchiveTune`), **Kyant0** (`AndroidLiquidGlass`), **MO AGAMY** (`Metrolist`), and **Zion Huang** (`InnerTune`) under GPL-3.0.

## [v3.2.0] — My Apps Ecosystem, Live OmniFetch Bridge & Auto-Tagging (`versionCode = 27`)
* **Live OmniFetch Companion Bridge (`OmniFetchClient` & `OmniFetchScreen`):**
  * Connect over Wi-Fi or Tailscale to `Apersonwithtoenail/OmniFetch` (`:8080`), with automatic LAN subnet scanning (`/api/health`) and URL persistence.
  * Search YouTube/web audio or submit URLs straight to OmniFetch on PC with live task status polling and selectable format (`Original / FLAC / MP3 / M4A`).
  * Browse your PC's OmniFetch library (`/api/library`), stream tracks directly inside Sudoic with Living Blur, DSP, and synced `.lrc` lyrics, or pull tracks + `.lrc` sidecars to `Music/Sudoic/OmniFetch/`.
  * Added **Send to OmniFetch (PC)** action in Player `More ⋮` and a quick **OmniFetch** pill on the Home bar.
* **OmniFetch-Style Auto-Tagging on Sudoic Exports (`SudoicAudioExporter` & `StorageSettings`):**
  * Ported center-cropped `600×600` JPEG album cover embedding (`APIC` ID3v2.3 frames for MP3, `METADATA_BLOCK_PICTURE` for FLAC) and synced/plain lyrics embedding (`USLT` for MP3, `LYRICS` Vorbis comment for FLAC).
  * Supports passthrough MP3/FLAC tag injection and `.lrc` sidecar files in `Music/Sudoic/`, controlled by the new **OmniFetch Auto-Tag Exports** switch in Storage Settings.
* **My Apps Ecosystem Hub (`KavishEcosystemScreen`):**
  * Dedicated Settings screen (**My Apps & Ecosystem**, `settings/my_apps`) showcasing Kavish's open-source suite (`OmniFetch`, `SystemEQ`, `ListenerMerge`, `Lyrical`, `Wallflow`, `Moodkonsole`, `TermFetch`, `QuillInks`, `EchoHis`, `FamiliarGoof`).
  * **Bidirectional SystemEQ `.json` Preset Sync:** Auto-detects SystemEQ JSON float arrays (`[dB, ...]`) on EQ preset import and adds a 1-tap **SystemEQ .json** export button in the Equalizer dialog.
  * **ListenerMerge History Export:** Exports Sudoic's local Room playback history into Spotify-Extended-History JSON right from the Ecosystem Hub.

## [v3.1.0] — FOSS Cast, Glowing Lyrics & Power Audio (`versionCode = 26`)
* **FOSS Casting (DLNA / UPnP + FCast — Zero Play Services):**
  * Pure-Kotlin SSDP/UPnP MediaRenderer discovery + SOAP `AVTransport` & `RenderingControl` client (`SetAVTransportURI` with DIDL-Lite metadata/art, Play/Pause/Stop/Seek/Volume/live position polling).
  * Built-in Android `NsdManager` (`_fcast._tcp.`) FCast v2 receiver discovery + direct manual IP:Port entry + binary-framed TCP JSON transport.
  * Embedded Ktor CIO LAN HTTP range-seeking media & artwork proxy serving both local device files and resolved remote streams.
  * 1-tap frosted **Cast button** in the Full Player top toolbar & More menu, auto-advancing queue playback while casting and resuming local audio cleanly on disconnect.
* **Synced Lyrics Upgrade & Offline Cache:**
  * Apple Music-style **Glowing Synced Lyrics** (`LyricsGlowEnabledKey`) with vertical top/bottom fade mask and adaptive Living Blur contrast scrim.
  * Refreshed InterTune frosted Lyrics header (rounded-square art + green **Saved Offline** cloud badge) and morphing Play/Pause squircle lyrics transport pill.
  * Expanded queue lyrics preloading (up to 5 upcoming tracks + current track) + 1-tap **Cache Library Lyrics Offline** batch downloader with live progress in Lyrics Settings.
* **Power Audio Pack:**
  * **True ReplayGain / EBU R128 Loudness Normalization:** Selectable target LUFS (`-18` ReplayGain, `-14` Streaming, `-11` Loud) + real-time EBU R128 adaptive RMS leveling inside `TenBandEqAudioProcessor` for local tracks missing loudness tags.
  * **Crossfade Curve Selector:** Live switch between **Equal Power**, **Smooth S-Curve**, and **Clear Dip** in Crossfade Settings.
  * **Software Freeverb Stereo Reverb + Audio Vibes:** Pure-Kotlin zero-allocation 4-comb / 2-allpass stereo reverb in `TenBandEqAudioProcessor` with 1-tap **Audio Vibes** (`Normal`, `Slowed + Reverb`, `Deep Slowed`, `Nightcore`, `Sped Up`, `Concert Hall`) and Mix/Room Size sliders in **Tempo & Pitch** and **Equalizer**.

## [v3.0.0] — InterTune UI Overhaul (`versionCode = 25`)
* **Authentic InterTune Optical Liquid Glass:** Removed redundant manual white outlines over `kyant.backdrop` so GPU `lens(depthEffect = true)` renders InterTune's native optical glass rim; added InterTune's connected frosted segment style (`vibrancy() + blur()`, `20dp` outer / `6dp` inner corners).
* **Floating Glass Top Bar:** Replaced Yuma's top bar on Home/Search/Library with InterTune's `48dp` floating optical glass Search pill + floating Account/Settings circle over a soft top scrim.
* **Separated Floating Dock & MiniPlayer:** Split Yuma's merged bottom shell into InterTune's standalone `28dp` floating glass Dock + `24dp` floating glass MiniPlayer (`8dp` gap).
* **InterTune MiniPlayer:** Replaced the spinning CD and wavy circle progress ring with a `48dp` rounded-square cover, crisp title/artist, borderless Prev / Play-Pause / Next buttons, and a `2dp` bottom progress bar.
* **InterTune Connected Full Player:**
  * Minimalist top bar with drag handle and frosted Collapse & More buttons.
  * Connected `[ Share | ♥ Like ]` frosted pill pair next to song metadata.
  * Airy 5-control transport row featuring InterTune's **Morphing Play/Pause Squircle** (`36dp` circle paused → `18dp` squircle playing) + lit Shuffle/Repeat toggles.
  * Centered 5-segment Connected Frosted Quick-Action Row (`Queue | Lyrics | EQ | Sleep Timer | More ⋮`) preserving 1-tap access to every Sudoic feature.
* **Home Quick Controls:** Clean borderless `36dp` pills for `Offline Mode`, `Local & Folders`, and `Smart Taste`.

## [v2.3.0] — Living Blur & Full-Chrome Glass (`versionCode = 24`)
* Ported InterTune's **Audio-Reactive Living Blur** background (`LivingField` / `LivingBackground`) driven by a zero-allocation 3-band (Bass / Mid / High) PCM tap inside `TenBandEqAudioProcessor`.
* Added Living Blur enable & color-mode toggles in Appearance and Player Customization settings.
* Decoupled top bar chrome outside `layerBackdrop(appBackdrop)` for clean zero-recursion glass refraction.

## [v2.2.1] — Liquid Glass Lens Stability Fix (`versionCode = 23`)
* Fixed `UnsupportedOperationException` on Android 13+ when custom non-`CornerBasedShape` outlines were passed to `kyant.backdrop` `lens()` effects (added shape guard + real `RoundedCornerShape(24.dp)` on the MiniPlayer pill).

## [v2.2.0] — Optical Liquid Glass, Speed & Slim APK (`versionCode = 22`)
* Integrated `io.github.kyant0:backdrop:1.0.6` for real Android 13+ AGSL optical refractive Liquid Glass.
* **43% Smaller APK (`~35 MB → 19.25 MB`):** Removed the 33.4 MB `kuromoji-ipadic` dictionary (replaced with pure-Kotlin Kana romanization) and fixed `abiFilters` so unused `x86_64` / `armeabi-v7a` native libraries are no longer bundled into `arm64-v8a` builds.
* **Major Loading Speedups:** Fixed oversized `1360×1360` cover decode bug, upgraded Coil to HTTP/2 OkHttp (`maxRequests = 64`) with 30% RAM cache, removed scroll-time `Palette` loops from Library cards, added persistent 10 MB OkHttp disk cache for InnerTube/NewPipe, and lowered initial playback buffer to `450ms`.

## [v2.1.0] — Liquid Glass Foundation (`versionCode = 21`)
* Introduced `LocalLiquidGlassConfig` and DataStore preferences (`LiquidGlassEnabledKey`, `LiquidGlassIntensityKey`) with live UI controls in Appearance and Player Customization.

## [v2.0.0] — InterTune Core Merge (`versionCode = 20`)
* **1-Tap Offline Mode:** Instant offline browsing/playback switch integrated across Home and playback state.
* **Local Media Overhaul:** Multi-artist local tag scanner and Folder Tree Browser.
* **On-Device Smart Taste Engine:** Local listening intelligence for fresher Home recommendations.

## [v1.5.0] — Audio Polish, Lossless Safety & Speed (`versionCode = 19`)
* Added **Prevent Fake Lossless** passthrough so lossy streams are never bloated into fake FLAC exports.
* Added **Software Spatial Audio / Crossfeed** and **Per-Device Auto-EQ** switching.
* Upgraded **Sleep Timer** with 15-second fade-out, *End of Track*, and *End of Queue* modes, plus a Now Playing DSP indicator badge.
* First wave of network and playback latency optimizations.

## [v1.4.0] — 10-Band Software DSP & AutoEq (`versionCode = 18`)
* Added **10-band Media3 biquad `AudioProcessor` DSP** (`TenBandEqAudioProcessor`) running cleanly across Bluetooth, wired headphones, and speakers.
* Added **AutoEq headphone profile search & import** directly inside the Compose Equalizer dialog.
* Added **Preamp, Clean Volume Boost (`100–200%`), and Soft Limiter** controls wired into DataStore.
* Permanently hardened GitHub Actions release keystore signing in `app/build.gradle.kts`.

## [v1.3.1] — Storage & Auto-Backup Settings UI (`versionCode = 15`)
* Exposed **Export Format** (`Original / MP3 / M4A / FLAC / WAV`) and **Download on Wi-Fi Only** toggle in Storage Settings.
* Added full **Auto-Backup** UI in Backup & Restore (enable toggle, SAF folder picker, schedule, retention, and manual trigger).

## [v1.3.0] — Audio Exporter & Auto-Backup Backend (`versionCode = 14`)
* Added `SudoicAudioExporter` for exporting downloaded tracks directly to `Music/Sudoic/` in MP3, M4A, FLAC, or WAV.
* Added Wi-Fi-only download pausing and `SudoicAutoBackupWorker` scheduled background backups.
