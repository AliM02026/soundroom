# Notes for Claude

## Release a new version (same method as Masareef)
1. Bump `android:versionCode` (integer, +1) and `android:versionName` in AndroidManifest.xml.
2. Run `./build.sh` with the project keystore (KEYSTORE, KSPASS). The keystore is never committed.
3. Copy `build/Soundroom.apk` to `releases/Soundroom-<versionName>.apk`, update `releases/latest.json` (versionCode, versionName, apk URL, sha256, notes), commit and push to `main`. Installed apps pick it up on next open (checks at most every 6 hours, or Updates > Check for updates).
4. Delete release APKs older than the previous two to keep the repo small.

## Rules
- Code is Java 8 without lambdas (the `dx` dexer), compiled against android-23. Newer APIs only via reflection.
- All sound is generated in `assets/index.html` (Web Audio), except the guided voice: `assets/voice/hatha.js`, made by `tools/voice/make_hatha.py` (edit the script there and rerun it). The WebView keeps `setBlockNetworkLoads(true)`; only `Updater.java` may use the network, and only for this repository.
- Keep personal data out of this repository.
- Avoid clicks and dropouts: keep `latencyHint:.2`, start notes at least 0.4 s ahead of `ctx.currentTime`, fade every note to silence before `stop()`, and request audio focus only when playback starts.
- Background playback depends on: no `web.onPause()`/`pauseTimers()`, renderer priority IMPORTANT, `PlaybackService` foreground + wake lock, and the page's 1–2 s look-ahead scheduling. Keep all four.
