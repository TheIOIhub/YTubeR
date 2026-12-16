# Android TV-style auth — live spike findings (2026-12-16)

Branch: `spike/android-tv-auth`. Research memo: `RESEARCH.md` (copy of
`docs/research/2026-12-16-android-tv-auth-feasibility.md`; `docs/` is
git-ignored in this repo). Spike script: `spike.py` (modes: `probe-tv`,
`poll`, `poll-once`, `refresh`, `innertube`, `structure`, `page2`) +
`skeleton.py`. All token state lives outside the repo
(`%TEMP%\ytuber-tv-spike\`); values were never printed/committed.

## Live results (real account, user-approved device code)

| Check | Result |
|---|---|
| Scrape `youtube.com/tv` → base.js → `clientId:"…" , "…"` (YouTube.js `CLIENT_IDENTITY` regex) | ✅ client_id `861556708454-d6dlm3lh05idd8npek18k6be8ba3oc68.apps.googleusercontent.com`, secret found (len 24) |
| `POST youtube.com/o/oauth2/device/code` (JSON, scopes `http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content`) | ✅ 200 — `verification_url=https://www.google.com/device`, `expires_in=1800`, `interval=5` |
| Poll `youtube.com/o/oauth2/token` (`code` + `grant_type=http://oauth.net/grant_type/device/1.0`) | ✅ `authorization_pending` → success after user entry; granted scope `…/auth/youtube …/youtube-paid-content`, refresh token issued |
| Refresh (`grant_type=refresh_token`) | ✅ 200, `expires_in≈69188` (~19h), no new refresh token issued (keep old) |
| `account/accounts_list` TVHTML5+Bearer | ✅ 200, `accountItemSectionRenderer` present (no UC channelId in TV shape; identity signal = 200 + accountItem) |
| `account/accountMenu` TV | 404 — do not use (WEB/cookie surface) |
| `browse FEhistory` TVHTML5+Bearer | ✅ 200, page1 = 15 tiles (`tileRenderer`×15, `contentId`=videoId, title in `metadata.tileMetadataRenderer.title.simpleText`, uploader in `lines[0]` runs, thumbnail 480px, Shorts via `onSelectCommand.reelWatchEndpoint`) |
| `FEhistory` unauthenticated control | 401 — auth is doing the work |
| `FEhistory` continuation | ✅ token under `continuation` key (len 82, not `continuationCommand`); page2 = 15 new videoIds, 0 overlap |
| `browse FEchannels` TVHTML5+Bearer | ✅ 200, 20 tiles (`contentId`=UC channelId, name in title.simpleText, avatar in header thumbnails); no continuation token/renderer on page1 (single page, or exactly 20 subs — see open Q) |
| `browse FEsubscriptions` | ✅ 200, 40 videoIds — this is the subs *video feed*, not the channel list; not used for import |

TV request anatomy that worked: context `clientName=TVHTML5`,
`clientVersion=7.20260311.12.00` (YouTube.js `Constants.CLIENTS.TV`),
headers `X-YouTube-Client-Name: 7`, `Authorization: Bearer <access_token>`,
Cobalt UA, `?key=AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8&prettyPrint=false`
(same public key the app already uses unauthenticated in `ReelShortsFetcher`).

## NO-GO gates (from RESEARCH.md §5.4) — status after live spike

1. Device flow both identities fail → **passed** (scrape identity works).
2. FEhistory/FEchannels 400/404 → **passed for this account** (200s above);
   caveat: single account tested.
3. `accounts_list` stable identity → **partial**: 200 + accountItem, but TV
   shape carries no channelId; pull-only merge doesn't need it.
4. Refresh dies <24h → **passed so far** (refresh 200 within minutes).
5. PO/attestation on /browse → not observed (no PO token sent).
6. FEchannels pagination termination → single page observed; additive-only
   merge regardless (never delete local rows on pull).
7. Shipping embedded scrape/secret publicly → **still NO-GO for public
   release without legal/ToS review**. Runtime scrape (no hard-coded secret
   in APK beyond what google.com/tv itself serves) mitigates but does not
   clear this. v1 = opt-in, default off, sideload/personal build posture.

## Open questions

- Does the test account have >20 subscriptions? (distinguishes "FEchannels
  complete in 1 page" from "TV truncates at 20"). Asked to user.
- History `duration` not present in TV tile metadata (only resume-% overlay);
  imported rows get `duration=null` (renders as live-ish in some UI paths —
  acceptable v1; thumbnails still open correct player via videoId).

## Recommendation

**GO for opt-in read-only pull implementation** (manual trigger, additive
merge, refresh-token-only persistence encrypted with AndroidKeyStore,
Bearer allowlist to browse/accounts_list only, no writes, no PO/cookies).
Design/plan: `PLAN.md`.

## Phase 2 (2026-12-16, user feedback: auto-pull history + playlists)

Live probes (`playlists_probe.py`, `vl_probe.py`, `dataapi_probe.py`):
- `FEplaylist_aggregation` (YouTube.js `getPlaylists()`): HTTP 200 on TV,
  but only the special playlists for this account — Liked videos (`VLLL`),
  Watch later (`VLWL`), Saved Shorts. Page 2 repeats the same set.
- `browse VLWL` / `VLLL`: 15 tiles/page + continuation, same tile shape
  as history (parser reused).
- Data API v3 with the TV token: 403 — API not enabled in Google's TV
  project `861556708454`. Dead end.

Implemented:
- **Auto-sync on app start** (`LibreTubeApp`, throttled 15 min via
  `TvAuthStore.lastSync`, stamped on attempt so failures don't hammer):
  opening YTubeR now pulls subscriptions/history/playlists automatically;
  the manual Settings button remains and ignores the throttle.
- **Playlists pull**: aggregation summaries → items per `VL...` playlist →
  local playlists matched by exact name, missing videos appended in
  playlist order (`TvImportRepository.importPlaylists`).
- **Import survives leaving Settings**: pull runs in a standalone scope
  (found on device: fragment `lifecycleScope` cancelled the pull when
  navigating away), progress + last result shown in the Settings summary.
- **Library layout**: Playlists section moved above the
  History/Downloads buttons (`fragment_library.xml`).

On-device verification (signed release build, updated in place):
- In-app device-code connect works; code tap-to-copy verified
  (toast «Код скопійовано» on screenshot).
- Manual import populates History; re-import after force-stop+restart
  (refresh-token path) idempotent — summary `0/0/0`.
- Auto-sync on cold start created Liked videos (36), Watch later (49),
  Saved Shorts (2) in Library; pre-existing local playlist untouched.
- Release `Log.d` lines are stripped by R8 in this build; verification
  above is via UI state, not logs.

Library history block (user request): Playlists moved to the top of the
Library tab; directly under them a `Історія` section (header + 5 most
recent entries via the shared `WatchHistoryAdapter`, loaded on open /
pull-to-refresh / onResume; header tap opens the full history screen;
hidden when history is empty or the watch-history toggle is off).
Verified on device by screenshot.

Watch-page recommendations (user request): portrait used to be a
horizontal carousel fixed at the extractor's single related page
(StreamInfo exposes no related continuation). Now: vertical list
scrolling with the page + endless pagination via Innertube
`youtubei/v1/next` (`RelatedNextClient`, live-probed: lockupViewModel
items, continuation tokens len>1000 under secondaryResults /
appendContinuationItemsAction, pages disjoint). Deduped by video id,
capped at 120 items, reset per video. Also fixed
`related_rec_view` width `wrap_content` -> `match_parent` (vertical
cards collapsed otherwise). Verified on device: vertical cards render
full-width; deep-scroll items from paginated pages appear (no
channel/date line — next-parser signature).

Home feed fixes (user request):
- Pull-to-refresh now really refetches: the featured (subscriptions)
  shelf used the ViewModel cache forever (`FeedRefresh.Automatically`);
  forced refresh now uses `FeedRefresh.All`. Trending charts keep the
  seen-store rotation (verified changing on device).
- `MUSIC` category moved from the flaky `trending_music` kiosk to
  search-backed (`музика`/`music`, like Travel/Mixes/...), which
  paginates and refreshes by offset. Verified on device.
- Personalized home: with a connected account, category `ALL` now
  loads `FEwhat_to_watch` with the TV Bearer token (live probe:
  auth 18 videoIds + continuations vs unauth empty shell) via
  `TvInnertubeClient.fetchPersonalizedHome` +
  `MediaServiceRepository.getPersonalizedHomePage` (`tvhome:` tokens
  routed in `getTrendingNextPage`). Pull-to-refresh advances the
  continuation page. Verified on device (personalized items, refresh
  changes first item). Other categories unchanged.

Open: does the account have custom playlists beyond the three specials?
TV aggregation returned none of those; if they exist on the account, a
deeper probe (aggregation params/other browseIds) is needed.
