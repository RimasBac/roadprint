#!/usr/bin/env python3
"""Push the App Store product page texts and screenshots from the repo (docs/release/AGENT_STORE_ACCESS.md).

    python3 Tools/stores/asc_listing.py            # show what App Store Connect has (read-only)
    python3 Tools/stores/asc_listing.py --push     # set texts, subtitle, privacy URL; upload screenshots

Source: fastlane/metadata/en-US/ (description, keywords, promotional_text, support_url, subtitle, privacy_url)
and Design/appstore/out/01.png … 05.png (1320 × 2868, the 6.9-inch iPhone slot, APP_IPHONE_67 in the API).
Works on the version in PREPARE_FOR_SUBMISSION. Screenshots are only uploaded into an empty set; it never
selects a build, submits for review or releases.
"""
from __future__ import annotations

import argparse
import hashlib
import sys
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import ApiError, AppStoreConnect  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
META = ROOT / "fastlane/metadata/en-US"
SHOTS = sorted((ROOT / "Design/appstore/out").glob("0[1-9].png"))
DISPLAY = "APP_IPHONE_67"


def text(name: str) -> str:
    return (META / f"{name}.txt").read_text(encoding="utf-8").strip()


def editable_version(asc: AppStoreConnect) -> dict:
    versions = asc.get(f"/v1/apps/{asc.app_id}/appStoreVersions", {"filter[platform]": "IOS", "limit": "10"})["data"]
    for v in versions:
        if v["attributes"]["appStoreState"] in ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"):
            return v
    raise SystemExit("no editable App Store version")


def upload_screenshot(asc: AppStoreConnect, set_id: str, path: Path) -> str:
    data = path.read_bytes()
    shot = asc.send("POST", "/v1/appScreenshots", {"data": {
        "type": "appScreenshots", "attributes": {"fileName": path.name, "fileSize": len(data)},
        "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}}})["data"]
    for op in shot["attributes"]["uploadOperations"]:
        chunk = data[op["offset"]: op["offset"] + op["length"]]
        req = urllib.request.Request(op["url"], data=chunk, method=op["method"],
                                     headers={h["name"]: h["value"] for h in op.get("requestHeaders", [])})
        with urllib.request.urlopen(req, timeout=120) as r:
            r.read()
    asc.send("PATCH", f"/v1/appScreenshots/{shot['id']}", {"data": {
        "type": "appScreenshots", "id": shot["id"],
        "attributes": {"uploaded": True, "sourceFileChecksum": hashlib.md5(data).hexdigest()}}})
    state = None
    for _ in range(24):
        state = (asc.get(f"/v1/appScreenshots/{shot['id']}")["data"]["attributes"].get("assetDeliveryState") or {}).get("state")
        if state in ("COMPLETE", "FAILED"):
            break
        time.sleep(5)
    return state or "?"


def show(asc: AppStoreConnect, version: dict) -> None:
    print(f"version {version['attributes']['versionString']}: {version['attributes']['appStoreState']}")
    for loc in asc.get(f"/v1/appStoreVersions/{version['id']}/appStoreVersionLocalizations")["data"]:
        a = loc["attributes"]
        print(f"  {a['locale']}: description {len(a.get('description') or '')} chars, keywords {len(a.get('keywords') or '')}, "
              f"promo {len(a.get('promotionalText') or '')}, support {a.get('supportUrl')}")
        for s in asc.get(f"/v1/appStoreVersionLocalizations/{loc['id']}/appScreenshotSets", {"include": "appScreenshots"})["data"]:
            n = len((s["relationships"].get("appScreenshots") or {}).get("data") or [])
            print(f"  screenshots {s['attributes']['screenshotDisplayType']}: {n}")
    for info in asc.get(f"/v1/apps/{asc.app_id}/appInfos")["data"]:
        for l in asc.get(f"/v1/appInfos/{info['id']}/appInfoLocalizations")["data"]:
            a = l["attributes"]
            print(f"  app info {a['locale']}: name {a.get('name')!r}, subtitle {a.get('subtitle')!r}, privacy {a.get('privacyPolicyUrl')}")


def push(asc: AppStoreConnect, version: dict) -> None:
    locs = asc.get(f"/v1/appStoreVersions/{version['id']}/appStoreVersionLocalizations")["data"]
    loc = next(l for l in locs if l["attributes"]["locale"] == "en-US")
    asc.send("PATCH", f"/v1/appStoreVersionLocalizations/{loc['id']}", {"data": {
        "type": "appStoreVersionLocalizations", "id": loc["id"], "attributes": {
            "description": text("description"), "keywords": text("keywords"),
            "promotionalText": text("promotional_text"), "supportUrl": text("support_url")}}})
    print("version texts: description, keywords, promotional text, support URL set")

    infos = asc.get(f"/v1/apps/{asc.app_id}/appInfos")["data"]
    info = next((i for i in infos if (i["attributes"].get("appStoreState") or i["attributes"].get("state")) != "READY_FOR_SALE"), infos[0])
    il = next(l for l in asc.get(f"/v1/appInfos/{info['id']}/appInfoLocalizations")["data"] if l["attributes"]["locale"] == "en-US")
    asc.send("PATCH", f"/v1/appInfoLocalizations/{il['id']}", {"data": {
        "type": "appInfoLocalizations", "id": il["id"], "attributes": {
            "name": text("name"), "subtitle": text("subtitle"), "privacyPolicyUrl": text("privacy_url")}}})
    print("app info: name, subtitle, privacy policy URL set")

    sets = asc.get(f"/v1/appStoreVersionLocalizations/{loc['id']}/appScreenshotSets", {"include": "appScreenshots"})["data"]
    shot_set = next((s for s in sets if s["attributes"]["screenshotDisplayType"] == DISPLAY), None)
    if shot_set is None:
        shot_set = asc.send("POST", "/v1/appScreenshotSets", {"data": {
            "type": "appScreenshotSets", "attributes": {"screenshotDisplayType": DISPLAY},
            "relationships": {"appStoreVersionLocalization": {"data": {"type": "appStoreVersionLocalizations", "id": loc["id"]}}}}})["data"]
        existing = 0
    else:
        existing = len((shot_set["relationships"].get("appScreenshots") or {}).get("data") or [])
    if existing:
        print(f"screenshots {DISPLAY}: {existing} already there, left as they are")
        return
    for path in SHOTS:
        print(f"screenshot {path.name}: {upload_screenshot(asc, shot_set['id'], path)}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--push", action="store_true")
    args = parser.parse_args()
    asc = AppStoreConnect.from_env()
    try:
        version = editable_version(asc)
        if args.push:
            push(asc, version)
            print("---")
        show(asc, version)
    except ApiError as e:
        print(f"App Store Connect API error: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
