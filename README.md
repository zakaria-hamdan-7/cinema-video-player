# Cinema Player

A lightweight, fast, zero-dependency native Android video player built with pure Android SDK APIs (Android 7.0 – Android 16).

## Features

### Gesture-Driven Video Player
- **Horizontal Swipe-to-Seek**: Drag anywhere across the screen to scrub forward or backward with live video frame thumbnail previews and exact time deltas.
- **Double-Tap Seek**: Stacked left/right double-tap rewind & forward (configurable `5s`, `10s`, `15s`, `30s`).
- **Hold for 2.0x Speed**: Long-press on the video to play at `2.0x` and release to return to normal speed.
- **Brightness & Volume Gestures**: Vertical swipe on the left side adjusts screen brightness (with memory); right side adjusts volume, plus software volume boost up to `200%` (`LoudnessEnhancer`).
- **Pinch-to-Zoom & Aspect Modes**: Two-finger pinch zoom (`75%`–`300%`) plus `Best Fit`, `Fill / Crop`, `Stretch`, `16:9`, and `Original`.
- **Interactive Controls**: Previous/Next within the current folder, playback speed (`0.5x`–`2.0x`), repeat/auto-play modes, screen lock, smart auto-orientation, Picture-in-Picture (PiP) with remote transport actions, A-B loop repeat, and sleep timer.
- **Frame Capture & Animated GIF Export**: Capture native-aspect-ratio PNG screenshots or create `3s`/`5s` animated GIF clips saved directly to `Pictures/CinemaPlayer`.
- **Subtitles & Embedded Tracks**: Switch embedded audio/subtitle tracks and load external `.srt`, `.vtt`, and `.ass`/`.ssa` subtitles (with UTF-8 and Windows-1256 auto-detection, timing sync offset, and size/background styling).

### Background Audio Playback
- Continue listening with the phone screen turned off or locked via a Foreground Media Service (`BackgroundAudioService`).
- Native lock-screen media controls (`Previous`, `Play/Pause`, `Next`, `Stop`) and Bluetooth headset support.
- Seamless live synchronization back to video playback when unlocking the device.

### Folder Explorer & Resume Memory
- **Persistent Folder Navigation**: Enter any video folder, play or skip through videos, and press Back to return directly to the exact same folder and scroll position.
- **Continue Watching & Auto-Resume**: Automatically checkpoints playback progress every 2 seconds so you can pick up right where you left off after reopening the app.
- **List & Grid Views**: Switch between list and 2-column thumbnail grid views, search instantly, sort by date/name/size/duration, or browse custom storage/SD folders via SAF.
- **Localization**: Built-in English and Arabic (`ar`) support with in-app language switching.

## Build Instructions

### Option 1: Direct Android SDK Build (No Gradle / Offline)
Requires JDK 11+ and Android SDK (`platforms/android-34` and `build-tools/35.0.0`):

```bash
export ANDROID_HOME=/path/to/android-sdk
./build_apk.sh
```

The signed APK is generated at `build/CinemaPlayer.apk`.

### Option 2: Android Studio
Open the root directory in Android Studio and build the `:app` module (`minSdk 24`, `targetSdk 34`).

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/cinemaplayer/app/
│   ├── MainActivity.java            # Folder browser, Continue Watching, Grid/List, Settings
│   ├── PlayerActivity.java          # Fullscreen gesture player, PiP, tracks, capture tools
│   ├── BackgroundAudioService.java  # Foreground media service for screen-off playback
│   ├── FolderNavigationState.java   # Folder & scroll state machine
│   ├── SeekCalculator.java          # Adaptive seek & aspect/zoom transform math
│   ├── FramePreviewExtractor.java   # Async scrub frame thumbnail cache
│   ├── SubtitleParser.java          # SRT / WebVTT / ASS parser with smart charset detection
│   ├── AnimatedGifEncoder.java      # Pure-Java GIF89a LZW encoder
│   ├── MediaRepository.java         # MediaStore & SAF video library loader
│   ├── ThumbnailLoader.java         # LRU-cached async thumbnail loader
│   ├── PlaybackPrefs.java           # Persistent playback & settings storage
│   ├── LocaleHelper.java            # In-app locale wrapper
│   ├── FolderItem.java
│   └── VideoItem.java
└── res/                             # Layouts, vector drawables, themes, EN & AR strings
```

## Author

Zakaria Hamdan
