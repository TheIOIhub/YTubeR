#!/usr/bin/env python3
"""Feasibility spike: Android TV-style (device-code) authorisation for YTubeR.

Throwaway spike, NOT product code. Never stores tokens in the repo:
all state lives in %TEMP%\\ytuber-tv-spike\\ (override with YTUBER_TV_SPIKE_DIR).

Modes:
  probe-tv    Scrape current TV client_id/secret from youtube.com/tv base.js
              (the way YouTube.js does it -- creds rotate), then request a
              device code from youtube.com/o/oauth2/device/code.
              Prints user_code / verification_url / expiry. No token yet.
  poll        Poll youtube.com/o/oauth2/token until the user approves at
              verification_url (or timeout). On success saves tokens to the
              temp state dir and prints scopes/expiry only, never token values.
  innertube   With a saved access token: authenticated read-only Innertube
              probes (account menu, FEhistory, FEsubscriptions) printed as
              counts/status only. Also runs an unauthenticated control call.
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

STATE_DIR = Path(os.environ.get("YTUBER_TV_SPIKE_DIR", Path(os.environ.get("TEMP", ".")) / "ytuber-tv-spike"))
UA = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"  # YouTube.js TV client UA
YT_BASE = "https://www.youtube.com"
SCOPES = "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content"  # YouTube.js OAuth2.ts getDeviceAndUserCode


def http(method, url, *, json_body=None, form=None, headers=None, timeout=60):
    data = None
    hdrs = {"User-Agent": UA, **(headers or {})}
    if json_body is not None:
        data = json.dumps(json_body).encode()
        hdrs["Content-Type"] = "application/json"
    elif form is not None:
        data = urllib.parse.urlencode(form).encode()
        hdrs["Content-Type"] = "application/x-www-form-urlencoded"
    req = urllib.request.Request(url, data=data, method=method, headers=hdrs)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8", "ignore")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "ignore")


def scrape_tv_credentials():
    """Mirror YouTube.js OAuth2#getClientID: parse clientId/clientSecret out of /tv base.js."""
    status, html = http("GET", f"{YT_BASE}/tv")
    print(f"GET /tv -> {status}, {len(html)} bytes")
    m = re.search(r'<script id="base-js"[^>]*src="([^"]+)"', html)
    if not m:
        raise SystemExit("base-js script tag not found on /tv page")
    src = urllib.parse.urljoin(YT_BASE + "/", m.group(1))
    status, js = http("GET", src)
    print(f"GET base.js -> {status}, {len(js)} bytes")
    # YouTube.js Constants.OAUTH.REGEX.CLIENT_IDENTITY: in minified base.js the
    # secret is the next quoted string after clientId:"...", key name stripped.
    ident = re.search(r'clientId:"(?P<client_id>[^"]+)",[^"]*?:"(?P<client_secret>[^"]+)"', js)
    cid = ident if ident else re.search(r'clientId:\s*"([\d]+-[a-z0-9]+\.apps\.googleusercontent\.com)"', js)
    secret = None
    if ident:
        secret = type("M", (), {"group": lambda self, i, _s=ident.group("client_secret"): _s})()
    if not cid:
        raise SystemExit("clientId not found in base.js (scrape patterns need updating)")
    print(f"client_id   : {cid.group(1)}")
    print(f"client_secret: {'found, len=' + str(len(secret.group(1))) if secret else 'NOT FOUND'}")
    return cid.group(1), (secret.group(1) if secret else None)


def save(name, obj):
    STATE_DIR.mkdir(parents=True, exist_ok=True)
    (STATE_DIR / name).write_text(json.dumps(obj), encoding="utf-8")
    print(f"[state] wrote {STATE_DIR / name}")


def load(name):
    return json.loads((STATE_DIR / name).read_text(encoding="utf-8"))


def probe_tv():
    client_id, client_secret = scrape_tv_credentials()
    state = {"client_id": client_id, "client_secret": client_secret}
    status, text = http("POST", f"{YT_BASE}/o/oauth2/device/code", json_body={
        "client_id": client_id,
        "scope": SCOPES,
        "device_id": str(uuid.uuid4()),
        "device_model": "ytlr::",
    })
    print(f"POST /o/oauth2/device/code -> {status}")
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        raise SystemExit(f"non-JSON response: {text[:300]}")
    if status != 200 or "device_code" not in data:
        print(json.dumps(data, indent=2)[:2000])
        raise SystemExit("device code request failed")
    state.update(data)
    save("pending.json", state)
    print(f"user_code        : {data.get('user_code')}")
    print(f"verification_url : {data.get('verification_url')}")
    print(f"expires_in       : {data.get('expires_in')}s  interval: {data.get('interval')}s")
    print("Next: open verification_url on the phone, enter user_code, then run: spike.py poll")


def poll(timeout_s=600):
    state = load("pending.json")
    device_code = state["device_code"]
    interval = max(int(state.get("interval") or 5), 5)
    deadline = time.time() + timeout_s
    payload = {
        "client_id": state["client_id"],
        "code": device_code,
        "grant_type": "http://oauth.net/grant_type/device/1.0",
    }
    if state.get("client_secret"):
        payload["client_secret"] = state["client_secret"]
    while time.time() < deadline:
        status, text = http("POST", f"{YT_BASE}/o/oauth2/token", json_body=payload)
        try:
            data = json.loads(text)
        except json.JSONDecodeError:
            print(f"token poll -> {status}, non-JSON: {text[:200]}")
            return
        err = data.get("error") or data.get("error_code")
        if status == 200 and "access_token" in data:
            save("tokens.json", data)
            print("SUCCESS: tokens saved to temp state (values not printed)")
            print(f"scope={data.get('scope')} expires_in={data.get('expires_in')} token_type={data.get('token_type')}")
            print(f"has_refresh_token={bool(data.get('refresh_token'))}")
            return
        print(f"poll -> {status} error={err}")
        if err in ("expired_token", "bad_verification_code"):
            print("device code expired/invalid -- rerun probe-tv")
            return
        time.sleep(interval)
    print("poll timed out")


def poll_once():
    state = load("pending.json")
    payload = {
        "client_id": state["client_id"],
        "code": state["device_code"],
        "grant_type": "http://oauth.net/grant_type/device/1.0",
    }
    if state.get("client_secret"):
        payload["client_secret"] = state["client_secret"]
    status, text = http("POST", f"{YT_BASE}/o/oauth2/token", json_body=payload)
    print(f"POST /o/oauth2/token -> {status}: {text[:300]}")


def innertube(path, *, token=None, browse_id=None, continuation=None):
    body = {"context": {"client": {
        "clientName": "TVHTML5",
        "clientVersion": "7.20260311.12.00",  # YouTube.js Constants.CLIENTS.TV
        "hl": "en", "gl": "US",
    }}}
    if browse_id:
        body["browseId"] = browse_id
    if continuation:
        body["continuation"] = continuation
    headers = {"X-YouTube-Client-Name": "7", "X-YouTube-Client-Version": body["context"]["client"]["clientVersion"]}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    status, text = http("POST", f"{YT_BASE}/youtubei/v1/{path}?key=AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8&prettyPrint=false",
                        json_body=body, headers=headers)
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        return status, {"_raw_len": len(text)}
    return status, data


def count_ids(node, key):
    """Count distinct values of `key` anywhere in the JSON (counts only, no titles)."""
    ids = set()
    if isinstance(node, dict):
        for k, v in node.items():
            if k == key and isinstance(v, str):
                ids.add(v)
            else:
                ids |= count_ids(v, key)
    elif isinstance(node, list):
        for v in node:
            ids |= count_ids(v, key)
    return ids


def probe_innertube():
    tokens = load("tokens.json")
    token = tokens["access_token"]
    for label, path, browse in [
        ("accounts_list (auth)", "account/accounts_list", None),
        ("accountMenu (auth)", "account/accountMenu", None),
        ("FEhistory (auth)", "browse", "FEhistory"),
        ("FEchannels (auth)", "browse", "FEchannels"),
        ("FEsubscriptions (auth)", "browse", "FEsubscriptions"),
    ]:
        status, data = innertube(path, token=token, browse_id=browse)
        print(f"{label}: HTTP {status}, videoIds={len(count_ids(data, 'videoId'))}, "
              f"channelIds={len(count_ids(data, 'channelId'))}, top_keys={list(data)[:8]}")
        # Surface server error reason only (diagnoses e.g. 400 INVALID_ARGUMENT), never content.
        resp_ctx = data.get("responseContext", {})
        print(f"   error={data.get('error')} responseContext_error={resp_ctx.get('error') or resp_ctx.get('errors')}")
    status, data = innertube("browse", token=None, browse_id="FEhistory")
    print(f"FEhistory (UNAUTH control): HTTP {status}, videoIds={len(count_ids(data, 'videoId'))}, top_keys={list(data)[:8]}")


def structure():
    """Renderer/key census for FEhistory + FEchannels (counts only, no titles/names)."""
    tokens = load("tokens.json")
    token = tokens["access_token"]
    for label, path, browse in [("FEhistory", "browse", "FEhistory"), ("FEchannels", "browse", "FEchannels"),
                                ("accounts_list", "account/accounts_list", None)]:
        status, data = innertube(path, token=token, browse_id=browse)
        renderers, keys_with_values = {}, {}
        all_keys = {}
        uc_ids = set()
        continuations = [0]

        def walk(node):
            if isinstance(node, dict):
                for k, v in node.items():
                    all_keys[k] = all_keys.get(k, 0) + 1
                    if k.endswith("Renderer"):
                        renderers[k] = renderers.get(k, 0) + 1
                    if k in ("browseId", "videoId", "channelId") and isinstance(v, str) and v:
                        keys_with_values.setdefault(k, set()).add(v)
                    if k == "continuation" and v:
                        continuations[0] += 1
                    if isinstance(v, str) and re.fullmatch(r"UC[0-9A-Za-z_\-]{22}", v):
                        uc_ids.add(v)
                    walk(v)
            elif isinstance(node, list):
                for v in node:
                    walk(v)

        walk(data)
        print(f"== {label} HTTP {status}")
        print(f"   distinct by key: { {k: len(v) for k, v in keys_with_values.items()} }")
        print(f"   distinct UC-shaped ids anywhere: {len(uc_ids)}")
        print(f"   continuation tokens present: {continuations[0]}")
        print(f"   renderers: {dict(sorted(renderers.items(), key=lambda kv: -kv[1]))}")
        print(f"   top keys: {dict(sorted(all_keys.items(), key=lambda kv: -kv[1])[:25])}")


def find_continuation(node):
    if isinstance(node, dict):
        for k, v in node.items():
            if k == "continuation" and isinstance(v, str) and len(v) > 30:
                return v
            if k in ("continuationCommand", "nextContinuationData") and isinstance(v, dict):
                tok = v.get("token") or v.get("continuation")
                if isinstance(tok, str) and tok:
                    return tok
        for v in node.values():
            found = find_continuation(v)
            if found:
                return found
    elif isinstance(node, list):
        for v in node:
            found = find_continuation(v)
            if found:
                return found
    return None


def refresh():
    tokens = load("tokens.json")
    pending = load("pending.json")
    payload = {
        "client_id": pending["client_id"],
        "client_secret": pending.get("client_secret"),
        "refresh_token": tokens["refresh_token"],
        "grant_type": "refresh_token",
    }
    status, text = http("POST", f"{YT_BASE}/o/oauth2/token", json_body=payload)
    print(f"POST /o/oauth2/token (refresh) -> {status}")
    try:
        data = json.loads(text)
    except json.JSONDecodeError:
        print(text[:300])
        return
    if "access_token" in data:
        tokens.update(data)
        if not data.get("refresh_token"):
            tokens["refresh_token"] = payload["refresh_token"]
        save("tokens.json", tokens)
        print(f"refresh OK: expires_in={data.get('expires_in')} scope={data.get('scope')} new_refresh_issued={bool(data.get('refresh_token'))}")
    else:
        print(f"refresh FAILED: error={data.get('error')} desc={data.get('error_description')}")


def page2():
    tokens = load("tokens.json")
    token = tokens["access_token"]
    s1, d1 = innertube("browse", token=token, browse_id="FEhistory")
    ids1 = count_ids(d1, "videoId")
    cont = find_continuation(d1)
    print(f"page1: HTTP {s1} videoIds={len(ids1)} continuation_found={bool(cont)} len={len(cont) if cont else 0}")
    if not cont:
        return
    s2, d2 = innertube("browse", token=token, browse_id="FEhistory", continuation=cont)
    ids2 = count_ids(d2, "videoId")
    print(f"page2: HTTP {s2} videoIds={len(ids2)} overlap_with_page1={len(ids1 & ids2)} "
          f"continuation_found={bool(find_continuation(d2))}")


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "probe-tv"
    {"probe-tv": probe_tv, "poll": poll, "poll-once": poll_once, "innertube": probe_innertube,
     "structure": structure, "refresh": refresh, "page2": page2}[mode]()
