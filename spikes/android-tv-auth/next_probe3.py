#!/usr/bin/env python3
"""Page2 of youtubei/v1/next + lockupViewModel skeleton (masked)."""
import json
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike

VIDEO_ID = "dQw4w9WgXcQ"
CLIENT_VERSION = "2.20260708.00.00"


def next_page(video_id, continuation=None):
    body = {"context": {"client": {"clientName": "WEB", "clientVersion": CLIENT_VERSION, "hl": "en", "gl": "US"}}, "videoId": video_id}
    if continuation:
        body["continuation"] = continuation
    status, text = spike.http(
        "POST",
        "https://www.youtube.com/youtubei/v1/next?key=AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8&prettyPrint=false",
        json_body=body,
        headers={"X-YouTube-Client-Name": "1", "X-YouTube-Client-Version": CLIENT_VERSION,
                 "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"},
    )
    return status, json.loads(text)


def find_upnext_token(data):
    results = data.get("contents", {}).get("twoColumnWatchNextResults", {}).get("secondaryResults", {}).get("secondaryResults", {}).get("results", [])
    for item in results:
        cir = item.get("continuationItemRenderer") if isinstance(item, dict) else None
        if cir:
            tok = cir.get("continuationEndpoint", {}).get("continuationCommand", {}).get("token")
            if tok:
                return tok
    return None


def video_ids(data):
    ids = set()

    def walk(n):
        if isinstance(n, dict):
            for k, v in n.items():
                if k == "videoId" and isinstance(v, str) and len(v) == 11:
                    ids.add(v)
                if k == "contentId" and isinstance(v, str) and len(v) == 11:
                    ids.add(v)
                walk(v)
        elif isinstance(n, list):
            for v in n:
                walk(v)

    walk(data)
    return ids


def find_first(node, key):
    if isinstance(node, dict):
        if key in node and isinstance(node[key], dict):
            return node[key]
        for v in node.values():
            f = find_first(v, key)
            if f is not None:
                return f
    elif isinstance(node, list):
        for v in node:
            f = find_first(v, key)
            if f is not None:
                return f
    return None


def skeleton(node, depth=0, max_depth=6):
    pad = "  " * depth
    if isinstance(node, dict):
        for k, v in node.items():
            if isinstance(v, (dict, list)):
                print(f"{pad}{k}: {type(v).__name__}({len(v)})")
                if depth < max_depth:
                    skeleton(v, depth + 1, max_depth)
            elif isinstance(v, str):
                print(f"{pad}{k}: str(len={len(v)})")
            else:
                print(f"{pad}{k}: {type(v).__name__}={v!r}"[:100])
    elif isinstance(node, list):
        for i, v in enumerate(node[:2]):
            print(f"{pad}[{i}]")
            skeleton(v, depth + 1, max_depth)


s1, d1 = next_page(VIDEO_ID)
ids1 = video_ids(d1)
tok = find_upnext_token(d1)
print(f"page1 ids={len(ids1)} token={'len=' + str(len(tok)) if tok else None}")
if tok:
    s2, d2 = next_page(VIDEO_ID, continuation=tok)
    ids2 = video_ids(d2)
    print(f"page2 HTTP {s2} ids={len(ids2)} overlap={len(ids1 & ids2)} token2={'yes' if find_upnext_token(d2) else 'NO'}")

print("\n===== first lockupViewModel skeleton =====")
skeleton(find_first(d1, "lockupViewModel"))
