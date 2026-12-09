# AWM RICH Player v2.0

Android video player (Kotlin, Jetpack Compose, Media3 ExoPlayer).

## Make the APK from your phone (no Android Studio)

1. Create a new repository on github.com and upload all files from this zip (keep the folders, including `.github`).
2. Open the **Actions** tab, choose **Build APK**, tap **Run workflow** (it also runs on every upload).
3. Wait about 5 to 8 minutes until it turns green.
4. Open the finished run, scroll to **Artifacts**, download **AWM-RICH-Player-APK**, unzip it and install `app-debug.apk`.

## Included in v2.0

- **A — Screen Layout & Controls:** Top bar (back, title, HDR badge, Cast, Quality, CC, Audio/EQ, More menu), quick row (rotate, mute, audio-only mode, speed selector, PiP), floating screenshot button, seek bar with thumbnail preview, skip 5/10/15/30 s, A-B repeat, frame-by-frame step, sleep timer, lock, aspect ratio & crop/zoom
- **B — Audio & Subtitles:** 5-band Equalizer, Bass Boost, Volume Boost, multi-track audio selector, external SRT/VTT/ASS subtitle loader, subtitle size, color, bottom position, and delay controls
- **C — Smart Features:** Videos, Folders, Recently Played, Watch History, Favorites, Playlists, PIN-protected Private Folder (move & restore), seek-bar thumbnail preview, and Background Audio (`MediaSessionService`)
- **D — Video Quality & Stream Info:** Brightness, Contrast, Saturation, Sharpness adjustments, Resolution Cap (Auto/1080p/720p/480p), Hardware Acceleration toggle, HDR badge & stream inspector (FPS, bitrate, codecs, decoder), Chromecast hook, and Animated GIF Maker
