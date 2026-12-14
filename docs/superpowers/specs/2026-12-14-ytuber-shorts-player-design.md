# YTubeR Shorts tab full-screen player — Design (short)

Date: 2026-12-14
Status: APPROVED by maintainer (full-screen in-tab player, release 0.2)

## Intent and why

The 0.1 Shorts tab is a grid; tapping a short opens the regular watch page.
The maintainer compared it with the official YouTube app, where the Shorts
tab is a vertical full-screen player feed: a short plays immediately on the
tab, swiping changes the short, and the player chrome (right action rail,
channel row) overlays the video. YTubeR's tab must behave the same way.

## Goals

- Shorts tab becomes a vertical full-screen pager: current short fills the
  screen and plays immediately; swipe up/down moves to next/previous short.
- Tap toggles play/pause; the current short loops.
- Overlay chrome like the official app: right rail (like/dislike, comments,
  share) and bottom-left channel avatar + name + Subscribe button + title.
- Works with the existing Shorts data (`ShortsViewModel`: subscription-feed
  shorts first, then aggregated seed-channel Shorts tabs).

## Non-goals

- Volume/brightness gestures and the general player redesign (maintainer's
  later detailed 0.2 plan); this change only gives the Shorts tab its player.
- No integration with the background `OnlinePlayerService`/miniplayer:
  the tab owns its player and releases it when the tab is left.
- Comments open the regular watch page (no in-tab comments sheet in this change).

## Constraints

- Release branch `release-0.2` from `main`; versionName `0.2`, versionCode `2`
  bumped at branch start. Small-step versioning unchanged.
- One shared ExoPlayer instance for the tab, moved into the current page's
  container on page selection (no per-page players).
- Stream source order mirrors `OnlinePlayerService.setStreamSource`
  (SABR, then generated DASH, then HLS) without refactoring the service;
  builder may extract a small shared helper only if it stays mechanical.
- GPL-3.0 and FTuber-untouched constraints from the main spec still apply.

## Approaches considered

1. **Custom vertical pager with one shared player (CHOSEN).** ViewPager2
   (vertical) of full-screen pages; the single ExoPlayer is re-parented to
   the selected page and fed `Streams` from `getStreams(videoId)`
   (next page preloaded). True official-YouTube behaviour on the tab itself.
2. **Embed PlayerFragment in pager pages (rejected).** It is bound to the
   playback service/MediaController and carries full watch-page UI; several
   instances in a pager would fight over one service player.
3. **Open watch page in auto-fullscreen (rejected).** Exists upstream
   (`autoFullscreenShortsEnabled`) but the maintainer explicitly wants
   playback on the Shorts page itself, not a navigated-to video page.

## Decisions (maintainer-approved, my calls marked)

- Like/dislike: toggle visual state in-tab; wire to existing account APIs
  only if a ready helper exists, otherwise local-only for this change.
- Subscribe: reuse the existing subscription subscribe/unsubscribe helpers
  and subscribed-state check from the channel/watch UI.
- Share: system share sheet for the video URL (existing share helper/intent).
- Comments button: navigate to the regular watch page for that video.
- Builder's choice: preload distance (next item only), exact source-branch
  code sharing, overlay layout specifics inside the official-pattern sketch.

## Acceptance

On the TCL device: Shorts tab opens playing full-screen; swipe up/down
changes shorts and playback follows; tap pauses/resumes; rail buttons and
Subscribe behave as above; leaving the tab stops playback (no audio leak);
no crash returning to Home and playing a normal video afterwards.
