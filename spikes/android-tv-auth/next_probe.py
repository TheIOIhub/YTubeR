#!/usr/bin/env python3
"""Probe youtubei/v1/next (watch-next recommendations) pagination, WEB unauthenticated.

Counts only: distinct videoIds per page, overlap, continuation presence.
Also prints a key-only skeleton path census for renderer types.
"""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike

VIDEO_ID = "dQw4w9WgXcQ"  # stable, widely available test video
CLIENT_VERSION = "2.20260708.00.00"  # same constant the app's ReelShortsFetcher uses


def next_page(video_id, continuation=None):
    body = {
        "context": {"client": {"clientName": "WEB", "clientVersion": CLIENT_VERSION, "hl": "en", "gl": "US"}},
        "videoId": video_id,
    }
    if continuation:
        body["continuation"] = continuation
    status, text = spike.http(
        "POST",
        f"https://www.youtube.com/youtubei/v1/next?key=AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8&prettyPrint=false",
        json_body=body,
        headers={
            "X-YouTube-Client-Name": "1",
            "X-YouTube-Client-Version": CLIENT_VERSION,
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36",
        },
    )
    import json as _json
    try:
        return status, _json.loads(text)
    except Exception:
        return status, {"_raw": text[:200]}


def census(data):
    ids, renderers, cont = set(), {}, [None]

    def walk(node):
        if isinstance(node, dict):
            for k, v in node.items():
                if k.endswith("Renderer") or k.endswith("ViewModel"):
                    renderers[k] = renderers.get(k, 0) + 1
                if k == "videoId" and isinstance(v, str) and len(v) == 11:
                    ids.add(v)
                if k == "continuation" and isinstance(v, str) and len(v) > 30 and cont[0] is None:
                    cont[0] = v
                walk(v)
        elif isinstance(node, list):
            for v in node:
                walk(v)

    walk(data)
    return ids, renderers, cont[0]


s1, d1 = next_page(VIDEO_ID)
ids1, r1, c1 = census(d1)
print(f"page1: HTTP {s1} distinct videoIds={len(ids1)} continuation={'yes len=' + str(len(c1)) if c1 else 'NO'}")
print(f"  renderers: {dict(sorted(r1.items(), key=lambda kv: -kv[1])[:12])}")
if c1:
    s2, d2 = next_page(VIDEO_ID, continuation=c1)
    ids2, r2, c2 = census(d2)
    print(f"page2: HTTP {s2} distinct videoIds={len(ids2)} overlap={len(ids1 & ids2)} continuation={'yes' if c2 else 'NO'}")
    print(f"  renderers: {dict(sorted(r2.items(), key=lambda kv: -kv[1])[:12])}")
