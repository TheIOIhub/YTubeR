# YTubeR Shorts Player Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the Shorts tab grid with a full-screen vertical player feed (plays immediately on the tab, swipe between shorts), released as 0.2.

**Architecture:** `ShortsFragment` hosts a vertical ViewPager2 whose pages are full-screen containers with overlay chrome. One shared ExoPlayer is re-parented into the selected page and fed by a small source-selection helper mirroring `OnlinePlayerService`'s order (SABR → generated DASH → HLS). Data/list/paging stay in the existing `ShortsViewModel`/`ShortsFetcher`.

**Tech Stack:** Kotlin, AndroidX ViewPager2 (new dependency), Media3 ExoPlayer 1.9.2 (existing), existing `MediaServiceRepository.getStreams`, `SubscriptionHelper`.

**Spec:** `docs/superpowers/specs/2026-12-14-ytuber-shorts-player-design.md`

## Global Constraints

- Branch `release-0.2` from `main`; `versionName "0.2"`, `versionCode 2` (small-step versioning).
- GPL-3.0 LICENSE/attribution intact; **FTuber untouched** (local folder and `TheIOIhub/FTuber`).
- One shared ExoPlayer for the tab; released in `onDestroyView`, paused when the tab is not started. No per-page players.
- Stream source order mirrors `OnlinePlayerService.setStreamSource` (SABR → DASH → HLS); do not refactor the service in this change.
- Likes are local visual toggles only (no ready like API exists in this codebase); comments open the watch page; share uses the system share sheet; Subscribe reuses `SubscriptionHelper`.
- Primary test device: TCL 6102H (Android 12) via adb. Normal-video regression after leaving the tab is mandatory.

## Review Focus

- Leaving the Shorts tab mid-playback must stop audio (no leaked playback over Home/other tabs) — pinned in Task 4 device steps.
- Fast swiping must not end up playing a different short than the one on screen (stale async `getStreams` results must be dropped by index) — pinned in Task 4 device steps.
- Shorts whose streams only offer SABR, only DASH-capable, or only HLS sources must each play (or fail silently to the next swipe, never crash the tab) — pinned by the Task 2 unit test + Task 5 device samples from two seed channels.
- Tap-to-pause must not fight ViewPager2 scrolling (a swipe still pages, a tap toggles) — pinned in Task 4/5 device steps.
- After using the tab, opening a normal video from Home must still work (shared players/services not corrupted) — pinned in Task 5 regression.

---

## File Structure

- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (version 0.2/2, ViewPager2 dependency)
- Modify: `app/src/main/java/io/github/theioihub/ytuber/api/ShortsFetcher.kt` (pure source-kind selection)
- Create: `app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsPlayerSource.kt` (builds the Media3 source for a `Streams`)
- Create: `app/src/main/res/layout/short_pager_item.xml` (full-screen page: player container + overlay chrome)
- Create: `app/src/main/java/io/github/theioihub/ytuber/ui/adapters/ShortsPagerAdapter.kt`
- Rewrite: `app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsFragment.kt`, `app/src/main/res/layout/fragment_shorts.xml`
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-uk/strings.xml` (only if a needed string is missing; reuse existing `yt_shorts`, subscribe/subscribed, share strings)
- Test: `app/src/test/java/io/github/theioihub/ytuber/ShortsFetcherTest.kt` (extend)

### Task 1: Branch, version 0.2, ViewPager2 dependency

**Files:**
- Modify: `app/build.gradle.kts` (versionCode 2, versionName "0.2")
- Modify: `gradle/libs.versions.toml` (`androidx-viewpager2` entry), `app/build.gradle.kts` (`implementation(libs.androidx.viewpager2)`)

**Interfaces:**
- Produces: branch `release-0.2` at version 0.2/code 2; `ViewPager2` available to Tasks 3–4.

- [ ] **Step 1: Failing check — current version/dependency state**

Run: `Select-String -Path app\build.gradle.kts,gradle\libs.versions.toml -Pattern "versionName|viewpager2"`
Expected: `versionName = "0.1"`, no `viewpager2` hits.

- [ ] **Step 2: Create branch and commit the approved design doc**

```powershell
git checkout main
git pull --ff-only origin main
git checkout -b release-0.2
git add docs/superpowers/specs/2026-12-14-ytuber-shorts-player-design.md
git commit -m "docs(0.2): approved Shorts full-screen player design"
git push -u origin release-0.2
```

- [ ] **Step 3: Bump version and add ViewPager2**

`versionCode = 2`, `versionName = "0.2"` in `app/build.gradle.kts`. Add `androidx-viewpager2 = { group = "androidx.viewpager2", name = "viewpager2", version = "1.1.0" }` to `gradle/libs.versions.toml` and `implementation(libs.androidx.viewpager2)` next to the other AndroidX deps.

- [ ] **Step 4: Build**

Run: `.\gradlew.bat assembleDebug`
Expected: `BUILD SUCCESSFUL` (dependency downloads on first run).

- [ ] **Step 5: Commit**

```powershell
git add app/build.gradle.kts gradle/libs.versions.toml
git commit -m "chore(0.2): bump version to 0.2 and add ViewPager2"
```

---

### Task 2: Stream source selection (pure logic + unit test)

**Files:**
- Modify: `app/src/main/java/io/github/theioihub/ytuber/api/ShortsFetcher.kt` (add `ShortsSourceKind` enum + `selectShortsSourceKind(streams: Streams)`)
- Test: `app/src/test/java/io/github/theioihub/ytuber/ShortsFetcherTest.kt` (extend)

**Interfaces:**
- Consumes: `Streams` fields `isLive`, `serverAbrStreamingUrl`, `videoPlaybackUstreamerConfig`, `videoStreams[].url`, `hls`.
- Produces: `enum class ShortsSourceKind { SABR, DASH, HLS, NONE }` and `fun selectShortsSourceKind(streams: Streams): ShortsSourceKind` mirroring `OnlinePlayerService.setStreamSource` order: SABR if `!isLive && serverAbrStreamingUrl != null && videoPlaybackUstreamerConfig != null`; else DASH if `!isLive && videoStreams.any { it.url?.startsWith("sabr://") != true }`; else HLS if `hls != null`; else NONE. Consumed by Task 3's source builder.

- [ ] **Step 1: Write the failing test**

Add to `ShortsFetcherTest`: construct `Streams` fixtures (see `api/obj/Streams.kt` required constructor args — copy the fields the existing code sets; give every case `isLive = false` unless testing the live guard) asserting: SABR wins when all fields present; SABR-skipped live stream with dash-capable videoStreams → DASH; non-live with only `sabr://` video URLs and `hls` set → HLS; nothing available → NONE.

```kotlin
@Test
fun `selectShortsSourceKind prefers SABR then DASH then HLS`() { /* fixtures per above */ }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat testDebugUnitTest --tests "*ShortsFetcherTest*"`
Expected: FAIL — unresolved `selectShortsSourceKind`/`ShortsSourceKind`.

- [ ] **Step 3: Implement `selectShortsSourceKind` in `ShortsFetcher.kt`**

Pure function over `Streams` fields, no Android types.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat testDebugUnitTest --tests "*ShortsFetcherTest*"`
Expected: PASS (all tests in the class).

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/io/github/theioihub/ytuber/api/ShortsFetcher.kt app/src/test/java/io/github/theioihub/ytuber/ShortsFetcherTest.kt
git commit -m "feat(0.2): add shorts stream source selection"
```

---

### Task 3: Player source builder + pager UI (layout and adapter)

**Files:**
- Create: `app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsPlayerSource.kt`
- Create: `app/src/main/res/layout/short_pager_item.xml`
- Create: `app/src/main/java/io/github/theioihub/ytuber/ui/adapters/ShortsPagerAdapter.kt`

**Interfaces:**
- Consumes: `selectShortsSourceKind` (Task 2), `PlayerHelper.createDashSource(streams, context)`, `SabrMediaSource.Factory(SabrManifest(videoId, streams))`, `HlsMediaSource.Factory(DefaultHttpDataSource.Factory())` with `YoutubeHlsPlaylistParser.Factory()` (all as used in `OnlinePlayerService`).
- Produces:
  - `fun buildShortsMediaSource(context: Context, videoId: String, streams: Streams): MediaSource?` — SABR branch uses `MediaItem.fromUri(streams.serverAbrStreamingUrl)`; DASH branch uses `MediaItem.fromUri(PlayerHelper.createDashSource(streams.copy(videoStreams = streams.videoStreams.filter { it.url?.startsWith("sabr://") != true }), context))` with mime `MimeTypes.APPLICATION_MPD` as the service does; HLS branch uses `streams.hls`; NONE → null.
  - `ShortsPagerAdapter(callbacks)` — `ListAdapter<StreamItem, VH>`; page root contains `FrameLayout @id/playerContainer` (fragment attaches the shared PlayerView here), bottom gradient scrim, right rail ids `likeBtn`, `dislikeBtn`, `commentBtn`, `shareBtn`, `subscribeBtn`, `channelAvatar`, `channelName`, `shortTitle`, `progressBar`.
  - Callbacks interface `ShortsPagerAdapter.Callbacks { fun onItemTap(item: StreamItem); fun onLikeClick(item: StreamItem); fun onDislikeClick(item: StreamItem); fun onCommentClick(item: StreamItem); fun onShareClick(item: StreamItem); fun onSubscribeClick(item: StreamItem); fun onChannelClick(item: StreamItem) }` — adapter only forwards clicks and binds title/channel/views text; fragment (Task 4) owns behaviour.

- [ ] **Step 1: Write `buildShortsMediaSource`**

One function, branches via `selectShortsSourceKind`. No service/session code.

- [ ] **Step 2: Write `short_pager_item.xml`**

Root `FrameLayout` match_parent. `@id/playerContainer` FrameLayout match_parent (PlayerView added at runtime). Bottom scrim `View` with a black→transparent gradient drawable (create `drawable/shorts_scrim.xml` vertical gradient). Right rail: vertical `LinearLayout` bottom-end above bottom info with the four rail buttons (icon + small count/under-label TextView where existing drawables exist: like/dislike/comment/share — reuse `ic_like`/`ic_dislike`/`ic_comment`/`ic_share` if present, else the same drawables sibling layouts already use; check `exo_styled_player_control_view.xml`). Bottom-left block: `channelAvatar` (40dp circle), `channelName`, `subscribeBtn` (MaterialButton, text from `@string/subscribe`/`subscribed`), `shortTitle` (2 lines max). Center `ProgressBar @id/progressBar` gone by default.

- [ ] **Step 3: Write `ShortsPagerAdapter`**

Binds title, uploader name/avatar (`ImageHelper.loadImage`), views text (`TextUtils.formatViewsString`), forwards all clicks to callbacks. Height is full-screen: root must be `match_parent` height so ViewPager2 pages fill the viewport.

- [ ] **Step 4: Build**

Run: `.\gradlew.bat assembleDebug`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsPlayerSource.kt app/src/main/res/layout/short_pager_item.xml app/src/main/res/drawable/shorts_scrim.xml app/src/main/java/io/github/theioihub/ytuber/ui/adapters/ShortsPagerAdapter.kt
git commit -m "feat(0.2): shorts pager page layout, adapter and stream source builder"
```

---

### Task 4: ShortsFragment full-screen pager playback

**Files:**
- Rewrite: `app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsFragment.kt`
- Rewrite: `app/src/main/res/layout/fragment_shorts.xml` (`ViewPager2 @id/shortsPager` vertical, `@id/progress`, `@id/emptyText` retained)

**Interfaces:**
- Consumes: `ShortsViewModel.shorts/isLoading/loadShorts/loadMore` (existing), `ShortsPagerAdapter` + `buildShortsMediaSource` (Task 3), `MediaServiceRepository.instance.getStreams(videoId)`, `SubscriptionHelper.subscribe/isSubscribed/unsubscribe`, `NavigationHelper.navigateVideo(context, PlayerData(videoId))` for comments.
- Produces: no public API changes. Behaviour: selected page plays (looping), tap pauses/resumes, leaving the tab stops playback, stale async results dropped by page index.

- [ ] **Step 1: Rewrite `fragment_shorts.xml`**

`FrameLayout` > `ViewPager2` (match_parent, `android:orientation="vertical"` via code) + centered `@id/progress` + `@id/emptyText` (gone default, `@string/shorts_unavailable`).

- [ ] **Step 2: Rewrite `ShortsFragment` playback core**

- Build one `ExoPlayer` + one `PlayerView` (resizeMode FILL, useController=false) in `onViewCreated`; `repeatMode = Player.REPEAT_MODE_ONE`.
- `ViewPager2OnPageChangeCallback.onPageSelected(position)`: cancel/ignore in-flight loads via an incrementing `loadToken`; move `playerView` into that page's `playerContainer` (`(parent as? ViewGroup)?.removeView(playerView)` first); launch `getStreams` on IO; on Main, drop result if token stale; build source via `buildShortsMediaSource`; `player.setMediaSource`, `prepare()`, `play()`.
- Preload: after a page starts, fetch streams for `position + 1` only (cache by videoId in a small map; reuse when that page is selected).
- `playerView.setOnClickListener { if (player.isPlaying) player.pause() else player.play() }`.
- Rail callbacks: like/dislike toggle local sets and button tint/text (no API); comments → `NavigationHelper.navigateVideo`; share → `Intent(Intent.ACTION_SEND)` chooser with `https://www.youtube.com/watch?v=<id>`; subscribe → coroutine `SubscriptionHelper.isSubscribed(channelId)` then subscribe/unsubscribe with `item.uploaderName/uploaderAvatar/uploaderVerified`, update button text (`@string/subscribe` when not subscribed, `@string/unsubscribe` when subscribed — those are the existing string names); channel tap → `NavigationHelper.navigateChannel(context, item.uploaderUrl)`.
- Near-end paging: `onPageSelected` with `position >= itemCount - 3` calls `shortsViewModel.loadMore()`.
- Lifecycle: `onStop` → `player.pause()`; `onStart` → resume current page if list loaded; `onDestroyView` → `player.release()` and null refs.

- [ ] **Step 3: Build**

Run: `.\gradlew.bat assembleDebug testDebugUnitTest`
Expected: `BUILD SUCCESSFUL`, tests pass.

- [ ] **Step 4: Device verification (TCL)**

Install, open Shorts tab: first short plays full-screen automatically; swipe up ×3 (wait for each to start) — playing video matches the visible page each time; tap pauses, tap resumes; like button toggles; Subscribe toggles text; leave to Home — playback stops (no audio); reopen tab — playback resumes cleanly.

- [ ] **Step 5: Commit**

```powershell
git add app/src/main/java/io/github/theioihub/ytuber/ui/fragments/ShortsFragment.kt app/src/main/res/layout/fragment_shorts.xml
git commit -m "feat(0.2): play shorts full-screen in the Shorts tab pager"
```

---

### Task 5: Regression, docs, merge and release 0.2

**Files:**
- Modify: `docs/design-0.1-layout-map.md` (Shorts entries row: full-screen tab player done; right-rail player design note), `README.md` (Shorts bullet: tab is now a full-screen player)

**Interfaces:**
- Consumes: Tasks 1–4 on `release-0.2`.
- Produces: merged `main`, tag `v0.2`, GitHub Release with debug APK (same signing caveat as 0.1 notes).

- [ ] **Step 1: Normal-video regression on device**

From Home open a regular video and play it after using the Shorts tab; open a Short from a channel's Shorts tab (existing behaviour unchanged). Expected: both play, no crash, no stuck audio.

- [ ] **Step 2: Update map + README**

Map: Shorts row status → full-screen tab player done, gestures still 0.2-later. README: Shorts bullet wording.

- [ ] **Step 3: Full verification**

Run: `.\gradlew.bat assembleDebug testDebugUnitTest` + aapt badging (expect `versionName '0.2'`, `versionCode '2'`).

- [ ] **Step 4: PR, merge, tag, release**

```powershell
git push origin release-0.2
gh pr create --base main --head release-0.2 --title "release 0.2: Shorts full-screen tab player" --body "..."
gh pr merge <n> --merge
git checkout main; git pull --ff-only origin main
git tag v0.2; git push origin v0.2
cp app\build\outputs\apk\debug\app-debug.apk YTubeR-0.2-debug.apk
gh release create v0.2 YTubeR-0.2-debug.apk --title "YTubeR 0.2" --notes "..."
Remove-Item YTubeR-0.2-debug.apk
```

Release notes must state: Shorts tab full-screen player added; still debug-signed (uninstall previous debug build before installing a future signed release).

- [ ] **Step 5: Close-out checks**

`gh release view v0.2` shows the APK; `gh repo view TheIOIhub/FTuber --json pushedAt` unchanged from `2026-12-09T14:22:36Z`.
