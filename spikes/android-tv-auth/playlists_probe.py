#!/usr/bin/env python3
"""Probe TV candidate endpoints for the user's playlists (counts/census only)."""
import re
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike

PL_RE = re.compile(r"^(PL|UU|FL|LL|WL|LP|OLAK)[0-9A-Za-z_\-]{8,}$")


def census(data):
    renderers, pl_ids, cont = {}, set(), [0]

    def walk(node):
        if isinstance(node, dict):
            for k, v in node.items():
                if k.endswith("Renderer"):
                    renderers[k] = renderers.get(k, 0) + 1
                if k == "continuation" and isinstance(v, str) and len(v) > 30:
                    cont[0] += 1
                if isinstance(v, str) and PL_RE.match(v):
                    pl_ids.add(v)
                walk(v)
        elif isinstance(node, list):
            for v in node:
                walk(v)

    walk(data)
    return renderers, pl_ids, cont[0]


tokens = spike.load("tokens.json")
token = tokens["access_token"]
probes = [
    ("browse", "FEplaylist_aggregation"),
    ("browse", "FEplaylists"),
    ("guide", None),
]
VL_RE = re.compile(r"^VL(PL|UU|FL|LL|WL|LP|OLAK)")


def vl_census(data):
    ids = set()

    def walk(node):
        if isinstance(node, dict):
            for k, v in node.items():
                if isinstance(v, str) and VL_RE.match(v):
                    ids.add(v)
                walk(v)
        elif isinstance(node, list):
            for v in node:
                walk(v)

    walk(data)
    return ids


for path, browse in probes:
    status, data = spike.innertube(path, token=token, browse_id=browse)
    if isinstance(data, dict) and status == 200:
        renderers, pl_ids, cont = census(data)
        top = dict(sorted(renderers.items(), key=lambda kv: -kv[1])[:8])
        print(f"{path} browseId={browse}: HTTP {status} playlistIds={len(pl_ids)} vlIds={len(vl_census(data))} continuation={cont} renderers={top}")
        if browse == "FEplaylist_aggregation":
            token2 = spike.find_continuation(data)
            print(f"  aggregation continuation found: {bool(token2)}")
            if token2:
                s2, d2 = spike.innertube("browse", token=token, browse_id="FEplaylist_aggregation", continuation=token2)
                if isinstance(d2, dict) and s2 == 200:
                    r2, p2, c2 = census(d2)
                    print(f"  page2: HTTP {s2} vlIds={len(vl_census(d2))} continuation={c2} renderers={dict(sorted(r2.items(), key=lambda kv: -kv[1])[:8])}")
                else:
                    print(f"  page2: HTTP {s2}")
    else:
        print(f"{path} browseId={browse}: HTTP {status} keys={list(data)[:6] if isinstance(data, dict) else type(data)}")

status, data = spike.innertube("browse", token=token, browse_id="FElibrary")
if isinstance(data, dict) and status == 200:
    r, p, c = census(data)
    print(f"browse FElibrary: HTTP {status} vlIds={len(vl_census(data))} continuation={c} renderers={dict(sorted(r.items(), key=lambda kv: -kv[1])[:10])}")
else:
    print(f"browse FElibrary: HTTP {status}")
