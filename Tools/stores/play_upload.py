#!/usr/bin/env python3
"""Upload a signed AAB to a Google Play testing track (docs/release/AGENT_STORE_ACCESS.md, Part D).

    python3 Tools/stores/play_upload.py roadprint-1.0.0-65.aab                    # internal, rolled out
    python3 Tools/stores/play_upload.py app.aab --track alpha --notes "Fixes …"   # closed testing
    python3 Tools/stores/play_upload.py app.aab --draft                           # upload, don't roll out

One Play "edit": upload the bundle, put it on the track with release notes, commit. Testing tracks only
(internal, alpha = closed, beta = open): a production release stays a board decision in Play Console.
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

UPLOAD_API = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3"
TESTING_TRACKS = ("internal", "alpha", "beta")
DEFAULT_NOTES = Path(__file__).resolve().parents[2] / "fastlane/metadata/android/en-US/changelogs/default.txt"


def upload_bundle(play: GooglePlay, edit: str, aab: Path) -> int:
    url = f"{UPLOAD_API}/applications/{play.package_name}/edits/{edit}/bundles?uploadType=media"
    request = urllib.request.Request(url, data=aab.read_bytes(), method="POST", headers={
        "Authorization": "Bearer " + play.token(), "Content-Type": "application/octet-stream",
        "User-Agent": "roadprint-store-tools/1"})
    try:
        with urllib.request.urlopen(request, timeout=900) as response:
            return int(json.loads(response.read())["versionCode"])
    except urllib.error.HTTPError as error:
        raise ApiError(error.code, redact(error.read().decode(errors="replace")[:300])) from None


def is_tester_pro(aab: Path) -> bool:
    """android-app builds with tester_pro on are named roadprint-<version>-<run>-testerpro.aab."""
    return "testerpro" in aab.name.lower()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("aab", type=Path)
    parser.add_argument("--track", default="internal", choices=TESTING_TRACKS)
    parser.add_argument("--notes", help="release notes (default: the listing's changelogs/default.txt)")
    parser.add_argument("--name", help="release name (default: Play uses the version name)")
    parser.add_argument("--draft", action="store_true", help="leave the release as a draft")
    args = parser.parse_args()
    if not args.aab.is_file():
        print(f"no such file: {args.aab}")
        return 1
    if is_tester_pro(args.aab) and args.track == "internal":
        print("note: a tester Pro build on internal hides the paywall from the license-tester purchase test")
    notes = args.notes or (DEFAULT_NOTES.read_text(encoding="utf-8").strip() if DEFAULT_NOTES.is_file() else "")

    play = GooglePlay.from_env()
    base = f"{PLAY_API}/applications/{play.package_name}/edits"
    edit = http("POST", base, token=play.token(), body={})["id"]
    committed = False
    try:
        print(f"uploading {args.aab.name} ({args.aab.stat().st_size // 1_000_000} MB) to {play.package_name} …")
        code = upload_bundle(play, edit, args.aab)
        print(f"uploaded: version code {code}")
        release = {"versionCodes": [str(code)], "status": "draft" if args.draft else "completed"}
        if args.name:
            release["name"] = args.name
        if is_tester_pro(args.aab):
            # Play Console offers "Promote release" to production; the name is the warning there.
            release["name"] = f"{release.get('name') or code} TESTER PRO, never promote to production"[:50]
        if notes:
            release["releaseNotes"] = [{"language": "en-US", "text": notes[:500]}]
        http("PUT", f"{base}/{edit}/tracks/{args.track}", token=play.token(),
             body={"track": args.track, "releases": [release]})
        http("POST", f"{base}/{edit}:commit", token=play.token(), body={})
        committed = True
        print(f"{args.track}: release with version code {code} {'saved as draft' if args.draft else 'rolled out'}")
    except ApiError as e:
        print(f"Play API error: {e}")
        return 1
    finally:
        if not committed:
            try:
                http("DELETE", f"{base}/{edit}", token=play.token())
            except ApiError:
                pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
