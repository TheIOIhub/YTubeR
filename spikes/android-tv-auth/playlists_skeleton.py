#!/usr/bin/env python3
"""Skeleton of FEplaylist_aggregation TV response (keys only, strings masked)."""
import re
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike
from skeleton import find_first, skeleton  # noqa - skeleton.py runs probes on import? guard below

tokens = spike.load("tokens.json")
status, data = spike.innertube("browse", token=tokens["access_token"], browse_id="FEplaylist_aggregation")
print("HTTP", status)

vl_ids = set()
def walk(node):
    if isinstance(node, dict):
        for k, v in node.items():
            if isinstance(v, str) and re.match(r"^VL(PL|UU|FL|LL|WL|LP|OLAK)", v):
                vl_ids.add(v)
            walk(v)
    elif isinstance(node, list):
        for v in node:
            walk(v)
walk(data)
print(f"distinct VL* ids: {len(vl_ids)} prefixes={[x[:4] for x in list(vl_ids)[:10]]}")

for key in ["tileRenderer", "lineRenderer"]:
    node = find_first(data, key)
    print(f"\n===== first {key} =====")
    skeleton(node, max_depth=8)
