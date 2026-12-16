#!/usr/bin/env python3
"""Probe browse VLWL / VLLL (Watch Later / Liked) item pages: counts only."""
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike
from playlists_probe import census  # noqa - module-level probes run on import (already known-good output)

tokens = spike.load("tokens.json")
for bid in ["VLWL", "VLLL"]:
    status, data = spike.innertube("browse", token=tokens["access_token"], browse_id=bid)
    if isinstance(data, dict) and status == 200:
        r, p, c = census(data)
        cont = spike.find_continuation(data)
        print(f"{bid}: HTTP {status} tiles={r.get('tileRenderer', 0)} continuation={c} tokenFound={bool(cont)} top={dict(sorted(r.items(), key=lambda kv: -kv[1])[:6])}")
    else:
        print(f"{bid}: HTTP {status} keys={list(data)[:6] if isinstance(data, dict) else type(data)}")
