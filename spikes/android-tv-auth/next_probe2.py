#!/usr/bin/env python3
"""Find continuation token paths in youtubei/v1/next response (paths + lengths only)."""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from next_probe import next_page  # re-runs probe1 prints (2 calls), acceptable

VIDEO_ID = "dQw4w9WgXcQ"
status, data = next_page(VIDEO_ID)
print(f"HTTP {status}")

hits = []


def walk(node, path):
    if isinstance(node, dict):
        for k, v in node.items():
            p = f"{path}.{k}" if path else k
            if "continuation" in k.lower():
                desc = f"str(len={len(v)})" if isinstance(v, str) else type(v).__name__
                hits.append(f"{p}: {desc}")
                if isinstance(v, dict):
                    for kk, vv in v.items():
                        hits.append(f"{p}.{kk}: {type(vv).__name__}" + (f"(len={len(vv)})" if isinstance(vv, str) else ""))
            walk(v, p)
    elif isinstance(node, list):
        for i, v in enumerate(node):
            walk(v, f"{path}[{i}]")


walk(data, "")
for h in hits[:30]:
    print(h)
print(f"total continuation-ish keys: {len(hits)}")
