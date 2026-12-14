# YTubeR

An alternative YouTube frontend for Android — videos and Shorts without ads.
YTubeR is a fork of [LibreTube](https://github.com/libre-tube/LibreTube) (GPL-3.0),
renamed and redesigned by TheIOIhub. Upstream remains the source of playback,
Piped API integration and most features; see Credits below.

[![GPL-v3](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](https://www.gnu.org/licenses/gpl-3.0.en.html)

> YTubeR is not affiliated with YouTube or Google. Streaming goes through
> public [Piped](https://github.com/TeamPiped/Piped) instances (selectable in
> settings), so availability depends on the instance you pick.

## Features

Inherited from LibreTube:

- No ads or tracking while watching videos and Shorts
- Search, channels, subscriptions, playlists, watch/search history
- Downloads and background playback
- Optional accounts/sync via Piped and the LibreTube sync server
- [SponsorBlock](https://sponsor.ajay.app/) segment skipping,
  [ReturnYouTubeDislike](https://www.returnyoutubedislike.com/) statistics,
  [DeArrow](https://dearrow.ajay.app/) titles/thumbnails (all optional)

Added / changed in YTubeR 0.1:

- Rebranded as YTubeR (name, original launcher icon, package `io.github.theioihub.ytuber`)
- Neutral YouTube-like design: monochrome dark theme by default, icon-only
  bottom navigation, edge-to-edge video cards, single-column home feed in portrait
- Home feed loads more videos as you scroll down
- Shorts shelf on the home screen (4 mini previews) and a dedicated Shorts tab;
  shorts come from your subscription feed first, then aggregated channel Shorts tabs
- Update checks point at this repository's releases

## Roadmap

Versions move in small steps (`0.1`, `0.2`, `0.3`, …):

- **0.1** — rebrand + YouTube-like app design (this release)
- **0.2** — player redesign: new controls, volume/brightness gestures with HUD,
  pinch-to-zoom and screen-stretch modes
- **0.3** — expanded player and app settings
- **Later** — optional Android TV-style authorisation to pull your real
  watch history and subscriptions (after a feasibility spike)

## Build

Requirements: JDK 17 and the Android SDK (compile SDK 36; device/emulator
Android 12+ recommended for testing — `minSdk` is 26).

```powershell
.\gradlew.bat assembleDebug
# APK: app\build\outputs\apk\debug\app-debug.apk
```

Install on a connected device:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Release builds use a signing keystore kept **outside** this repository
(`keystore.properties` next to `build.gradle.kts`, see upstream's
`signingConfigs` handling). Never commit keystores or passwords.

## Credits

- [LibreTube](https://github.com/libre-tube/LibreTube) — the upstream project
  this app is forked from. Thank you to its authors and contributors.
- [Piped](https://github.com/TeamPiped/Piped) — the API backend used for
  streaming, search and subscriptions.
- SponsorBlock, Return YouTube Dislike and DeArrow teams for their APIs.

## License

GNU GPLv3, see [LICENSE](LICENSE). YTubeR is free software: you can use,
study, share and modify it under the terms of the GPLv3.
