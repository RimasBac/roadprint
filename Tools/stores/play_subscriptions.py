#!/usr/bin/env python3
"""Create or check RoadPrint's Google Play subscription (docs/release/RELEASE_SETUP.md C8).

    python3 Tools/stores/play_subscriptions.py            # show what exists (read-only)
    python3 Tools/stores/play_subscriptions.py --create   # create what is missing, then show

The subscription is product `pro` with base plans `monthly` (P1M, USD 4.99) and `yearly` (P1Y, USD 39.99),
each priced in every Play region from Google's conversion of the USD price (plan §8, Q15), and a 7-day free
trial offer on both plans for new subscribers (board, 2026-12-04). Existing products, plans and offers are never changed or deleted:
prices are a board decision, so a change goes through Play Console or a new, reviewed run.
"""
from __future__ import annotations

import argparse
import sys
import urllib.parse
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import PLAY_API, ApiError, GooglePlay, http  # noqa: E402

PRODUCT = "pro"
PLANS = {"monthly": ("P1M", 4, 990_000_000), "yearly": ("P1Y", 39, 990_000_000)}
TRIAL_PLANS, TRIAL_OFFER = ("yearly", "monthly"), "free-trial-7d"
LISTING = {
    "languageCode": "en-US",
    "title": "RoadPrint Pro",
    "description": "All-time map with filters and video trip cards.",
    "benefits": ["Your map, all time", "Filter by year, place and road", "Video trip cards", "The Terrain card in 3D"],
}


class Play:
    def __init__(self) -> None:
        self.gp = GooglePlay.from_env()
        self.base = f"{PLAY_API}/applications/{self.gp.package_name}"

    def call(self, method: str, path: str, body: dict | None = None, **query) -> dict:
        q = ("?" + urllib.parse.urlencode(query)) if query else ""
        return http(method, self.base + path + q, token=self.gp.token(), body=body)


def money(units: int, nanos: int, currency: str = "USD") -> dict:
    return {"currencyCode": currency, "units": str(units), "nanos": nanos}


def convert(play: Play, units: int, nanos: int) -> dict:
    return play.call("POST", "/pricing:convertRegionPrices", {"price": money(units, nanos)})


def show(play: Play) -> dict | None:
    try:
        sub = play.call("GET", f"/subscriptions/{PRODUCT}")
    except ApiError as e:
        if e.status == 404:
            print(f"subscription {PRODUCT}: not created")
            return None
        raise
    print(f"subscription {PRODUCT}: {sub.get('listings', [{}])[0].get('title')}")
    for bp in sub.get("basePlans", []):
        usd = next((r["price"] for r in bp.get("regionalConfigs", []) if r["regionCode"] == "US"), None)
        price = f"{usd['units']}.{int(usd.get('nanos', 0)) // 10_000_000:02d} {usd['currencyCode']}" if usd else "?"
        print(f"  base plan {bp['basePlanId']}: {bp.get('state')}, US {price}, {len(bp.get('regionalConfigs', []))} regions")
    for plan in TRIAL_PLANS:
        try:
            offers = play.call("GET", f"/subscriptions/{PRODUCT}/basePlans/{plan}/offers").get("subscriptionOffers", [])
            for o in offers:
                print(f"  offer {o['offerId']} on {plan}: {o.get('state')}, phases {[p.get('duration') for p in o.get('phases', [])]}")
            if not offers:
                print(f"  offers on {plan}: none")
        except ApiError as e:
            print(f"  offers on {plan}: {e}")
    return sub


def create(play: Play) -> None:
    sub = show(play)
    if sub is None:
        base_plans, version = [], None
        for plan_id, (period, units, nanos) in PLANS.items():
            conv = convert(play, units, nanos)
            version = conv.get("regionVersion", {}).get("version", version)
            regional = [{"regionCode": code, "price": r["price"], "newSubscriberAvailability": True}
                        for code, r in sorted(conv.get("convertedRegionPrices", {}).items())]
            other = conv.get("convertedOtherRegionsPrice", {})
            plan = {
                "basePlanId": plan_id,
                "autoRenewingBasePlanType": {"billingPeriodDuration": period},
                "regionalConfigs": regional,
            }
            if other:
                plan["otherRegionsConfig"] = {"usdPrice": other["usdPrice"], "eurPrice": other["eurPrice"],
                                              "newSubscriberAvailability": True}
            base_plans.append(plan)
            print(f"{plan_id}: {len(regional)} regions priced from USD {units}.{nanos // 10_000_000:02d}")
        play.call("POST", "/subscriptions", {
            "packageName": play.gp.package_name, "productId": PRODUCT, "listings": [LISTING], "basePlans": base_plans,
        }, productId=PRODUCT, **{"regionsVersion.version": version})
        print(f"created subscription {PRODUCT} (regions version {version})")
        sub = play.call("GET", f"/subscriptions/{PRODUCT}")
    for bp in sub.get("basePlans", []):
        if bp.get("state") != "ACTIVE":
            play.call("POST", f"/subscriptions/{PRODUCT}/basePlans/{bp['basePlanId']}:activate",
                      {"packageName": play.gp.package_name, "productId": PRODUCT, "basePlanId": bp["basePlanId"]})
            print(f"activated base plan {bp['basePlanId']}")
    for plan in TRIAL_PLANS:
        add_trial(play, sub, plan)
    print("---")
    show(play)


def add_trial(play: Play, sub: dict, plan: str) -> None:
    offers = play.call("GET", f"/subscriptions/{PRODUCT}/basePlans/{plan}/offers").get("subscriptionOffers", [])
    offer = next((o for o in offers if o["offerId"] == TRIAL_OFFER), None)
    if offer is None:
        regions = [r["regionCode"] for bp in sub["basePlans"] if bp["basePlanId"] == plan for r in bp["regionalConfigs"]]
        version = convert(play, *PLANS[plan][1:]).get("regionVersion", {}).get("version")
        offer = play.call("POST", f"/subscriptions/{PRODUCT}/basePlans/{plan}/offers", {
            "packageName": play.gp.package_name, "productId": PRODUCT, "basePlanId": plan, "offerId": TRIAL_OFFER,
            "phases": [{"recurrenceCount": 1, "duration": "P1W",
                        "regionalConfigs": [{"regionCode": c, "free": {}} for c in regions],
                        "otherRegionsConfig": {"free": {}}}],
            # Play's "new customer acquisition": only drivers who never had this subscription.
            "targeting": {"acquisitionRule": {"scope": {"thisSubscription": {}}}},
            "regionalConfigs": [{"regionCode": c, "newSubscriberAvailability": True} for c in regions],
            "otherRegionsConfig": {"otherRegionsNewSubscriberAvailability": True},
        }, offerId=TRIAL_OFFER, **{"regionsVersion.version": version})
        print(f"created offer {TRIAL_OFFER} on {plan}")
    if offer.get("state") != "ACTIVE":
        play.call("POST", f"/subscriptions/{PRODUCT}/basePlans/{plan}/offers/{TRIAL_OFFER}:activate",
                  {"packageName": play.gp.package_name, "productId": PRODUCT, "basePlanId": plan, "offerId": TRIAL_OFFER})
        print(f"activated offer {TRIAL_OFFER} on {plan}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--create", action="store_true", help="create what is missing (never changes existing items)")
    args = parser.parse_args()
    play = Play()
    try:
        create(play) if args.create else show(play)
    except ApiError as e:
        print(f"Play API error: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
