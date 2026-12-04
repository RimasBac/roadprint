#!/usr/bin/env python3
"""Show or add the 7-day free trial (introductory offer) on RoadPrint's App Store subscriptions.

    python3 Tools/stores/asc_intro_offers.py                  # count offers per subscription (read-only)
    python3 Tools/stores/asc_intro_offers.py --create monthly # add the free week where it is missing

Apple keeps one introductory offer per territory, so --create adds a FREE_TRIAL ONE_WEEK offer in every
territory the subscription is available in and that has none yet. Existing offers are never changed.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import ApiError, AppStoreConnect  # noqa: E402

SUBSCRIPTIONS = {"monthly": "com.rimasbac.roadprint.pro.monthly", "yearly": "com.rimasbac.roadprint.pro.yearly"}


def subscription_id(asc: AppStoreConnect, product_id: str) -> str:
    for group in asc.get(f"/v1/apps/{asc.app_id}/subscriptionGroups")["data"]:
        for sub in asc.get(f"/v1/subscriptionGroups/{group['id']}/subscriptions")["data"]:
            if sub["attributes"]["productId"] == product_id:
                return sub["id"]
    raise SystemExit(f"no subscription {product_id}")


def offers_by_territory(asc: AppStoreConnect, sid: str) -> dict[str, dict]:
    result: dict[str, dict] = {}
    url = f"/v1/subscriptions/{sid}/introductoryOffers"
    params = {"include": "territory", "limit": "200"}
    page = asc.get(url, params)
    while True:
        for offer in page["data"]:
            territory = (offer["relationships"].get("territory", {}).get("data") or {}).get("id")
            if territory:
                result[territory] = offer["attributes"]
        nxt = page.get("links", {}).get("next")
        if not nxt:
            return result
        page = asc.get(nxt.replace("https://api.appstoreconnect.apple.com", ""))


def territories(asc: AppStoreConnect, sid: str) -> list[str]:
    sa = asc.get(f"/v1/subscriptions/{sid}/subscriptionAvailability")["data"]
    return [t["id"] for t in asc.get(f"/v1/subscriptionAvailabilities/{sa['id']}/availableTerritories", {"limit": "200"})["data"]]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--create", choices=sorted(SUBSCRIPTIONS))
    args = parser.parse_args()
    asc = AppStoreConnect.from_env()
    try:
        for name, product in SUBSCRIPTIONS.items():
            sid = subscription_id(asc, product)
            have = offers_by_territory(asc, sid)
            where = territories(asc, sid)
            if args.create == name:
                missing = [t for t in where if t not in have]
                for i, t in enumerate(missing, 1):
                    asc.send("POST", "/v1/subscriptionIntroductoryOffers", {"data": {
                        "type": "subscriptionIntroductoryOffers",
                        "attributes": {"duration": "ONE_WEEK", "offerMode": "FREE_TRIAL", "numberOfPeriods": 1},
                        "relationships": {"subscription": {"data": {"type": "subscriptions", "id": sid}},
                                          "territory": {"data": {"type": "territories", "id": t}}}}})
                    if i % 25 == 0 or i == len(missing):
                        print(f"{name}: added {i}/{len(missing)}", flush=True)
                have = offers_by_territory(asc, sid)
            free_week = sum(1 for a in have.values() if a.get("offerMode") == "FREE_TRIAL" and a.get("duration") == "ONE_WEEK")
            print(f"{name}: 7-day free trial in {free_week} of {len(where)} territories")
    except ApiError as e:
        print(f"App Store Connect API error: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
