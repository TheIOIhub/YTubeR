# YTubeR

An alternative YouTube frontend for Android — videos and Shorts without ads.
Built on open-source components (see Credits below) under the GPL-3.0 license.

[![GPL-v3](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](https://www.gnu.org/licenses/gpl-3.0.en.html)

> YTubeR is not affiliated with YouTube or Google. Streaming goes through
> public [Piped](https://github.com/TeamPiped/Piped) instances (selectable in
> settings), so availability depends on the instance you pick.

## Preview

Screenshots taken on a real device:

<p align="center">
  <img src="screenshots/preview.jpg" alt="YTubeR previews: home feed, Shorts player, video player and trending categories" width="900">
</p>


## Features

Core features:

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

Added in YTubeR 0.2:

- Shorts tab is now a full-screen player like the official app: a short plays
  immediately, swipe up/down moves between shorts, tap pauses/resumes

Added in YTubeR 0.2.1:

- "All" is the default trending category on Home (mixed feed from all categories)
- Shorts shelves are also inserted into the trending feed after every 5 videos,
  with different thumbnails in each block
- Shorts feed draws from more channels in shuffled order and supports pull-to-refresh
- Release builds are now signed with the project release key

Added in YTubeR 0.2.2:

- Fixed a crash when entering fullscreen or rotating the phone from a video
- Tapping a short on the home screen now opens it in the fullscreen Shorts tab

Added in YTubeR 0.2.3:

- Shorts discovery redesigned: the Shorts tab now follows the same reel
  sequence as the official app (Innertube), so channels no longer repeat —
  with a persistent seen-store, subscription shorts mixed in, the sequence
  seeded from the last watched short, and the old channel aggregation kept
  as a fallback
- Home trending categories: Travel, Mixes, Films, Wildlife, Recent uploads
  added (search-backed, localized queries)
- Pull-to-refresh on Home now advances to fresh trending pages instead of
  reloading the same first page
- The screen no longer dims while watching Shorts; dislike now means
  "don't recommend this channel"

Added in YTubeR 0.2.4:

- Fixed Home pull-to-refresh showing the same videos: trending charts have
  no pagination in the extractor, so refresh now filters out already-shown
  videos (seen-store) and surfaces unseen ones instead of reloading page 1
- "Don't recommend channel" is now also available on the watch page (⋮ next
  to Subscribe) and on channel pages, with undo — long-press on home and
  search cards already had it

Added in YTubeR 0.2.5:

- Fixed the "Add to playlist" dialog overflowing in portrait: the Create
  playlist and Add to playlist buttons are now stacked vertically instead
  of side by side, so both stay visible
- The "Donate" menu item and the About screen card now point to this
  repository instead of LibreTube's GitHub

Added in YTubeR 0.3:

- Optional YouTube account connection (Settings → Account): sign in
  with an Android TV-style device code to pull your real subscriptions,
  watch history and playlists into the local database. Read-only and
  additive, no writes to your account; syncs automatically on app
  start (throttled) — a video watched on youtube.com shows up in the
  app without pressing anything. The token is stored encrypted
  (AndroidKeyStore); disconnect revokes it. Unofficial API — use at
  your own risk
- Home feed for connected accounts is personalized (the same
  recommendations as youtube.com) in the "All" category; home
  pull-to-refresh now really refetches the subscriptions shelf and
  advances the feed
- Trending "Music" category no longer comes from the intermittently
  empty charts kiosk — it is search-backed like Travel/Mixes/etc.
- Watch page recommendations are now a vertical list with endless
  pagination instead of a single horizontal page
- Library redesigned: Playlists first, then a recent-history preview
  block that loads immediately on open

Added in YTubeR 0.3.1:

- With a connected YouTube account (Settings → Account), the comments
  sheet now has an input bar: post comments under videos and replies to
  comments without leaving the app, using the same TV sign-in. Live-chat
  messages cannot be sent yet — the TV token is rejected for chat

Added in YTubeR 0.3.2:

- Rotating the device to landscape while watching a video now always
  enters fullscreen instead of opening the split video/recommendations
  layout, even with "Auto-fullscreen" turned off; rotating back to
  portrait exits fullscreen
- Fixed a crash when hardware keys were pressed before the search menu
  was initialized

Added in YTubeR 0.3.3:

- Home: Bookmarks and Playlists are shown above the Trending section so
  they are no longer buried under the trending feed; the "Featured" home
  content toggle is renamed to "Subscriptions" to match the block
- Shorts: the top app bar is hidden on the Shorts tab for more room, and
  home Shorts previews are larger with less overlay text
- Trending categories (Gaming/Trailers/Podcasts/Live/Music) now load via
  search-backed queries with pagination/refresh, fixing categories that
  stayed stale or returned no videos (notably Trailers/Podcasts)

Added in YTubeR 0.3.4:

- Home/Trending: pull-to-refresh now picks a different trending offset and
  shuffles refreshed results so home and trending categories don't repeat
  the same pool; the category screen uses the same refresh variation and
  Shorts are shuffled on forced reload
- Notifications: the app requests notification permission on Android 13+ and
  adds 5/10 minute check intervals

Added in YTubeR 0.3.5:

- Notifications for new videos and livestreams now arrive reliably:
  - permission checks are Android-version aware, and Android 13+ asks for
    notification permission on startup and in notification settings
  - the last-checked timestamp is no longer advanced while notification
    permission is missing, so streams detected without permission are not lost
  - the first check initializes a baseline instead of staying at zero, so
    notifications work even if the Subscriptions tab was never opened
  - changing notification settings reschedules the worker only after the new
    preference is saved; the 5/10 minute check intervals are kept

Added in YTubeR 0.3.8:

- Fixed subscription notifications not firing in the background (including
  5-minute checks): the app no longer replaces a scheduled/finished WorkManager
  run on every process start, and short intervals reschedule safely after each run
- Added separate notification toggles for new videos, Shorts, and live streams
  (Shorts notifications default to on)
- Fixed first-run/live-only baseline handling so new content can be detected after
  enabling notifications, and do not advance the feed timestamp when opening the
  Subscriptions tab
- Fixed a crash in the notification worker when Data Saver mode was enabled

## Roadmap

Versions move in small steps (`0.1`, `0.2`, `0.3`, …):

- **0.1** — rebrand + YouTube-like app design
- **0.2** - Shorts full-screen tab player; player redesign
  continues next: volume/brightness gestures with HUD, pinch-to-zoom and
  screen-stretch modes
- **0.2.1** - home and Shorts modernization
- **0.2.2** - fullscreen crash fix and home Shorts tap navigation
- **0.2.3** - Shorts reel-discovery redesign; keep-screen-on in Shorts;
  new trending categories; home refresh pagination
- **0.2.4** - home refresh seen-store fix; don't-recommend-channel on watch
  and channel pages
- **0.2.5** - playlist dialog button overflow fix; own donate link
- **0.3** — optional Android TV-style account authorisation,
  personalized home feed, paginated watch recommendations,
  Library redesign (this release)
- **0.3.1** - post comments and replies with a connected account
- **0.3.2** - fullscreen on landscape rotation; search menu crash fix
- **0.3.3** - home layout tweaks, bigger Shorts previews, reliable trending categories
- **0.3.4** - fresh home/trending refresh results; notification permission and 5/10 min intervals
- **0.3.6** - refreshed Appearance: 6 new accent palettes, 4 new theme modes (AMOLED/System AMOLED/Dim/Warm), and 9 new generated app icons
- **0.3.7** - renamed Home trending block title to "? ??????" (Ukrainian)
- **0.3.5** - reliable new video/livestream notifications and permission handling
- **0.3.8** - reliable background notifications for videos, Shorts, and live streams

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

### Release workflow

1. **Test builds first (hybrid).** Main on-device testing uses the signed
   release build — it updates in place over the installed release build
   (same signature, app data preserved) and matches what users get:

   ```powershell
   .\gradlew.bat assembleRelease
   adb install -r app\build\outputs\apk\release\app-release.apk
   ```

   When a crash or bug is unclear, temporarily install the debug build for
   investigation instead (clean install on a spare device/emulator, or
   uninstall first — the debug signature differs, so app data is not
   carried over): readable stack traces with file/line (release traces are
   R8-obfuscated), HTTP BODY logging, and debuggable access to app data
   (`run-as`). Reinstall the signed release build afterwards for final
   verification.

2. **Wait for confirmation.** Only after the changes are confirmed working
   on the device:
3. **Release.** Bump `versionCode`/`versionName`, push, build the signed
   release APK, and publish a GitHub Release with it attached (renamed to
   `YTubeR-<version>.apk`):

   ```powershell
   .\gradlew.bat assembleRelease
   gh release create v<version> --title "YTubeR <version>" YTubeR-<version>.apk
   ```

Release builds use a signing keystore kept **outside** this repository
(`keystore.properties` next to `build.gradle.kts`, see upstream's
`signingConfigs` handling). Never commit keystores or passwords.

## Credits

- SponsorBlock, Return YouTube Dislike and DeArrow teams for their APIs.

## License

GNU GPLv3, see [LICENSE](LICENSE). YTubeR is free software: you can use,
study, share and modify it under the terms of the GPLv3.
