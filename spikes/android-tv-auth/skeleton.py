#!/usr/bin/env python3
"""Print key-only skeleton of first tileRenderer in FEhistory/FEchannels page1.
String values are masked (type+len only); browseId/videoId shown as shape only."""
import json
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike


def find_first(node, key):
    if isinstance(node, dict):
        if key in node and isinstance(node[key], dict):
            return node[key]
        for v in node.values():
            found = find_first(v, key)
            if found is not None:
                return found
    elif isinstance(node, list):
        for v in node:
            found = find_first(v, key)
            if found is not None:
                return found
    return None


def skeleton(node, depth=0, max_depth=7):
    pad = "  " * depth
    if isinstance(node, dict):
        for k, v in node.items():
            if isinstance(v, (dict, list)):
                print(f"{pad}{k}: {type(v).__name__}({len(v)})")
                if depth < max_depth:
                    skeleton(v, depth + 1, max_depth)
            elif isinstance(v, str):
                shape = f"UC-guid:{len(v)}" if (k == "browseId" and v.startswith("UC")) else f"str(len={len(v)})"
                print(f"{pad}{k}: {shape}")
            else:
                print(f"{pad}{k}: {type(v).__name__}={v!r}"[:120])
    elif isinstance(node, list):
        for i, v in enumerate(node[:3]):
            print(f"{pad}[{i}]")
            skeleton(v, depth + 1, max_depth)


tokens = spike.load("tokens.json")
for page in ["FEhistory", "FEchannels"]:
    status, data = spike.innertube("browse", token=tokens["access_token"], browse_id=page)
    tile = find_first(data, "tileRenderer")
    print(f"\n===== {page} first tileRenderer (HTTP {status}) =====")
    skeleton(tile)
    print(f"\n----- {page} metadata subtree, deep -----")
    skeleton(tile.get("metadata"), max_depth=12) if isinstance(tile, dict) else None
