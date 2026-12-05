# Sudoic Player

A custom Android music player fork of [MuwMx/YumaPlayer](https://github.com/MuwMx/YumaPlayer) (`com.sudoic.app`), built for offline audio ownership, fast downloads, and personalized local recommendations.

## Fork Additions & Changes

* **Direct Audio File Exports (`Music/Sudoic/`):** Automatically exports both standard downloads (`.m4a`) and lossless tracks (`.flac`) into `Music/Sudoic/<Artist>/<Album>/` via Android `MediaStore` (`IS_PENDING` handled for instant MediaScanner indexing), plus a **Share Audio File** action in the song menu.
* **Live Download Speed & Progress:** Streams in 64 KB chunks with real-time `MB/s` / `KB/s` speed and percentage indicators in the notification shade, song menu, and floating download toolbar.
* **Improved Home Recommendations:** Expands local listening windows and filters out already-played tracks from `Similar to` shelves so home feeds stay fresh.
* **Full Sudoic Rebrand & Cloud CI:** Rebranded across UI strings, package ID (`com.sudoic.app`), and automated release builds via GitHub Actions (`sudoic.yml`).
