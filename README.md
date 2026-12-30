# Soundroom for Android

Offline sound mixer (binaural beats, Hemi-Sync layers, healing tones, nature, noise and generative music) that keeps playing with the screen off. Built for a Huawei Pura 70, the same way as Masareef: a native APK with the UI in a WebView, compiled without Gradle.

- UI and sound engine: `assets/index.html` (Web Audio, all sound generated on the phone, except the guided yoga voice).
- `assets/voice/hatha.js`: the spoken lines and timeline of the Gentle hatha yoga journey, made offline by `tools/voice/make_hatha.py` with the open Kokoro voice model.
- `Updater.java` / `ApkProvider.java`: the only network use. Downloads `releases/latest.json` and the APK it names from this repository, checks its SHA-256 and opens Android's installer. Android installs it only if it is signed with the same key as the installed app.
- `MainActivity.java`: WebView host. Never pauses the WebView, keeps its renderer at important priority, Back sends the app to the background.
- `PlaybackService.java`: foreground media service with a partial wake lock, audio focus, MediaSession and a lock-screen notification (Play/Pause, Stop).
- The page calls `SR.state(playing, title, subtitle)`; the service calls `srToggle()` / `srPause()` in the page.

## Install
Download the newest APK from `releases/`, open it on the phone and allow installing from that source. After that, the app offers new versions itself.

## Build
`apt install android-sdk-platform-23 android-sdk-build-tools dalvik-exchange` and a JDK, then

    KEYSTORE=/path/to/soundroom-signing.keystore KSPASS=... ./build.sh

Rules: Java 8 without lambdas, compiled against android-23; newer APIs only via reflection. Bump versionCode/versionName for each release and sign with the same keystore, or Android refuses the update.
