#!/usr/bin/env python3
"""Locate continuation token paths in page2 of youtubei/v1/next (paths+lengths only)."""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from next_probe3 import next_page, find_upnext_token, video_ids  # noqa: module runs probe3 (known output)

VIDEO_ID = "dQw4w9WgXcQ"
s1, d1 = next_page(VIDEO_ID)
tok = find_upnext_token(d1)
s2, d2 = next_page(VIDEO_ID, continuation=tok)
print(f"page2 HTTP {s2} ids={len(video_ids(d2))} top_keys={list(d2)[:10]}")

hits = []


def walk(node, path):
    if isinstance(node, dict):
        for k, v in node.items():
            p = f"{path}.{k}" if path else k
            if "continuation" in k.lower() and isinstance(v, str) and len(v) > 30:
                hits.append(f"{p}: str(len={len(v)})")
            if k == "token" and isinstance(v, str) and len(v) > 100:
                hits.append(f"{p}: str(len={len(v)})")
            walk(v, p)
    elif isinstance(node, list):
        for i, v in enumerate(node):
            walk(v, f"{path}[{i}]")


walk(d2, "")
for h in hits[:20]:
    print(h)
print(f"total hits: {len(hits)}")
