# Android TV-style authorisation for YTubeR: feasibility of pulling real YouTube watch history and subscriptions

**Date:** 2026-12-16 · **Scope:** YTubeR (`G:\YTubeR`, LibreTube fork, minSdk 26) · **Method:** primary sources only — Google official documentation, RFC 8628, and the actual source code of YouTube.js (`LuanRT/YouTube.js`) and yt-dlp (`yt-dlp/yt-dlp`). Every factual claim below carries a citation; recommendations are labelled as such. **No live OAuth device codes were requested for this memo** (the parent agent does live testing separately), so anything marked *unverified live* must be confirmed by that spike before product code is written.

## Verdict (summary)

**Conditional GO for an isolated, flag-gated spike. NO-GO for shipping as a default or public feature.**

- The device-code flow and the Innertube read endpoints (`FEhistory`, `FEchannels`, `account/accounts_list` under the `TVHTML5` client) are fully specified in maintained source code (§1–§2), so a pull-only import is *implementable*.
- However, Google deliberately broke non-TV OAuth Bearer use in Nov 2024 and yt-dlp removed OAuth entirely [R-11462][R-11558]; YouTube.js itself now says TV OAuth is "no longer recommended" [YJS-AUTH-README]; and unresolved Mar–Jun 2025 reports show even TV-client `getHistory` returning 400/404 [YJS-916]. Whether TVHTML5 browse+Bearer still works in Dec 2026 is **unverified without a live test**.
- The official YouTube Data API v3 route (§3) is rejected as the *sole* route because it provably cannot return watch history [G-PLITEMS]. It remains a clean fallback for subscriptions only.
- Top risks: (1) server-side TV-OAuth tightening / silent breakage, (2) undocumented-API ToS exposure plus a publicly-embedded Google TV `client_secret` that Google can rotate, (3) TV response-shape divergence from the WEB shapes YouTube.js mainline parses (the TV-endpoints PR has been open but unmerged since Jan 2025) [YJS-PR872].

---

## 1. Device-code (RFC 8628) flow used by YouTube TV clients

### 1.1 Two endpoint families — do not mix them

There are two wire variants, and maintained code uses both historically. They differ in grant_type value and in the device-code parameter name.

| | A. YouTube-proxied (current YouTube.js) | B. Standard Google (current Google docs; historic yt-dlp) |
|---|---|---|
| Device-code request | `POST https://www.youtube.com/o/oauth2/device/code` [YJS-OAUTH2:L49] | `POST https://oauth2.googleapis.com/device/code` [G-LIMITED, G-DISC] |
| Token / poll / refresh | `POST https://www.youtube.com/o/oauth2/token` [YJS-OAUTH2:L50] | `POST https://oauth2.googleapis.com/token` [G-LIMITED, G-DISC] |
| Revoke | `POST https://www.youtube.com/o/oauth2/revoke` [YJS-OAUTH2:L51] (see §1.6 caveat) | `POST https://oauth2.googleapis.com/revoke` [G-LIMITED] |
| Device poll grant_type | `http://oauth.net/grant_type/device/1.0`, device code sent as **`code`** [YJS-OAUTH2:L137-L142] | `urn:ietf:params:oauth:grant-type:device_code`, sent as **`device_code`** [G-LIMITED; YTDLP-HIST] |
| Body encoding in code | JSON (`Content-Type: application/json`) [YJS-OAUTH2:L145-L151] | Google docs show `application/x-www-form-urlencoded`; yt-dlp historic code sent JSON to the standard endpoints [G-LIMITED; YTDLP-HIST] |
| Verification URL returned | Server-chosen (type field `verification_url` [YJS-OAUTH2:L22-L27]); TV-app help points users to `yt.be/activate` [G-YTHElp-3015415] | `https://www.google.com/device` in Google's documented example response [G-LIMITED] |

Google's discovery document lists the standard endpoints as `device_authorization_endpoint: https://oauth2.googleapis.com/device/code` and `token_endpoint: https://oauth2.googleapis.com/token`, and lists `urn:ietf:params:oauth:grant-type:device_code` among `grant_types_supported` [G-DISC]. Historic yt-dlp code explicitly notes the official TV client "appears to use a proxied version of the oauth2 endpoints on youtube.com/o/oauth2, which applies some modifications to the response (such as returning errors as 200 OK)" and chose the standard endpoints instead [YTDLP-HIST patch header comment]. **Recommendation:** mirror variant A (proxied), because that is what current YouTube.js does with the TV client identity, and keep variant B parameters isolated in one provider class in case the spike shows A is required/rejected.

RFC 8628 background (for poll semantics): the device authorisation response contains `device_code`, `user_code`, `verification_uri`, `expires_in`, and optional `interval` (default 5s) [RFC8628 §3.2]; polling errors are `authorization_pending`, `slow_down` (interval **must** be increased by 5s), `access_denied`, `expired_token` [RFC8628 §3.5].

### 1.2 Exact proxied request sequence (YouTube.js, current `main`, accessed 2026-12-16)

1. **Obtain client identity** — `OAuth2.getClientID()` [YJS-OAUTH2:L268-L310] (see §1.3).
2. **Request codes** — `getDeviceAndUserCode()` POSTs JSON to the code URL [YJS-OAUTH2:L236-L265]:
   ```json
   {"client_id": "<scraped>", "scope": "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content",
    "device_id": "<uuid v4>", "device_model": "ytlr::"}
   ```
   (`scope`, `device_id`, `device_model` at [YJS-OAUTH2:L244-L246].)
3. **Show user** `verification_url` + `user_code` from the response (the `auth-pending` event; example logs `Go to ${data.verification_url} … enter code ${data.user_code}` in `examples/auth/yttv-oauth2.js`) [YJS-OAUTH2:L78-L82; YJS-AUTH-README].
4. **Poll** — `pollForAccessToken()` every `interval * 1000` ms POSTs JSON to the token URL [YJS-OAUTH2:L130-L182]:
   ```json
   {"client_id": "...", "client_secret": "...", "code": "<device_code>",
    "grant_type": "http://oauth.net/grant_type/device/1.0"}
   ```
   Success payload is passed to `setTokens()` (requires `access_token`, `refresh_token`, and expiry; `expires_in` is converted to an absolute `expiry_date`) [YJS-OAUTH2:L85-L98, L319-L321]. Errors `access_denied`/`expired_token` abort; `authorization_pending`/`slow_down` continue polling [YJS-OAUTH2:L155-L175]. *Deviation to fix in Kotlin:* YouTube.js does **not** increase the interval on `slow_down` [YJS-OAUTH2:L165-L168], whereas RFC 8628 §3.5 requires +5s; historic yt-dlp did implement `poll_interval += 5` [YTDLP-HIST].
5. **Refresh** — `refreshAccessToken()` POSTs `{"client_id","client_secret","refresh_token","grant_type":"refresh_token"}` to the same token URL and updates only `access_token` + `expiry_date`, keeping the existing refresh token [YJS-OAUTH2:L197-L233].

### 1.3 `client_id` / `client_secret`: scraped live vs publicly embedded

**This is the central fragility.** Two maintained strategies exist:

| Strategy | Evidence | Values |
|---|---|---|
| **YouTube.js (current): scrape at runtime, nothing hard-coded** | `getClientID()` fetches `https://www.youtube.com/tv` with a Cobalt UA, extracts the `base-js` script URL via `OAUTH.REGEX.TV_SCRIPT`, then extracts `clientId`/`client_secret` via `OAUTH.REGEX.CLIENT_IDENTITY` [YJS-OAUTH2:L48, L268-L308; YJS-CONST:L20-L23] | No literal values in source. (YouTube.js even logs both values at [YJS-OAUTH2:L302] — **do not copy that**.) |
| **yt-dlp (historic, Oct 2024): hard-coded TV credentials** | `_OAUTH_CLIENT_ID` / `_OAUTH_CLIENT_SECRET` / `_OAUTH_SCOPE` constants in `yt_dlp/extractor/youtube.py` at commit `b8635c1` (the 2024.10.22 OAuth commit) [YTDLP-HIST:L606-L608]; the same values were in the now-obsolete `coletdjnz/yt-dlp-youtube-oauth2` plugin, `yt_dlp_plugins/extractor/youtubeoauth.py` [PLUGIN] | client_id `861556708454-d6dlm3lh05idd8npek18k6be8ba3oc68.apps.googleusercontent.com`; client_secret `SboVh…` (redacted here; full value public in the cited yt-dlp history) [YTDLP-HIST:L606-L607; PLUGIN] |
| **yt-dlp (current): no OAuth code at all** | `_perform_login` raises `Login with OAuth is no longer supported` [YTDLP-BASE:L735-L738] (removed Nov 2024, §4) | — |

Consequences, stated plainly:

- Embedding Google's own TV `client_secret` in an APK makes it public by construction. Google's limited-input documentation assumes such apps "cannot keep secrets" [G-LIMITED], and RFC 8628 §5.6 says device clients should be treated as public clients susceptible to impersonation [RFC8628 §5.6]. This is acceptable for a *personal spike*; it is not a secret you ship to production users.
- The hard-coded pair is from Oct 2024 [YTDLP-HIST]. Whether Google has rotated/revoked it by Dec 2026 is **unverified** — the spike must test `invalid_client` handling and be ready to fall back to the scrape strategy.
- **Recommendation:** implement one `TvClientIdentityProvider` interface with (a) Kotlin port of the scrape (GET `/tv` → script URL → regex), cached in memory and re-fetched on `invalid_client`, and (b) the 2024 hard-coded pair as an explicit fallback constant behind a build flag. Never log the secret.

### 1.4 Scopes

Three different scope vocabularies must not be conflated:

| Scope set | Where used | Source |
|---|---|---|
| `http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content` | **TV proxied flow** with Google's TV client_id — YouTube.js current [YJS-OAUTH2:L244]; yt-dlp historic via standard endpoints [YTDLP-HIST:L608] | The obsolete plugin used a variant, `http://gdata.youtube.com https://googleapis.com/auth/youtube` [PLUGIN] — superseded; do not use. |
| `https://www.googleapis.com/auth/youtube`, `…/auth/youtube.readonly` (+ `openid`/`profile`/`email`, two Drive scopes) | **Your own** "TVs and Limited Input devices" OAuth client via Google's standard device flow. Google: "The OAuth 2.0 flow for devices is supported only for the following scopes", listing those two YouTube scopes [G-LIMITED allowed-scopes]. The YouTube Data API auth guide confirms the TV flow "doesn't support `youtube.force-ssl`" [G-YT-AUTH flows] | Official route (§3), *not* what the TV-identity scrape requests. |
| `youtube.readonly`, `youtube.force-ssl`, `youtube`, `youtubepartner`, `youtube.upload`, etc. | **YouTube Data API v3** scopes (§3) [G-YT-AUTH scopes table; G-SCOPES] | Not requested by either TV flow above. |

**Unverified:** no primary source in YouTube.js/yt-dlp validates a *self-registered* client_id requesting only `youtube.readonly` and then using that token against `youtubei/v1` TVHTML5 browse. Both maintained TV paths use Google's TV client identity + the `gdata`/`youtube-paid-content` scope pair [YJS-OAUTH2:L244; YTDLP-HIST:L608]. Plan on that pair.

### 1.5 Verification URL, expiry, interval

- **Do not hard-code the verification URL.** Google's docs warn both `user_code` and `verification_url` "are subject to change, and you shouldn't hardcode either value" [G-LIMITED step 3]. Display exactly what the server returns.
- For the **standard** endpoint Google's example response is `{"verification_url":"https://www.google.com/device","expires_in":1800,"interval":5, …}` [G-LIMITED step 2].
- For the **TV app** proxied flow, Google's YouTube Help instructs users to go to `yt.be/activate` and enter the code shown on screen [G-YTHElp-3015415]. The older `youtube.com/activate` name is the same TV sign-in step; the returned `verification_url` governs — the spike should record the literal returned value.
- Honour `expires_in` as a hard deadline and `interval` as the poll period [RFC8628 §3.2, §3.5; YJS-OAUTH2:L134, L182]. Handle `slow_down` by +5s (RFC) even though YouTube.js does not [RFC8628 §3.5; YJS-OAUTH2:L165-L168]. On `expired_token`, only restart on a fresh user tap — RFC 8628 says clients "SHOULD only commence a device authorization request when prompted by the user" [RFC8628 §3.1].

### 1.6 Refresh-token and revocation behaviour

- Device flow always returns a refresh token for limited-input devices: "refresh tokens are always returned for devices" [G-LIMITED step 6]. Installed/limited-input apps "receive refresh tokens automatically" without `access_type=offline` [G-YT-AUTH tokens].
- Refresh call: POST token endpoint with `client_id`, `client_secret`, `refresh_token`, `grant_type=refresh_token` [YJS-OAUTH2:L207-L214; G-LIMITED refreshing]. YouTube.js replaces only the access token/expiry and keeps the old refresh token [YJS-OAUTH2:L230-L233]; historic yt-dlp replaced the stored refresh token only if a new one was returned [YTDLP-HIST `_set_oauth_info`]. **Recommendation:** keep the stored refresh token unless the response issues a new one.
- Refresh-token death causes (Google, generic OAuth): user revokes app access; not used for six months; user changed password and token contains Gmail scopes; per-account token limits exceeded (100 refresh tokens per client/user — oldest invalidated when a new one is created); time-based access expiry; admin-restricted services [G-OAUTH2 expiration]. Testing-mode projects (external consent, "Testing" status) get refresh tokens expiring in **7 days** unless only `userinfo.email/profile/openid` scopes are requested [G-OAUTH2 expiration] — that rule is stated for *your* Cloud projects; whether it touches Google's own TV client project is unverified, but it is decisive for the §3 self-hosted route. **Implication:** never re-run the device flow gratuitously; reuse the saved refresh token, and single-flight refreshes (see §5).
- Revocation mismatch (open bug, Oct 2025): YouTube.js `revokeCredentials()` POSTs the **access** token as a `?token=` query param to `youtube.com/o/oauth2/revoke` [YJS-OAUTH2:L185-L194], but the reporter observes the real TV client POSTs the **refresh** token as JSON body `{"token":"REFRESH_TOKEN"}` to the same path, and argues the refresh token must be invalidated to prevent reuse [YJS-1051]. Google's documented standard revocation is `POST https://oauth2.googleapis.com/revoke?token={token}` where the token may be access or refresh, and revoking an access token that has a corresponding refresh token also revokes it [G-LIMITED revocation]. **Recommendation:** on disconnect, best-effort call the standard Google revoke with the refresh token, fall back to the TV-style JSON body, then wipe local key material regardless of response (see §5).

---

## 2. Using the access token with Innertube (`youtubei/v1`)

### 2.1 Request anatomy (from YouTube.js `HTTPClient`)

- **Base URL:** `https://www.youtube.com/youtubei/` + API version (`v1` for WEB/TV configs), with `prettyPrint=false&alt=json` forced on every Innertube request [YJS-CONST:L9, L38; YJS-HTTP:L46-L64]. YTubeR's existing `ReelShortsFetcher` already uses the `?key=…&prettyPrint=false` form for unauthenticated WEB calls (`G:\YTubeR\app\src\main\java\io\github\theioihub\ytuber\api\ReelShortsFetcher.kt:226`) — keep that call unauthenticated and untouched; the TV-Bearer client is a separate path (see §5).
- **Context client (the part that must say TV):** `#adjustContext` case `'TV'` sets `clientName=TVHTML5`, `clientVersion=<Constants.CLIENTS.TV.VERSION>`, `userAgent=Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version` [YJS-HTTP:L295-L299; YJS-CONST:L86-L90]. As fetched 2026-12-16 the version constant is `7.20260311.12.00` [YJS-CONST:L88]; yt-dlp master instead carries `7.20260707.07.00` for its `tv` client [YTDLP-BASE:L361-L370]. **Treat the version as a bumpable constant** (YTubeR already documents this maintenance pattern at `ReelShortsFetcher.kt:107-110`).
- **Headers:** `X-Youtube-Client-Version: <clientVersion>` and `X-Youtube-Client-Name: <numeric id>` are set from the adjusted context [YJS-HTTP:L90-L93, L189-L197]. For TVHTML5 the numeric id is **`7`** (`CLIENT_NAME_IDS.TVHTML5 = '7'`) [YJS-CONST:L117-L128]. (`TVHTML5_SIMPLY` is `'74'` in YouTube.js [YJS-CONST:L129] but `75` in yt-dlp [YTDLP-BASE:L428] — an existing cross-codebase discrepancy; another reason not to build on SIMPLY.)
- **Auth header:** when logged in, after refreshing if expired, `Authorization: Bearer <access_token>` [YJS-HTTP:L115-L124]. If a SAPISID cookie were also present it would overwrite `Authorization` [YJS-HTTP:L127-L138] — YTubeR must send **Bearer only, no cookies**, on these calls.
- **`ANDROID_TV`:** neither maintained codebase supports it — YouTube.js `SUPPORTED_CLIENTS` lists `TV` (=TVHTML5) but no `ANDROID_TV` [YJS-CONST:L146], and yt-dlp's `INNERTUBE_CLIENTS` TV entries are all `clientName: TVHTML5` / `TVHTML5_SIMPLY` [YTDLP-BASE:L361-L430]. Do not design around `ANDROID_TV`; the TV client that carries OAuth is **TVHTML5 (id 7)**.
- **PO tokens:** yt-dlp's current policy table gives the `tv` (TVHTML5), `tv_downgraded`, and `tv_samsung` clients **no** GVS/PLAYER PO-token policy entries, so the defaults (`required=False`) apply via `build_innertube_clients` [YTDLP-BASE:L361-L406, L464-L467]; by contrast `tv_simply` requires PO tokens for HTTPS/DASH stream URLs [YTDLP-BASE:L414-L426], and WEB requires them for HTTPS/DASH GVS (`not_required_for_premium=True`) [YTDLP-BASE:L72-L85]. PO-token policy in yt-dlp gates **playback/stream URLs (`/player`, GVS)**, not `/browse`. **Recommendation:** v1 sends no PO token anywhere and never sends the Bearer token to `/player` at all (read-only import only); a bot/attestation challenge surfacing on `/browse` is a NO-GO trigger (§5), not a cue to add PO plumbing.

Canonical TV request shape for the spike (recommendation, assembled from the citations above):

```
POST https://www.youtube.com/youtubei/v1/browse?prettyPrint=false&alt=json
Authorization: Bearer <access_token>
Content-Type: application/json
X-YouTube-Client-Name: 7
X-YouTube-Client-Version: 7.20260311.12.00        (bump from YouTube.js/yt-dlp at build time)
User-Agent: Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version

{"context":{"client":{"clientName":"TVHTML5","clientVersion":"7.20260311.12.00","hl":"en","gl":"US","userAgent":"Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"}},"browseId":"FEhistory"}
```

### 2.2 Read-only endpoints

YouTube.js `Actions.#needsLogin` explicitly gates `FEhistory`, `FEsubscriptions`, `FEchannels` (among others) behind sign-in [YJS-ACTIONS:L193-L198], confirming these are authenticated browse surfaces.

**(a) Watch history — `browse` with `browseId=FEhistory`**
`Innertube.getHistory()` builds `browseEndpoint{browseId:'FEhistory'}`, calls it, and wraps the result in `new History(...)` [YJS-INNER:L361-L366]. `History extends Feed` and exposes `sections: ItemSection[]` from the response memo, plus `is_watch_history_paused` derived from feedback endpoints [YJS-HISTORY:L23-L36]. Videos are harvested via `Feed.getVideosFromMemo` (`Video`, `GridVideo`, `ReelItem`, `ShortsLockupView`, `CompactVideo`, `LockupView`, …) [YJS-FEED:L82-L93]; the WEB `Video` node carries `videoId`, `author`, `publishedTimeText`, `viewCountText` [YJS-VIDEO:L14-L46, L77-L84]. Pagination: `Feed.has_continuation` / `getContinuationData()` follow continuation items to the `browse` endpoint (`BrowseEndpoint.API_PATH='browse'`) [YJS-FEED:L198-L236; YJS-BROWSEEP:L4-L16]. `History` also implements pause/resume/clear/remove write actions [YJS-HISTORY:L38-L130] — **explicitly out of scope** for this feature.

**(b) Subscriptions — two different browseIds; picking the right one matters**

- `FEsubscriptions` is the **subscriptions feed** (videos from your channels), *not* the channel list: `getSubscriptionsFeed()` → `browseId:'FEsubscriptions'` returning `Feed<IBrowseResponse>` [YJS-INNER:L373-L377]. `BrowseEndpoint.buildRequest()` special-cases it by adding `subscriptionSettingsState: 'MY_SUBS_SETTINGS_STATE_LAYOUT_FORMAT_LIST'` [YJS-BROWSEEP:L31-L32].
- `FEchannels` is the **all-subscriptions channel list**: `getChannelsFeed()` → `browseId:'FEchannels'` [YJS-INNER:L379-L383]. `Feed.channels` collects `Channel`/`GridChannel` nodes from the memo [YJS-FEED:L131]; the `Channel` parser maps `channelId`, title/author (with thumbnail), `subscriberCountText`, `videoCountText` [YJS-CHANNEL]. Pagination is the same `Feed` continuation mechanism [YJS-FEED:L198-L236].
- Cross-check/fallback: `getGuide()` POSTs `/guide` [YJS-INNER:L350-L353]; `Guide` parses `GuideSection | GuideSubscriptionsSection` items [YJS-GUIDE], where `GuideSubscriptionsSection` adds no fields beyond `GuideSection{title, items}` [YJS-GUIDESEC]. Use only as a sanity cross-check, not as the primary source.

**For YTubeR:** import subscriptions from `FEchannels` (continuation until exhaustion), never from `FEsubscriptions`, and treat `guide` as a fallback signal only.

**(c) Account identity validation — `account/accounts_list` with the TV client (not `account_menu`)**
`AccountManager.getInfo()` (single-account form) calls `GetAccountsListInnertubeEndpoint{}` **with `{client:'TV'}`** and parses `AccountInfo` [YJS-ACCTMGR:L25-L45]. The endpoint's API path is `account/accounts_list` [YJS-GAL:L4-L17]. `AccountInfo` reads `contents → AccountSectionList → contents[0]` (`AccountItemSection`) [YJS-ACCTINFO:L20-L27]. The code comments are explicit: the all-accounts form (`client:'WEB'`, channel-switcher request type) is for cookie sign-in, and "If signed in through OAuth, you will get the active channel only" [YJS-ACCTMGR:L18-L43]. **Recommendation:** make this TV `accounts_list` call the *first* authenticated call after token acquisition; abort the import if it yields no stable active channel id. `account/account_menu` is not used anywhere in YouTube.js's OAuth identity path — treat it as a WEB/cookie surface and do not depend on it for a TV Bearer token without live proof.

### 2.3 Parser pointers for Kotlin (raw JSON expectations)

- History page: walk `contents`/`sectionListRenderer` → sections (`ItemSection`) → items; each item is a video-family renderer (`videoRenderer`, `gridVideoRenderer`, `lockupViewModel`, `reelItemRenderer`, … per `Feed.getVideosFromMemo` node list [YJS-FEED:L82-L93]). Extract `videoId`, title runs, author/channelId, thumbnail, length; `publishedTimeText` in this payload is the video's *upload* time text, not watch time [YJS-VIDEO:L77-L84] — see the ordering caveat in §5.
- Channels page (`FEchannels`): `channelRenderer`/`gridChannelRenderer` nodes → `channelId`, title, thumbnail [YJS-CHANNEL; YJS-FEED:L131].
- Continuations: look for continuation items in the parsed page and re-POST `{"context":…,"continuation":"<token>"}` to `/browse` until none remain [YJS-FEED:L205-L236]. **Caveat (unverified live):** TV responses may use `HorizontalList`-style continuations that mainline YouTube.js does not yet parse — that is precisely what the still-open PR #872 adds [YJS-PR872]. The spike must capture a raw TV `FEhistory`/`FEchannels` response and confirm continuation shape before the Kotlin parser is frozen.

---

## 3. Alternative: official YouTube Data API v3 with your own Google Cloud client

**Verdict: rejected as the sole route; viable as a subscriptions-only fallback.**

- **Subscriptions work officially.** `subscriptions.list` with `mine=true` requires OAuth and accepts scopes `youtube`, `youtubepartner`, `youtube.readonly`, or `youtube.force-ssl` [G-SUBS]. Pagination is `maxResults` (≤50) + `pageToken` [G-SUBS].
- **Watch history does not exist in Data API v3.** `playlistItems.list` documents: "Unsupported playlist types (such as watch history or watch later) return an empty list" for the `playlistId` parameter [G-PLITEMS]. The current channel resource exposes only `likes`/`uploads` (and deprecated `favorites`) under `contentDetails.relatedPlaylists` — no watch-history playlist id [G-CHANNEL]. Older sample-request docs still show a `watchHistory` field, but the live reference and `playlistItems.list` contract are authoritative for current behaviour [G-PLITEMS; G-CHANNEL]. This alone disqualifies Data API v3 for the history half of the feature.
- **Own-client setup is real work.** You must create a Cloud project, enable YouTube Data API v3, and create an OAuth client of the correct type ("TVs and Limited Input devices" for the device flow; Android/desktop types for auth-code flows) [G-YT-AUTH setup; G-LIMITED prerequisites]. For the device flow with your own client only `youtube`/`youtube.readonly` (+ OIDC/Drive scopes) are allowed [G-LIMITED allowed-scopes].
- **Verification burden.** Google's sensitive-scope verification requires, before public release/verification: brand verification (public homepage, privacy policy on the same domain, Search Console domain ownership), per-scope justification of least privilege, and an unlisted demo video showing the grant and each scope's use; the process "can take up to 10 days" [G-SENSITIVE]. Apps using sensitive/restricted scopes without completing verification show an "unverified app" screen and are capped at **100 new users** [G-UNVERIFIED]. Two honest caveats from primary text: (i) Google's public restricted-scope list does **not** include any `youtube.*` Data API scope (it lists Gmail, Drive, Fit, Chat, Data Portability, Photos Ambient, Health) [G-RESTRICTED], so no annual security assessment is triggered by `youtube.readonly`; (ii) the sensitive/non-sensitive flag itself is shown in the Cloud Console Data Access page rather than in a public table — the scopes document says sensitive scopes "have a *sensitive* indicator on the Google Cloud Console's OAuth consent screen configuration page" [G-SCOPES], and the verification guide says scopes you add "are classified as non-sensitive, sensitive, or restricted" there [G-SENSITIVE]. **Action for the project owner:** assume `youtube.readonly` must be verified until the Console grouping proves otherwise; do not ship the official route to real users before that check.
- **Testing-mode trap:** an unverified/external project in "Testing" status gets 7-day refresh tokens [G-OAUTH2 expiration], and Google also notes personal-use/testing exceptions exist but with user caps and warning screens [G-SENSITIVE exceptions]. Fine for a personal spike; hostile to a shipped feature.
- **Quota/audit:** default quota is 10,000 units/day for non-search endpoints; requesting more requires a YouTube API compliance audit [G-QUOTA]. Even at 1 unit per `subscriptions.list`-style call the default suffices for manual pulls, but the audit point stands for scale.

**Hybrid option (recommendation):** if the live Innertube spike fails, fall back to Data API v3 `subscriptions.list?mine=true` (own verified client) for subscriptions and drop history import entirely — rather than escalating to cookie scraping.

---

## 4. Risks and breakage evidence, 2024–2026 (verified facts vs speculation)

### Verified (dated, primary-source-backed)

| Date | Fact | Source |
|---|---|---|
| 2024-10-22 | yt-dlp shipped OAuth login using Google's TV client identity against the **standard** Google endpoints, noting the official client uses the youtube.com/o proxy variant | [YTDLP-HIST] |
| 2024-11-05→12 | Users report HTTP 400 (`Request contains an invalid argument`) with OAuth on `/next`, `/browse` etc. while cookies work; maintainers identify a rollout restricting OAuth Bearer to TV clients, breaking WEB/MWEB/iOS contexts | [R-11462] |
| 2024-11-12 | Maintainer summary: OAuth "was only ever intended by YT to work with TV clients … It was a happy accident that OAuth even worked at all with other clients"; even the TV player-client path did not work for yt-dlp at that time; cookies are "the only real solution" *for yt-dlp's player use-case* | [R-11462-C2471703090] |
| 2024-11-14 | yt-dlp maintainer warns OAuth-over-YouTube "carries all the same risk that using cookies does" regarding account block/ban risk | [R-11462-C2476752924] |
| 2024-11-15/16 | PR merged removing yt-dlp OAuth support; release 2024.11.18 announces "Login with OAuth is no longer supported for YouTube" | [R-11558; R-11462-REL] |
| 2025-01-15 → 2026-12-06 | YouTube.js PR #872 (TV-specific endpoints/nodes for default OAuth2 login) created "as reaction to the block of the classic TV OAuth authentication on non TV endpoints"; still **open/unmerged** (updated 2026-12-06) at research time | [YJS-PR872] |
| 2025-03-08→06-27 | YouTube.js issue #916: `getHistory`/most `getX` calls return 400; reporter tests all client types — TVHTML5 yields 404 for the generic `getHistory`; owner: "YouTube might have removed the ability to use OAuth with the WEB client altogether … use cookies or wait for #872"; thread still unresolved 2025-06-27 ("hitting dead ends with the TV client as well") | [YJS-916] |
| Undated (in repo, fetched 2026-12-16) | YouTube.js auth docs: "Due to recent changes by Google, OAuth2 sign-in only works when using the TV client. This method is no longer recommended - please use cookies instead." | [YJS-AUTH-README] |
| 2025-10-04 (open) | YouTube.js `revokeCredentials` mismatch: TV client revokes by POSTing refresh token as JSON body; YouTube.js POSTs access token as query param | [YJS-1051] |
| 2026-11-06 (page updated) | YouTube API Services Developer Policies: "You must not use undocumented APIs without express permission"; scraping YouTube Applications is prohibited; violations can reduce quota or terminate API access/the associated Google account | [G-DEVPOL] |

### Careful reading of the Nov 2024 breakage

The 2024 yt-dlp breakage killed OAuth for **player/next** use-cases (video extraction), and at removal time even the TV player-client path failed *for yt-dlp* [R-11462-C2471703090]. That does **not** by itself prove Dec 2026 TVHTML5 `/browse` (history/subscriptions) with Bearer fails — `/browse` is a different surface, and YouTube.js mainline still ships the TV OAuth flow with the guidance above [YJS-AUTH-README; YJS-OAUTH2]. Conversely, #916 (2025) is direct evidence that generic-client `FEhistory` with OAuth was failing across client types including TVHTML5 at that time [YJS-916]. **Both directions are unproven for Dec 2026 until the parent's live spike runs.** Any design must therefore treat "TV browse+Bearer works" as a hypothesis with a kill-switch, not a premise.

### Speculation / unverified (do not rely on these)

- *Account security flags specific to TV-OAuth imports* (e.g. "confirm you're not a bot" challenges triggered by Bearer browse calls): no primary Google source found for this specific flow; only the general maintainer warning that account risk exists [R-11462-C2476752924]. **Unverified.**
- *Rotation/revocation of the 2024 hard-coded TV secret:* plausible given the scrape strategy exists, but no primary source states a rotation event. **Unverified — test `invalid_client` in the spike.**
- *TV `FEhistory` response shapes* (HorizontalList continuations, LockupView-only items): implied by PR #872's scope [YJS-PR872] but the PR is unmerged work-in-progress; exact Dec 2026 shapes **unverified live**.
- *PO-token requirements for TV browse:* yt-dlp's tables say TVHTML5 browse/player defaults require no PO token [YTDLP-BASE:L361-L406], but Google's enforcement posture tightened through 2026 for other clients (yt-dlp comments in `_base.py` note 2026.07/2026.08 enforcement changes for `android_vr`, among others [YTDLP-BASE:L308-L330]). Whether that reaches TV browse is **unverified**.

---

## 5. Recommended minimal read-only design (if the spike passes)

All items in this section are **recommendations**, grounded in the cited code/docs and in YTubeR's existing local Room entities (`LocalSubscription` PK `channelId` [LOCALSUB]; `WatchHistoryItem` PK `videoId`, with no watched-at column — see the TODO at [LOCALHIST:L24]).

### 5.1 Guardrails

- **Opt-in only, default off.** A settings screen explains: unofficial/undocumented API, read-only intent, account risk, and that disconnecting revokes the token. No remote feature flag; a local user toggle gates *all* auth code paths.
- **Bearer allowlist.** A dedicated OkHttp client (no shared interceptor with the existing WEB `ReelShortsFetcher` path) attaches `Authorization: Bearer` only to `POST /youtubei/v1/browse` and `POST /youtubei/v1/account/accounts_list` (plus `/guide` fallback). Never attach it to `/player`, `/reel/*`, search, or any write endpoint. Never compute/send SAPISIDHASH cookies in this path (cf. the overwrite behaviour at [YJS-HTTP:L127-L138]).
- **No writes.** Do not implement `History` pause/clear/remove feedback actions [YJS-HISTORY:L38-L130] or subscribe/unsubscribe. Pull-only.

### 5.2 Token lifecycle on Android (minSdk 26)

- **Store only the refresh token long-term** (Google: save refresh tokens in secure long-term storage and reuse them [G-LIMITED]; YouTube.js keeps access token + expiry in the same credentials blob [YJS-OAUTH2:L197-L233] — do better on device). Access token lives in memory with its epoch expiry; refresh single-flighted behind a `Mutex`, refreshing when `now > expiry - 60s` (cf. `shouldRefreshToken()` [YJS-OAUTH2:L313-L317]).
- **Encryption:** wrap the refresh token with an AndroidKeyStore AES/GCM key (`KeyGenerator` with `"AndroidKeyStore"`, `KeyGenParameterSpec` encrypt/decrypt, GCM, no user-presence requirement) and store ciphertext+IV in DataStore/SharedPreferences. **Do not add `androidx.security:security-crypto`** — its `EncryptedSharedPreferences`/`MasterKey` APIs were deprecated in 1.1.0-beta01 (Jun 2025) in favour of direct AndroidKeyStore use [A-SECDEP]. YTubeR currently has no encrypted-prefs/Keystore code (repo grep, 2026-12-16), so this is new surface — keep it in one small class. Exclude the token file from Auto Backup (backup/data-extraction rules), since a restored ciphertext without its Keystore key is useless and a backed-up plaintext-equivalent would be a leak.
- **Client identity:** `TvClientIdentityProvider` per §1.3 (scrape-primary, hard-coded fallback). Cache the scraped pair in memory only; on `invalid_client` from either endpoint, clear cache and re-scrape once before surfacing failure.
- **Refresh failure semantics:** `invalid_grant` on refresh ⇒ wipe wrapped token + Keystore entry, mark disconnected, prompt "Reconnect YouTube account" (fresh device flow on user tap only, per RFC 8628 §3.1 [RFC8628]). Never auto-restart the device flow in a loop (also protects the 100-token limit [G-OAUTH2 expiration]).
- **Disconnect/revoke:** best-effort `POST https://oauth2.googleapis.com/revoke` with the refresh token [G-LIMITED revocation]; if that fails, TV-style `POST https://www.youtube.com/o/oauth2/revoke` JSON `{"token":"<refresh>"}` [YJS-1051]; then delete wrapped token and Keystore key locally regardless of outcome. Offer "also delete imported YouTube data" as an explicit checkbox (default: keep local rows — they are the user's local DB [LOCALSUB; LOCALHIST]).

### 5.3 Import merge semantics (pull-only, additive-first)

1. **Validate identity first:** TV `account/accounts_list` [YJS-ACCTMGR:L42-L45] → store active `channelId` + display name as the import owner. Abort if missing/unstable between calls.
2. **Subscriptions (`FEchannels`):** paginate to exhaustion (hard cap ~25 pages as a runaway guard; clean finish = no continuation per [YJS-FEED:L198-L236]). Merge into `localSubscription` [LOCALSUB] by PK `channelId`: insert new; update `name`/`avatar`/`verified` only when the new value is non-null and differs. **Never delete** local rows on a pull (completeness of TV pagination is unproven, §2.3); a future explicit "remove unsubscribed channels" toggle requires a proven-complete enumeration plus a confirmation dialog. Do not touch `SubscriptionGroup` memberships.
3. **History (`FEhistory`):** paginate with a v1 cap (recommend first 5 pages) [YJS-INNER:L361-L366; YJS-FEED:L205-L236]. Merge into `watchHistoryItem` [LOCALHIST] by PK `videoId` with insert-or-ignore; fill `title`/`uploader`/`uploaderUrl`/`uploaderAvatar`/`thumbnailUrl`/`duration` from the video node [YJS-VIDEO]. **Ordering caveat:** the API payload carries upload-time text, not watch time [YJS-VIDEO:L77-L84], and the local entity has no watched-at column [LOCALHIST:L24-L25] — recommend a Room migration adding nullable `watchedAtEpochMillis` + `importedSectionTitle` (raw section heading text) so imported rows have *some* chronology; without it, imported history is an unordered append. `isShort` should be set only when the node type is unambiguously a Shorts/Reel node [YJS-FEED:L82-L93], else `false`.
4. **Manual trigger only for v1.** No WorkManager periodic sync: refresh-token fragility (§1.6), undocumented-API etiquette, and battery all argue for an explicit "Import from your YouTube account" button. Re-import is idempotent via the PK merges above.
5. **Error surfacing:** 400 `INVALID_ARGUMENT` on TV browse ⇒ "YouTube rejected the signed-in request (likely a client restriction)" + keep local data + suggest disconnect (this is the §4 failure mode [R-11462; YJS-916]). `access_denied`/`expired_token` device-flow errors ⇒ show the RFC error verbatim to the user [RFC8628 §3.5].

### 5.4 Explicit NO-GO criteria (any one kills the feature beyond spike)

1. Device flow fails with `invalid_client` for both scrape and hard-coded identities, or the `/tv` scrape stops yielding a `clientId/client_secret` pair [YJS-OAUTH2:L268-L308].
2. TVHTML5 `FEhistory` or `FEchannels` with Bearer returns 400/404/empty on two distinct accounts (the #916 pattern [YJS-916]), or only works when the context is switched to WEB (contradicting the Nov 2024 restriction [R-11462-C2471703090]).
3. `account/accounts_list` (TV) does not return a stable active channel id — wrong-account merge risk [YJS-ACCTMGR:L42-L45].
4. Refresh returns `invalid_grant` within 24h without user revocation/password change (§1.6 causes [G-OAUTH2 expiration]).
5. `/browse` starts requiring PO/attestation/bot challenges for this client (see §2.1 PO analysis [YTDLP-BASE]) — do not escalate into cookie/PO workarounds inside this feature.
6. `FEchannels` pagination cannot be shown to terminate cleanly — ship remains additive-only; any delete-sync is NO-GO (§5.3).
7. Distribution gate: shipping Google's embedded TV `client_secret` to the public (Play Store release) without a legal/ToS review — Developer Policies bar undocumented-API use without express permission [G-DEVPOL]. Spike/sideload/personal builds only until this is cleared.

### 5.5 Spike checklist for the parent agent (live, since this memo requested no device codes)

Record, per account tried: literal `verification_url` returned by `/o/oauth2/device/code`; `expires_in`/`interval` values; which identity strategy succeeded (scrape vs hard-coded `861556…`/`SboVh…`); raw TV `accounts_list`, `FEhistory` page-1 (node types + continuation shape), `FEchannels` page-1 + whether continuation terminates; refresh success at +1h; revoke behaviour for both revoke forms (§1.6). Feed results into the NO-GO gates (§5.4) before any Kotlin feature code beyond the spike harness.

---

## Appendix A — Sources

Access dates: 2026-12-16 unless a document's own update date is noted. Code line numbers refer to the fetched `main`/commit snapshots cited.

**Official Google / IETF**
- [RFC8628] OAuth 2.0 Device Authorization Grant — https://www.rfc-editor.org/rfc/rfc8628.txt (§3.1–3.5, §5.6 cited)
- [G-DISC] Google OpenID discovery document (`device_authorization_endpoint`, `token_endpoint`, grant types) — https://accounts.google.com/.well-known/openid-configuration
- [G-LIMITED] OAuth 2.0 for TV and Limited-Input Device Applications (endpoints, polling, refresh, revocation, allowed scopes, "cannot keep secrets") — https://developers.google.com/identity/protocols/oauth2/limited-input-device
- [G-YT-AUTH] YouTube Data API authentication guide (scopes table; TV-flow scope limits; token lifetimes) — https://developers.google.com/youtube/data/guides/authentication
- [G-OAUTH2] Using OAuth 2.0 to Access Google APIs (refresh-token expiration list; 7-day testing rule; 100-token limit) — https://developers.google.com/identity/protocols/oauth2
- [G-SCOPES] OAuth 2.0 Scopes for Google APIs (sensitive indicator shown in Console) — https://developers.google.com/identity/protocols/oauth2/scopes
- [G-SENSITIVE] Sensitive scope verification (+ exceptions: personal use, testing tier) — https://developers.google.com/identity/protocols/oauth2/production-readiness/sensitive-scope-verification
- [G-UNVERIFIED] Unverified apps (warning screen; 100-new-user cap table) — https://support.google.com/cloud/answer/7454865
- [G-RESTRICTED] Restricted Scopes list (no `youtube.*` Data API scopes listed) — https://support.google.com/cloud/answer/13464325
- [G-QUOTA] Quota and Compliance Audits (default 10,000 units/day; audit for more) — https://developers.google.com/youtube/v3/guides/quota_and_compliance_audits
- [G-SUBS] `subscriptions.list` (OAuth required for `mine=true`; accepted scopes; pagination) — https://developers.google.com/youtube/v3/docs/subscriptions/list
- [G-PLITEMS] `playlistItems.list` ("Unsupported playlist types (such as watch history…) return an empty list") — https://developers.google.com/youtube/v3/docs/playlistItems/list
- [G-CHANNEL] Channel resource (`contentDetails.relatedPlaylists` = likes/uploads/favorites only) — https://developers.google.com/youtube/v3/docs/channels
- [G-YTHElp-3015415] Sign in to the YouTube app on your smart TV (`yt.be/activate`) — https://support.google.com/youtube/answer/3015415
- [G-DEVPOL] YouTube API Services Developer Policies (updated 2026-11-06 per page: undocumented APIs, scraping) — https://developers.google.com/youtube/terms/developer-policies
- [A-SECDEP] AndroidX Security release notes: `security-crypto` deprecated (2025-06-04, 1.1.0-beta01) — https://developer.android.com/jetpack/androidx/releases/security

**YouTube.js (`LuanRT/YouTube.js`, `main` via raw.githubusercontent.com)**
- [YJS-OAUTH2] `src/core/OAuth2.ts` — endpoints L48-L51; poll L130-L182; revoke L185-L194; refresh L197-L233; device code L236-L265; identity scrape L268-L310; token validation L313-L321
- [YJS-CONST] `src/utils/Constants.ts` — URLs L3-L9; OAuth regexes L20-L23; WEB key L34-L40; TV client L86-L90; `CLIENT_NAME_IDS` L117-L133; `SUPPORTED_CLIENTS` L146
- [YJS-HTTP] `src/utils/HTTPClient.ts` — base URL/prettyPrint L46-L64; client headers L90-L93, L189-L197; Bearer auth L115-L124; cookie overwrite L127-L138; TV context L295-L299
- [YJS-INNER] `src/Innertube.ts` — `getGuide` L350-L353; `getHistory` (FEhistory) L361-L366; `getSubscriptionsFeed` (FEsubscriptions) L373-L377; `getChannelsFeed` (FEchannels) L379-L383
- [YJS-ACTIONS] `src/core/Actions.ts` — `#needsLogin` list L193-L203
- [YJS-ACCTMGR] `src/core/managers/AccountManager.ts` — `getInfo()` TV/OAuth behaviour L18-L45
- [YJS-GAL] `src/parser/classes/endpoints/GetAccountsListInnertubeEndpoint.ts` — API path `account/accounts_list` L4-L17
- [YJS-BROWSEEP] `src/parser/classes/endpoints/BrowseEndpoint.ts` — API path `browse` L4-L16; FEsubscriptions `subscriptionSettingsState` L31-L32
- [YJS-HISTORY] `src/parser/youtube/History.ts` — `History` class/sections L23-L36; write actions (out of scope) L38-L130
- [YJS-FEED] `src/core/mixins/Feed.ts` — video node types L82-L93; `channels` L131; continuation L198-L236
- [YJS-VIDEO] `src/parser/classes/Video.ts` — `videoId`/author/upload/view fields L14-L46, L77-L84
- [YJS-CHANNEL] `src/parser/classes/Channel.ts` — `channelId`/author/subscriber/video-count mapping
- [YJS-GUIDE] `src/parser/youtube/Guide.ts`; [YJS-GUIDESEC] `src/parser/classes/GuideSection.ts`
- [YJS-ACCTINFO] `src/parser/youtube/AccountInfo.ts` — `AccountSectionList` traversal L20-L27
- [YJS-AUTH-README] `examples/auth/README.md` — "OAuth2 sign-in only works when using the TV client… no longer recommended"
- [YJS-916] Issue #916 (2025-03→06): getHistory/OAuth 400s across clients — https://github.com/LuanRT/YouTube.js/issues/916
- [YJS-1051] Issue #1051 (2025-10-04, open): `revokeCredentials` mismatch vs TV client — https://github.com/LuanRT/YouTube.js/issues/1051
- [YJS-PR872] PR #872 (open; created 2025-01-15, updated 2026-12-06): TV endpoints/nodes for default OAuth2 login — https://github.com/LuanRT/YouTube.js/pull/872

**yt-dlp (`yt-dlp/yt-dlp`)**
- [YTDLP-HIST] Commit `b8635c1d4779da195e71aa281f73aaad702c935e` (2024.10.22 OAuth support), `yt_dlp/extractor/youtube.py` — TV client id/secret/scope L606-L608; standard endpoints L613-L614; device grant `urn:ietf:…device_code` L725-L733; proxied-endpoint comment in patch header — https://github.com/yt-dlp/yt-dlp/commit/b8635c1d4779da195e71aa281f73aaad702c935e.patch and raw file at that commit
- [YTDLP-BASE] `master`, `yt_dlp/extractor/youtube/_base.py` — WEB PO policies L72-L85; `tv` TVHTML5 7.20260707.07.00 / id 7 L361-L373; `tv_downgraded` L375-L388; `tv_samsung` L390-L405; `tv_simply` PO-required L407-L430; policy defaults L464-L467; OAuth removed L735-L738
- [PLUGIN] Obsolete plugin (same author) `coletdjnz/yt-dlp-youtube-oauth2`, `yt_dlp_plugins/extractor/youtubeoauth.py` — hard-coded TV pair + `https://googleapis.com/auth/youtube` scope variant — https://github.com/coletdjnz/yt-dlp-youtube-oauth2/blob/master/yt_dlp_plugins/extractor/youtubeoauth.py
- [R-11462] Issue #11462 (2024-11): OAuth 400 rollout — https://github.com/yt-dlp/yt-dlp/issues/11462
- [R-11462-C2471703090] Maintainer comment 2024-11-12 (TV-only intent; happy accident; cookies) — https://github.com/yt-dlp/yt-dlp/issues/11462#issuecomment-2471703090
- [R-11462-C2476752924] Maintainer comment 2024-11-14 (same block/ban risk as cookies) — https://github.com/yt-dlp/yt-dlp/issues/11462#issuecomment-2476752924
- [R-11558] PR #11558 (merged 2024-11-16): remove broken OAuth — https://github.com/yt-dlp/yt-dlp/pull/11558
- [R-11462-REL] Release 2024.11.18 notes ("Login with OAuth is no longer supported") — https://github.com/yt-dlp/yt-dlp/releases/tag/2024.11.18

**YTubeR local code (for §5 grounding only)**
- [LOCALSUB] `app/src/main/java/io/github/theioihub/ytuber/db/obj/LocalSubscription.kt` (PK `channelId`)
- [LOCALHIST] `app/src/main/java/io/github/theioihub/ytuber/db/obj/WatchHistoryItem.kt` (PK `videoId`; no watched-at field, TODO L24)
- `ReelShortsFetcher.kt` L105-L110, L226-L229 (existing unauthenticated WEB Innertube call + version-bump maintenance pattern)

## Appendix B — What this research did *not* establish

1. That Dec 2026 TVHTML5 `FEhistory`/`FEchannels` + Bearer succeeds for any real account (live spike required; §4, §5.5).
2. Whether the Oct 2024 hard-coded TV secret (`SboVh…`) is still accepted, or what literal `verification_url` the proxied endpoint returns today.
3. Whether a self-registered `youtube.readonly`-only TV client token is accepted by `youtubei/v1` (§1.4) — no primary evidence either way in the maintained codebases checked.
4. Exact TV response renderer/continuation shapes for history/channels (§2.3) — PR #872 is unmerged [YJS-PR872].
5. `youtube.readonly`'s Console sensitive/non-sensitive grouping for a new project — checkable only in the owner's Cloud Console [G-SCOPES; G-SENSITIVE].
