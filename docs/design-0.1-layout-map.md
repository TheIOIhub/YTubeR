# YTubeR 0.1 — design layout map

Reference screenshots (official YouTube app + current YTubeR build, captured
on the TCL 6102H via adb) are kept **outside** the repo in
`%LOCALAPPDATA%\Temp\opencode\ytuber-ref\` (`ref-*.png`, `ytuber-*-cur.png`).
They are design-pattern references only: no Google assets, logos, or
resources are copied into YTubeR. Player surfaces are excluded (0.2 scope).

## Shared theme (Task 4)

| Official pattern observed | YTubeR today | Files | Planned change |
|---|---|---|---|
| Neutral monochrome UI: near-black background, white primary text, grey (`#AAAAAA`-ish) secondary text, dark-grey (`#272727`-ish) chips/containers, white Subscribe pills | Default accent is dynamic Material You ("my") on Android 12+, else blue — surfaces/text/buttons are blue-tinted | `helpers/ThemeHelper.kt` (`updateTheme` default), `res/values/colors.xml` (`monochrome_theme_*` light+dark), `res/values/themes.xml` + `res/values-night/themes.xml` (`Theme.Monochrome`) | Default accent → `monochrome`. Retune monochrome palettes: dark bg/surface `#0F0F0F`, onBg/onSurface `#F1F1F1`, onSurfaceVariant `#AAAAAA`, surfaceVariant `#272727`, primary `#F1F1F1` on `#0F0F0F`, primaryContainer `#272727` on `#F1F1F1`; light bg/surface `#FFFFFF`, onBg `#0F0F0F`, surfaceVariant `#F2F2F2`, onSurfaceVariant `#606060`, primary `#0F0F0F` on `#FFFFFF`. Other palettes untouched (still user-selectable). |
| Bottom bar: icons only, no text labels, dark bar | Labels shown for the selected tab (`labelVisibilityMode="selected"`), bar tinted by dynamic colour | `res/layout/activity_main.xml` (`bottomNav`), `res/menu/bottom_menu.xml` | `labelVisibilityMode="unlabeled"`. Shorts tab added in 0.1 on maintainer request (Home/Shorts/Subscriptions/Library); "+" create tab deferred (needs nav code). |
| Splash: app glyph centred on app background | Upstream bird glyph (`drawable/splash_icon.xml`, tint `#222`) | `res/drawable/splash_icon.xml`, `res/values/themes.xml` (`SplashScreenTheme`) | Replace splash vector with the YTubeR "Y" path (same geometry as launcher monochrome icon). |
| Toolbar: compact wordmark left, bell+search icons right, no overflow | Large two-tone wordmark (hardcoded "LibreTube" in `ThemeHelper.getStyledAppName`), search + overflow icons | `res/layout/activity_main.xml` (toolbar), `res/menu/action_bar.xml`, `helpers/ThemeHelper.kt` | Wordmark text → `YTubeR` in Task 6 branding audit (same helper). Icon tint follows retuned monochrome `onSurface`. Bell icon and wordmark font changes deferred (need code/feature work). |

## Per-surface (Task 5, after Task 4 tokens)

| Surface | Official pattern | YTubeR files | Planned change (0.1) | Status |
|---|---|---|---|---|
| Home feed | Chip row under toolbar; full-width cards: edge-to-edge 16:9 thumb, avatar+title below, grey metadata, `•••` at right | `layout/fragment_home.xml` (trending grid `spanCount=2`), `layout/trending_row.xml` (8dp margins, 8dp radius, bold 15sp title, default-colour channel text), `values/style.xml` (`HomeCategoryTitle`) | Grid `spanCount` via `@integer/home_span_count` (1 portrait default, 2 in `layout-land` values); card side margins 8dp→0, radius 8dp→12dp, title non-bold 16sp, channel/metadata colour → `?colorOnSurfaceVariant` | done — cards in Task 4, span in Task 5; verified on TCL (1-column portrait). Endless scroll added on maintainer request: reveal batches + kiosk next page, then search-page fallback appended as you scroll. 0.2.1: "All" category is the default (merged category kiosks), and Shorts shelves are inserted after every 5 videos with per-block different thumbnails |
| Subscriptions | Channel avatar rail (unread dot); full-width feed cards; chips row | `layout/fragment_subscriptions.xml`, `layout/video_row.xml` (list row: thumb left 45%), `layout/filter_sort_sheet.xml` | Tokens only in 0.1 (colours retune inherited). Converting the list row to full-width cards needs adapter/view-type code — deferred | tokens-only done; conversion deferred (verified on TCL) |
| Library / You | Account header, pill actions, History shelf, Library rows (thumb left, title, `•••`) | `layout/fragment_library.xml`, `layout/video_row.xml`, `layout/playlists_row.xml` | Tokens only in 0.1. Row restructure of the two big pill buttons needs layout+binding changes — deferred | tokens-only done; restructure deferred (verified on TCL) |
| Search | Pill search field with mic button; suggestion rows: history icon, text, thumbnail, arrow | `layout/fragment_search_suggestions.xml`, `layout/suggestion_row.xml`, toolbar `SearchView` setup (Kotlin) | Tokens only in 0.1. Pill field needs SearchView/toolbar code changes — deferred | tokens-only done; pill field deferred (verified on TCL) |
| Channel | Header banner/avatar/name/subscribe pill; tab row | `layout/fragment_channel.xml`, `layout/channel_row.xml` | Tokens only in 0.1 (header redesign needs layout+binding work) — deferred | tokens-only done; verified on TCL (banner, white Subscribe pill, tabs, chips) |
| Shorts entries | Shorts shelf in feeds; vertical player with right action rail | No Shorts shelf layout in 0.1 upstream; shorts open through the player (`layout/fragment_player.xml`, **not edited in 0.1**) | 0.1: verify a Short opens/plays (existing behaviour). Right-rail/fullscreen design is 0.2 player scope | done: home shelf with 4 mini previews + Shorts tab is a full-screen vertical player (plays on the tab, swipe between shorts, official-style action rail and subscribe row; one shared player, service-identical factory), sourced from subscription-feed shorts first, then aggregated channel Shorts tabs; verified on TCL. Volume/brightness gestures remain later 0.2 work |
| Watch page chrome (around player) | Title, channel row with Subscribe pill, action pills row | Inside `layout/fragment_player.xml` | Not edited in 0.1 (player scope, 0.2); colours inherit Task 4 tokens | tokens-only done; verified on TCL (neutral pills/rows) |

## Deferred beyond 0.1 (need Kotlin/behaviour work, recorded honestly)

- "+" create tab in the bottom bar; bell/notifications icon in toolbar.
- Search pill field + mic button.
- Subscriptions full-width-card conversion; Library row restructure; channel header redesign.
- Shorts shelf in home/subscriptions feeds.
- Toolbar wordmark typography (compact logo-style title).

Each deferred item needs its own change (layout+binding or nav code) and is
a candidate for the 0.2/0.3 detailed plans, not silent 0.1 scope creep.
