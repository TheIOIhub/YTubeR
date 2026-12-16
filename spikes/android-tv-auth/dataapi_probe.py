#!/usr/bin/env python3
"""Probe official YouTube Data API v3 with the TV OAuth access token (counts only)."""
import json
import sys
import urllib.request
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
import spike

tokens = spike.load("tokens.json")
token = tokens["access_token"]

for name, url in [
    ("playlists mine", "https://www.googleapis.com/youtube/v3/playlists?part=id,contentDetails&mine=true&maxResults=50"),
    ("channels mine", "https://www.googleapis.com/youtube/v3/channels?part=id&mine=true"),
]:
    req = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = json.loads(resp.read().decode())
            items = data.get("items", [])
            print(f"{name}: HTTP {resp.status} items={len(items)} pageToken={bool(data.get('nextPageToken'))}")
            if name.startswith("playlists"):
                print(f"  itemCounts={[it.get('contentDetails', {}).get('itemCount') for it in items]}")
    except Exception as e:
        body = ""
        try:
            body = e.read().decode()[:300]  # type: ignore[attr-defined]
        except Exception:
            pass
        print(f"{name}: ERROR {e} {body}")
