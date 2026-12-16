#!/usr/bin/env python3
"""Probe FEwhat_to_watch (TV home, personalized) with the spike TV token. Counts only."""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike


def census(data):
    ids, renderers, cont = set(), {}, []

    def walk(n):
        if isinstance(n, dict):
            for k, v in n.items():
                if k.endswith("Renderer") or k.endswith("ViewModel"):
                    renderers[k] = renderers.get(k, 0) + 1
                if k in ("videoId", "contentId") and isinstance(v, str) and len(v) == 11:
                    ids.add(v)
                if k == "continuation" and isinstance(v, str) and len(v) > 30:
                    cont.append(v)
                walk(v)
        elif isinstance(n, list):
            for v in n:
                walk(v)

    walk(data)
    return ids, renderers, cont


tokens = spike.load("tokens.json")
for label, token in [("auth", tokens["access_token"]), ("unauth", None)]:
    status, data = spike.innertube("browse", token=token, browse_id="FEwhat_to_watch")
    if isinstance(data, dict) and status == 200:
        ids, r, cont = census(data)
        print(f"{label}: HTTP {status} videoIds={len(ids)} continuations={len(cont)} top={dict(sorted(r.items(), key=lambda kv: -kv[1])[:8])}")
        if label == "auth" and cont:
            s2, d2 = spike.innertube("browse", token=token, browse_id="FEwhat_to_watch", continuation=cont[0])
            if isinstance(d2, dict) and s2 == 200:
                ids2, r2, c2 = census(d2)
                print(f"  page2: HTTP {s2} videoIds={len(ids2)} overlap={len(ids & ids2)} continuations={len(c2)}")
            else:
                print(f"  page2: HTTP {s2}")
    else:
        print(f"{label}: HTTP {status} keys={list(data)[:6] if isinstance(data, dict) else type(data)}")
