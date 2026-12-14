# YTubeR — Design

Date: 2026-12-14
Status: APPROVED 2026-12-14 by the maintainer as the main plan (0.1 design,
0.2 player, 0.3 settings, later Android TV auth). Detailed plans for
0.2 and 0.3 will be written separately before those milestones, and all
implementation work happens in GitHub branches (one branch/PR flow per
release), not by direct commits to the default branch.

## Intent and why

Build **YTubeR**, a personal Android app for watching YouTube videos and
Shorts without YouTube ads, modelled on NewPipe and LibreTube. The user
wants a working, installable app under their own name, developed in
`G:\YTubeR` and published in their own GitHub repository. The separate
project FTuber (`G:\…\FTuber` locally, `TheIOIhub/FTuber` on GitHub) must
not be touched in any way.

"Without ads" here means: no official YouTube player/WebView. Video is
played as a direct stream from an API/extractor into the app's own
Media3/ExoPlayer player, so pre-roll/in-feed ads never enter the app.
This is the LibreTube model: a front-end for YouTube over the Piped API.

## Goals

Release roadmap (maintainer decision, each step = one small version bump):

- **0.1 — Rebrand + YouTube-like app design.** A fork of LibreTube renamed
  to YTubeR that builds, installs on the TCL phone, launches, and plays
  video/Shorts, with the non-player UI aligned as closely as practicable
  to the official YouTube Android app installed on that phone: layout
  patterns, spacing, dark theme/colours, bottom navigation, video cards,
  chips, Shorts presentation, subscriptions/library/channel/search
  surfaces. The player itself keeps upstream behaviour and controls in
  0.1 (its redesign is 0.2). Close in design patterns, not in assets:
  no Google/YouTube logos, icons, or copied resources; the product name
  stays YTubeR.
- **0.2 — Player redesign + gestures.** New fullscreen control-overlay
  design (YouTube-like), polished gestures (left-half swipe = brightness,
  right-half swipe = volume, with a HUD showing the value), pinch-to-zoom,
  and screen-stretch/resize modes. Upstream already ships most of the
  plumbing (`PlayerGestureController`, `ScaleGestureDetector`,
  `BrightnessHelper`, `AudioHelper`, `CustomExoPlayerView` resize modes,
  double-tap seek overlay); 0.2 is a polish/redesign of that layer, not
  a rewrite from zero.
- **0.3 — Player and app settings.** Expand/organise settings for both
  the player (defaults for resize mode, gesture toggles/sensitivity,
  double-tap seek time, SponsorBlock behaviour, etc.) and the app
  (theme, instance, downloads, privacy toggles). Upstream settings stay
  as the starting point and keep working throughout.
- **Later (0.4+, after a feasibility spike) — Android TV authorisation
  for history/subscriptions.** Let the maintainer sign in so their real
  watch history and subscriptions can be pulled into YTubeR. The exact
  mechanism is NOT decided here and must be spiked first, because the
  candidates differ sharply: (a) upstream Piped accounts (syncs
  Piped-side data, not a Google account), (b) official YouTube Data API
  OAuth (needs the maintainer's own Google Cloud project/credentials,
  quota and verification limits; history availability is limited), or
  (c) TV-client/device-flow sign-in as used by some third-party clients
  (fragile, token-security and terms sensitive). Whatever is chosen:
  tokens stay encrypted on-device (Android Keystore), never in the repo,
  and sign-in is strictly optional — local/Piped use keeps working
  without it. Go/no-go for this milestone is decided by the spike, not
  promised blindly.
- Own GitHub repository `TheIOIhub/YTubeR`, GitHub Releases carrying the
  APKs, upstream LibreTube kept as a remote/attribution source so future
  upstream fixes can be merged.

## Non-goals

- No player redesign, gesture polish, or stretch work in 0.1, and no
  settings overhaul in 0.1/0.2 (maintainer roadmap: design in 0.1,
  player in 0.2, settings in 0.3). Upstream player/settings keep working
  unchanged until their milestone.
- No own Piped/Piped-backend server. Use upstream's public instance
  list as-is.
- No Google/Android-TV sign-in until its own later milestone (after the
  feasibility spike); no Play Store publishing at first. Distribution
  is sideloaded APK from GitHub Releases (F-Droid possible later).
- No WebView wrapper around youtube.com.
- Nothing in or about FTuber: no files, no commits, no GitHub changes.

## Anti-goals (what would make this a failure even if it "works")

- Shipping a renamed build that still shows "LibreTube" branding, icon,
  package, or links in the UI/about screen.
- Breaking upstream playback while renaming (e.g. a package rename that
  breaks manifest providers, widgets, shortcuts, or deep links).
- Losing the GPL-3.0 license/attribution, or committing signing keys.
- Touching FTuber's folder or repository.

## Constraints

- **License:** LibreTube is GPL-3.0. YTubeR keeps the `LICENSE` file and
  copyright notices intact; downstream redistribution stays GPL-3.0.
  Rebranding the product name does not remove upstream attribution.
- **Local environment (verified 2026-12-14):** empty, non-git `G:\YTubeR`;
  Temurin OpenJDK 17.0.20; Android SDK at `C:\Android\Sdk` with platforms
  android-34/35 and build-tools (no system Gradle — use the project's
  Gradle wrapper); GitHub CLI logged in as `TheIOIhub` with `repo` scope;
  `TheIOIhub/YTubeR` does not exist yet, `TheIOIhub/FTuber` does and is
  out of bounds.
- **Test device (verified via adb 2026-12-14):** TCL 6102H, Android 12
  (SDK 31), 720×1600, connected over USB. It is the primary test device
  for every milestone; the emulator is only a fallback. The official
  YouTube app (v21.49.x) is installed on it and serves as the visual
  reference — observed/for screenshotting by the maintainer, never
  extracted or copied asset-wise into YTubeR.
- **Versioning (maintainer requirement):** small steps only —
  `0.1`, then `0.2`, then `0.3`, … No jumping (no 1.0/2.0 leaps).
  `versionCode` increments by 1 on each release. Milestone names in this
  document (rebrand, player) are scope labels, not version numbers.
- **applicationId is a one-way door:** changing it after first release
  makes updates reinstall as a different app. It must be chosen before
  the release 0.1 release and then frozen.
- **Network/runtime dependency:** playback at runtime depends on public
  Piped instances being up. That affects manual testing, not the build.

## Approaches considered

1. **Fork LibreTube → rebrand to YTubeR. CHOSEN.**
   Fastest path to a working product: search, channels, subscriptions and
   playlists (via Piped), background playback, downloads, SponsorBlock,
   history, and the mature Media3 player with gestures already exist.
   Trade-offs: GPL-3.0 copyleft; dependence on public Piped instances;
   a large upstream codebase to rename carefully; keeping upstream
   merges possible means the rename should stay isolated in early,
   clearly-named commits.
2. **Fork NewPipe → rebrand.** Runs fully locally via NewPipeExtractor,
   no server needed, Shorts work as vertical videos. Rejected for v1:
   older Java codebase/UI, extractor breaks frequently when YouTube
   changes, harder to modernise the player the user wants redesigned.
3. **Build from scratch (Kotlin + Compose + Piped API + Media3).**
   Cleanest own code, but months of work (search, channels, Shorts feed,
   subscriptions, player, background playback, downloads) before a
   usable app. Rejected as the starting point; possible later.
4. **Build from scratch + own extractor (NewPipeExtractor/InnerTube).**
   No server dependency, but the most fragile option against YouTube
   anti-bot changes. Rejected.

A WebView wrapper was rejected without counting as an approach: ads and
tracking live inside the official player, so it cannot meet the goal.

## The parts decided

### release 0.1 — rebrand scope

- Fork/clone `libre-tube/LibreTube` into `G:\YTubeR`; create
  `TheIOIhub/YTubeR` on GitHub; push there. Record the exact mechanics
  (GitHub fork-then-rename vs. fresh repo + `upstream` remote) in the
  plan — criteria: upstream stays reachable as a remote for future
  merges, and the repo is named `YTubeR` from the first push.
- Product name `YTubeR` everywhere user-visible: launcher label
  (`app_name`), about screen, settings/share texts where upstream
  hardcodes its name.
- New launcher/adaptive icon (original, simple placeholder is acceptable
  for release 0.1; final artwork can come later). Upstream banner/brand assets
  that remain in the repo are either replaced or clearly upstream assets.
- **Proposed applicationId (my call, frozen before release 0.1):**
  `io.github.theioihub.ytuber` — follows the GitHub/F-Droid convention
  and is unique. Renaming the Kotlin package `com.github.libretube` to
  match, including imports, AndroidManifest entries, widget/shortcut/
  provider declarations and authorities, deep links, and any file-path
  or FileProvider authorities.
- Version: `versionName 0.1`, `versionCode` starting at 1. Each following
  release adds 0.1 to the versionName and 1 to the versionCode (0.2, 0.3,
  …). Upstream versioning scheme is not carried over.
- Keep upstream behaviour otherwise unchanged: default Piped instance
  list, SponsorBlock/ReturnYouTubeDislike/DeArrow settings, player code
  and controls, Shorts handling. No feature work in this milestone beyond
  the design alignment below.
- **YouTube-like design alignment (non-player surfaces):** screenshot the
  official app on the TCL phone (home, Shorts, subscriptions, library/
  you, channel, search, watch-page chrome around the player) and align
  YTubeR's corresponding layouts/colours/spacing/typography/bottom-bar
  to it, screen by screen. Screenshots are reference material kept
  outside the repo; no Google assets, logos, or resources are copied in.
- README: states what YTubeR is, that it is a fork of LibreTube, links
  upstream, licence note. Upstream community links (Matrix/Mastodon/
  Lemmy) are removed or replaced — they are LibreTube's channels, not
  YTubeR's.
- Artifact: signed-or-debug APK clearly labelled. Release signing keys,
  if generated, live **outside** the repo and are never committed;
  document how the maintainer recreates them.

### Player redesign scope (later change, expected release 0.2)

- Redesign the control overlay in/around `CustomExoPlayerView` and its
  layouts (`fragment_player.xml`, player control/gesture layouts) without
  breaking the service/Fragment playback logic, lock-controls, chapters,
  or background/PiP behaviour.
- Gestures: left swipe brightness via `BrightnessHelper`, right swipe
  volume via `AudioHelper`, horizontal seek and double-tap seek retained;
  add a HUD (icon + %) for brightness/volume; respect locked controls
  and scrubbing states already modelled in `PlayerGestureController`.
- Stretch/zoom: cycle Fit → Fill/Crop → Stretch (+ pinch zoom via the
  existing `ScaleGestureDetector` path), persisted via the existing
  resize-mode preference, double-tap to reset; sensible behaviour for
  vertical Shorts (fill the screen vertically).
- Thoroughly tested in fullscreen, portrait, PiP/background contexts;
  gesture conflicts with system back-swipe and volume keys checked.
- YouTube-like alignment for the player specifically: compare fullscreen
  and inline controls against the official app on the TCL phone and
  close visible gaps that are design patterns, keeping YTubeR branding
  and GPL attribution. Tested on the TCL 6102H in the first instance,
  since that is the reference device.

### Settings scope (release 0.3)

- Player settings: defaults/toggles for the 0.2 gestures and resize
  modes, double-tap seek duration, HUD visibility, SponsorBlock
  segments, speed/quality defaults — exposed in a coherent settings UI,
  persisted via the existing preference layer.
- App settings: theme/appearance, Piped instance, downloads, history/
  privacy and backup toggles. Existing upstream toggles are reorganised,
  not removed; every upstream default keeps working.

### Android TV authorisation scope (0.4+, gated by a spike)

- Spike first: try the candidate mechanisms (Goals) against a throwaway
  branch/prototype with the maintainer's own account; record which one
  actually returns that account's subscriptions and history, what it
  costs (Google Cloud project, quota, verification), how tokens are
  stored/rotated/revoked, and the maintenance risk. Go/no-go recorded
  in the repo before any production code.
- If a go: optional sign-in flow, encrypted token storage (Android
  Keystore), import/sync of subscriptions and history into the existing
  local/Piped data model, graceful fallback to signed-out use, and a
  visible "signed out" state that never blocks playback.

### GitHub

- Repo: `TheIOIhub/YTubeR`, public (my call — matches FTuber's visibility
  and the intent to distribute APKs/solicit issues; change before
  creation if private is wanted).
- Default branch and release process: decided in the plan; releases are
  GitHub Releases with changelog notes and the APK attached.
- **Branch workflow (maintainer requirement):** the default branch stays
  releasable; each version milestone is built on its own GitHub branch
  (e.g. `release-0.1`, then `release-0.2`) and merged to the default
  branch by pull request after device acceptance. Detailed plans for
  0.2 and 0.3 are written before those branches start.
- CI (GitHub Actions `assembleDebug` on push) is desirable but is a
  stretch item for release 0.1, not an acceptance criterion.

## What's left to the builder

- Exact fork mechanics and remote names (`origin`/`upstream`), branch name.
- Final icon artwork for release 0.1.
- Signing approach for the release 0.1 artifact (debug APK vs. locally-held
  release keystore) and where the keystore lives on the maintainer's PC.
- Whether CI lands in release 0.1 or right after.
- Inventory of every `libretube` string/class/asset the rename must touch
  (grep-driven checklist in the plan, verified by a post-rename grep).
- Screenshot-by-screenshot checklist of the official YouTube app on the
  TCL phone for the 0.1 design-alignment work (reference only).

## Acceptance criteria for 0.1

1. `./gradlew assembleDebug` (wrapper) succeeds from a clean checkout on
   the verified Java 17 / SDK 34-35 setup.
2. APK installs and launches on the connected TCL 6102H (Android 12);
   launcher and in-app name/icons say YTubeR. Emulator test is optional.
3. A search → open video flow plays without ads; a Short opens and plays.
   (If all public Piped instances are down at test time, record that
   instead of failing the milestone.)
4. Side-by-side on the TCL phone, main non-player surfaces (home, Shorts,
   subscriptions, library, channel, search) visibly match the official
   YouTube app's layout patterns/colour/spacing, with YTubeR branding.
5. Post-rename grep finds no user-visible "LibreTube" branding left
   (attribution in README/LICENSE/upstream remote is expected and fine).
6. `TheIOIhub/YTubeR` exists with the code pushed; `TheIOIhub/FTuber`
   and its local folder are demonstrably unchanged.
7. `LICENSE` (GPL-3.0) intact; no keystores or secrets in the repo.
