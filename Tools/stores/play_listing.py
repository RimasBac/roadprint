#!/usr/bin/env python3
"""Push the Google Play store listing from the repo (docs/release/AGENT_STORE_ACCESS.md, Part D).

    python3 Tools/stores/play_listing.py                       # show what Play has (read-only)
    python3 Tools/stores/play_listing.py --push [--screenshots DIR]

Source: fastlane/metadata/android/en-US/ (title.txt, short_description.txt, full_description.txt,
images/icon.png, images/featureGraphic.png) and, with --screenshots, the phone screenshots in DIR (sorted by
name; the android-app run's play-store-screenshots artifact). Also sets the contact email and website.
--push replaces the listing texts and those images in one Play edit and commits it; nothing is released.
"""
from __future__ import annotations

import argparse
import json
import sys
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import PLAY_API, ApiError, GooglePlay, http, redact  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
META = ROOT / "fastlane/metadata/android/en-US"
UPLOAD_API = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3"
LANG = "en-US"
CONTACT_EMAIL = "roadprint.info@gmail.com"
CONTACT_WEBSITE = "https://rimasbac.github.io/roadprint/"


def upload_image(play: GooglePlay, edit: str, kind: str, path: Path) -> None:
    url = f"{UPLOAD_API}/applications/{play.package_name}/edits/{edit}/listings/{LANG}/{kind}?uploadType=media"
    request = urllib.request.Request(url, data=path.read_bytes(), method="POST", headers={
        "Authorization": "Bearer " + play.token(), "Content-Type": "image/png", "User-Agent": "roadprint-store-tools/1"})
    try:
        with urllib.request.urlopen(request, timeout=300) as response:
            json.loads(response.read())
    except urllib.error.HTTPError as error:
        raise ApiError(error.code, redact(error.read().decode(errors="replace")[:300])) from None


def show(play: GooglePlay, base: str, edit: str) -> None:
    d = http("GET", f"{base}/{edit}/details", token=play.token())
    print("contact:", d.get("contactEmail"), d.get("contactWebsite"))
    for l in http("GET", f"{base}/{edit}/listings", token=play.token()).get("listings", []):
        print(f"listing {l['language']}: title {l.get('title')!r}, short {len(l.get('shortDescription') or '')} chars, "
              f"full {len(l.get('fullDescription') or '')} chars")
    for kind in ("icon", "featureGraphic", "phoneScreenshots"):
        print(f"{kind}: {len(http('GET', f'{base}/{edit}/listings/{LANG}/{kind}', token=play.token()).get('images', []))}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--push", action="store_true")
    parser.add_argument("--screenshots", type=Path, help="folder of phone screenshots (PNG, 16:9 or 9:16)")
    args = parser.parse_args()

    play = GooglePlay.from_env()
    base = f"{PLAY_API}/applications/{play.package_name}/edits"
    edit = http("POST", base, token=play.token(), body={})["id"]
    committed = False
    try:
        if args.push:
            text = lambda name: (META / name).read_text(encoding="utf-8").strip()
            listing = {"language": LANG, "title": text("title.txt"), "shortDescription": text("short_description.txt"),
                       "fullDescription": text("full_description.txt")}
            assert len(listing["title"]) <= 30 and len(listing["shortDescription"]) <= 80 and len(listing["fullDescription"]) <= 4000
            details = http("GET", f"{base}/{edit}/details", token=play.token())
            details.update({"contactEmail": CONTACT_EMAIL, "contactWebsite": CONTACT_WEBSITE})
            http("PUT", f"{base}/{edit}/details", token=play.token(), body=details)
            http("PUT", f"{base}/{edit}/listings/{LANG}", token=play.token(), body=listing)
            print(f"listing: title {listing['title']!r}, short and full description set; contact email and website set")
            for kind, name in (("icon", "icon.png"), ("featureGraphic", "featureGraphic.png")):
                http("DELETE", f"{base}/{edit}/listings/{LANG}/{kind}", token=play.token())
                upload_image(play, edit, kind, META / "images" / name)
                print(f"{kind}: uploaded {name}")
            if args.screenshots:
                shots = sorted(args.screenshots.glob("*.png"))[:8]
                http("DELETE", f"{base}/{edit}/listings/{LANG}/phoneScreenshots", token=play.token())
                for shot in shots:
                    upload_image(play, edit, "phoneScreenshots", shot)
                print(f"phoneScreenshots: uploaded {len(shots)} ({', '.join(s.name for s in shots)})")
            http("POST", f"{base}/{edit}:commit", token=play.token(), body={})
            committed = True
            print("committed")
            edit = http("POST", base, token=play.token(), body={})["id"]
        show(play, base, edit)
    except ApiError as e:
        print(f"Play API error: {e}")
        return 1
    finally:
        if not committed or args.push:
            try:
                http("DELETE", f"{base}/{edit}", token=play.token())
            except ApiError:
                pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
