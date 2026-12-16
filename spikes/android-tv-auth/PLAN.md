# Android TV-style authorisation (read-only pull) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Opt-in, default-off “Connect your YouTube account” in Settings that runs the TV device-code flow and pulls real subscriptions (`FEchannels`) + watch history (`FEhistory`) into the local Room DB — read-only, additive merge, no writes to the Google account.

**Architecture:** New self-contained `api/tvauth` package (identity scrape → device flow → encrypted refresh-token store → TVHTML5 Innertube browse client → pure JSON parsers → DB merge), one connect dialog, three settings preferences. Existing WEB/Piped/LibreTube paths untouched; Bearer token allowlisted to `browse` + `account/accounts_list` only.

**Tech Stack:** Kotlin, OkHttp (already used in `ReelShortsFetcher`), kotlinx.serialization JSON (`JsonHelper.json`, as in `ReelShortsFetcher.parseReelPage`), AndroidKeyStore AES/GCM (no security-crypto — deprecated), Room DAOs, JUnit4 unit tests.

**Spec:** `spikes/android-tv-auth/FINDINGS.md` + `RESEARCH.md` (live-verified 2026-12-16).

## Global Constraints

- Read-only: never call write endpoints; never send Bearer to `/player`, `/reel/*`, search.
- Store only the refresh token long-term, AES/GCM-wrapped by an AndroidKeyStore key, in a dedicated prefs file; access token in memory only, single-flight refresh (`Mutex`, refresh at expiry−60s).
- Client identity scraped at runtime from `youtube.com/tv` base.js (YouTube.js `CLIENT_IDENTITY` regex); nothing hard-coded except TV client constants (`TVHTML5`, version bumpable, client-name id `7`).
- Merge is additive only: subscriptions insert/update-by-PK (never delete); history insert-or-ignore by PK, inserted oldest-first so `rowid DESC` ordering shows newest first.
- Manual trigger only (no WorkManager/periodic sync). Opt-in UI copy must disclose unofficial API + account risk.
- Failure to validate (`accounts_list` non-200/no accountItem) aborts import; `invalid_grant` on refresh wipes token and marks disconnected.

## Review Focus

- Refresh token rotation/reuse after app restart (wrong client_secret pairing breaks refresh): identity must be re-scraped consistently; test on device by killing app between connect and import.
- History pagination runaway/duplicates: hard caps (channels ≤25 pages, history ≤10 pages), stop when a page yields 0 new ids.
- Existing local rows must not be degraded: imported history never overwrites (IGNORE); subscription update preserves `verified` and fills only non-null name/avatar.
- Dialog polling must stop on dismiss/expiry (`access_denied`, `expired_token`) and must not leak the coroutine beyond the fragment lifecycle.
- Disconnect must wipe local token even if revoke HTTP calls fail.

---

### Task 1: TV auth core (identity, device flow, encrypted store)

**Files:**
- Create: `app/src/main/java/io/github/theioihub/ytuber/api/tvauth/TvAuthStore.kt`
- Create: `app/src/main/java/io/github/theioihub/ytuber/api/tvauth/TvAuthClient.kt`
- Test: `app/src/test/java/io/github/theioihub/ytuber/TvAuthClientTest.kt`

**Interfaces:**
- Produces: `object TvAuthStore { fun isConnected(): Boolean; fun saveRefreshToken(t: String); fun getRefreshToken(): String?; fun clear(); var accountName: String }`
- Produces: `data class TvDeviceCode(val deviceCode: String, val userCode: String, val verificationUrl: String, val expiresIn: Int, val interval: Int)`
- Produces: `data class TvTokens(val accessToken: String, val refreshToken: String?, val expiresAtEpochSec: Long)`
- Produces: `object TvAuthClient { suspend fun fetchIdentity(): Pair<String,String>; suspend fun requestDeviceCode(id, secret): TvDeviceCode; suspend fun pollForTokens(id, secret, deviceCode, intervalSec, deadlineEpochSec, onPending: () -> Unit = {}): TvTokens; suspend fun refresh(id, secret, refreshToken): TvTokens; suspend fun revoke(refreshToken: String) }` — throws `TvAuthException(error: String)` on OAuth errors (except pending/slow_down handled internally; slow_down adds +5s).
- Pure helpers (unit-testable): `fun parseClientIdentity(baseJs: String): Pair<String,String>?`, `fun parseDeviceCode(json: String): TvDeviceCode?`, `fun parseTokenResponse(json: String): TvTokens?` (expiresAt from `expires_in` + now via injected clock param `nowEpochSec: Long`).

- [ ] **Step 1: Write failing tests** for the three pure parsers (identity regex with minified-style fixture `clientId:"X",clientSecret:"Y"`… note actual regex: `clientId:"(?<id>[^"]+)",[^"]*?:"(?<secret>[^"]+)"`; token response maps expires_in; error body returns null).
- [ ] **Step 2: Run** `./gradlew.bat :app:testDebugUnitTest --tests "*TvAuthClientTest*"` — expected FAIL (unresolved references).
- [ ] **Step 3: Implement** store (AndroidKeyStore AES/GCM, prefs file `youtube_tv_auth`, Base64(iv+ciphertext)) and client (OkHttp JSON POSTs to `youtube.com/o/oauth2/device/code|token`, GET `/tv` scrape; revoke = Google standard revoke then TV JSON revoke, best-effort).
- [ ] **Step 4: Run tests** — expected PASS.
- [ ] **Step 5: Commit** `feat(tvauth): TV device-code auth client + encrypted refresh-token store`

### Task 2: TV Innertube browse client + pure parsers

**Files:**
- Create: `app/src/main/java/io/github/theioihub/ytuber/api/tvauth/TvInnertubeClient.kt`
- Test: `app/src/test/java/io/github/theioihub/ytuber/TvInnertubeParserTest.kt`

**Interfaces:**
- Consumes: `TvAuthClient.refresh(...)`, `TvAuthStore.getRefreshToken()`.
- Produces: `data class TvChannel(val channelId: String, val name: String?, val avatarUrl: String?)`
- Produces: `data class TvHistoryEntry(val videoId: String, val title: String?, val uploaderName: String?, val thumbnailUrl: String?, val isShort: Boolean)`
- Produces: `data class TvBrowsePage<T>(val items: List<T>, val continuation: String?)`
- Produces pure: `parseTvChannelsPage(json: String): TvBrowsePage<TvChannel>`, `parseTvHistoryPage(json: String): TvBrowsePage<TvHistoryEntry>`, `extractContinuation(json: String): String?` (key `continuation` string >30 chars, else `continuationCommand.token`).
- Produces: `object TvInnertubeClient { suspend fun validateAccount(): Boolean; suspend fun fetchAllChannels(maxPages: Int = 25): List<TvChannel>; suspend fun fetchHistory(maxPages: Int = 10): List<TvHistoryEntry> }` — TVHTML5 context (`7.20260311.12.00`), header `X-YouTube-Client-Name: 7`, Bearer from in-memory access token refreshed single-flight via `Mutex`; identity fetched lazily and cached in memory.

- [ ] **Step 1: Write failing tests** with synthetic TV-shaped fixtures modelled on the live skeleton (`FINDINGS.md`): channel tile (`contentId` UC…, title.simpleText, header thumbnail), history regular tile (`watchEndpoint`) + Shorts tile (`reelWatchEndpoint` → isShort=true), continuation extraction, empty/no-tile page.
- [ ] **Step 2: Run tests** — expected FAIL.
- [ ] **Step 3: Implement** parsers by walking for `tileRenderer` objects (ReelShortsFetcher-style raw JSON walk with `JsonHelper.json`); client with OkHttp + access-token management.
- [ ] **Step 4: Run tests** — expected PASS.
- [ ] **Step 5: Commit** `feat(tvauth): TVHTML5 browse client + FEhistory/FEchannels parsers`

### Task 3: Import merge into local DB

**Files:**
- Modify: `app/src/main/java/io/github/theioihub/ytuber/db/dao/LocalSubscriptionDao.kt` (+ `insertImportedAll` IGNORE)
- Modify: `app/src/main/java/io/github/theioihub/ytuber/db/dao/WatchHistoryDao.kt` (+ `insertImportedAll` IGNORE)
- Create: `app/src/main/java/io/github/theioihub/ytuber/api/tvauth/TvImportRepository.kt`
- Test: pure merge-plan functions are covered in Task 2 tests; DB merge verified on device (Task 5).

**Interfaces:**
- Produces: `data class TvPullResult(val channelsImported: Int, val channelsUpdated: Int, val historyImported: Int)`
- Produces: `object TvImportRepository { suspend fun pull(): TvPullResult }` — validateAccount first (abort → `TvAuthException("account_validation_failed")`); channels: existing map by channelId, insert new, REPLACE only when name/avatar non-null-and-changed (preserve `verified`); history: map to `WatchHistoryItem(videoId, title, uploader, thumbnailUrl, isShort, duration=null)`, reverse list, `insertImportedAll`.
- Pure: `fun mergeChannels(existing: Map<String, LocalSubscription>, imported: List<TvChannel>): Pair<List<LocalSubscription>, List<LocalSubscription>>` (toInsert, toUpdate) — unit-testable without Room.

- [ ] **Step 1: Write failing test** for `mergeChannels` (new insert; existing untouched when imported nulls; name/avatar update preserves verified; never deletes).
- [ ] **Step 2: Run test** — expected FAIL.
- [ ] **Step 3: Implement** DAO methods + repository.
- [ ] **Step 4: Run tests** — expected PASS.
- [ ] **Step 5: Commit** `feat(tvauth): additive pull-import of subscriptions + history into Room`

### Task 4: Settings UI + connect dialog

**Files:**
- Modify: `app/src/main/res/xml/account_settings.xml` (new category `@string/youtube_account` with prefs `youtube_tv_connect`, `youtube_tv_import`, `youtube_tv_disconnect`)
- Modify: `app/src/main/java/io/github/theioihub/ytuber/constants/PreferenceKeys.kt` (+3 keys)
- Modify: `app/src/main/java/io/github/theioihub/ytuber/ui/preferences/DataManagementSettings.kt` (wire clicks, `toggleTvAuthUI()` by `TvAuthStore.isConnected()`, import runner toasts result counts; fragment-result from dialog refreshes UI)
- Create: `app/src/main/java/io/github/theioihub/ytuber/ui/dialogs/TvAuthDialog.kt` + `app/src/main/res/layout/dialog_tv_auth.xml` (verification URL text + Open-browser button, big user code, status text, Cancel)
- Modify: `app/src/main/res/values/strings.xml`, `app/src/main/res/values-uk/strings.xml` (copy: connect/import/disconnect, risk disclosure, imported-counts format, error strings)

**Interfaces:**
- Consumes Task 1 `TvAuthClient/TvAuthStore`, Task 3 `TvImportRepository.pull()`.
- Dialog polls via Task 1 on user tap only; on success saves refresh token and sets fragment result `IntentData.loginTask` reuse — no, dedicated key `"youtube_tv_auth_result"` handled in `DataManagementSettings` listener.

- [ ] **Step 1: Strings + XML + keys.** (No test; verified by build/lint compile.)
- [ ] **Step 2: Implement dialog** (lifecycleScope poll until success/error/expiry; slow_down handled in client).
- [ ] **Step 3: Wire settings** (connect shows dialog; import runs `pull()` on IO with progress toast; disconnect confirm → `revoke()` best-effort + `TvAuthStore.clear()`).
- [ ] **Step 4: Build** `./gradlew.bat assembleDebug` — expected SUCCESS.
- [ ] **Step 5: Commit** `feat(tvauth): settings UI + TV connect dialog`

### Task 5: On-device verification (phone connected)

- [ ] Install debug APK: `adb install -r app\build\outputs\apk\debug\app-debug.apk`
- [ ] Settings → connect → enter code at `google.com/device` on phone browser → dialog success.
- [ ] Import → toast counts; verify Subscriptions tab shows pulled channels; History shows pulled entries (local rows for an imported videoId present via `run-as … sqlite3` or UI).
- [ ] Kill/relaunch app → import again (refresh path) → counts stable/idempotent.
- [ ] Disconnect → reconnect works (fresh device code).
- [ ] Record results in `FINDINGS.md`; commit `docs(tvauth): on-device verification results`.

## Self-review notes

- Spec coverage: device flow (T1), identity (T1 scrape), browse history/channels + continuation + paging caps (T2), additive merge (T3), opt-in UI + disclosure + disconnect/revoke (T4), live gates re-check (T5). No schema migration in v1 (watchedAt deferred — ordering via rowid insertion, documented in FINDINGS).
- Type consistency: `TvAuthStore/TvAuthClient/TvInnertubeClient/TvImportRepository.pull()` names used identically in T3/T4.
