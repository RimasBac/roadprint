#!/usr/bin/env python3
"""Add RoadPrint's Android app to RevenueCat (docs/release/RELEASE_SETUP.md B5).

    python3 Tools/stores/revenuecat_android.py            # show what exists (read-only)
    python3 Tools/stores/revenuecat_android.py --create   # create what is missing, then show

Creates the Play Store app (com.roadprint.app), its products pro:monthly and pro:yearly (Play subscription `pro`,
base plans `monthly` and `yearly`), attaches both to the entitlement `pro`, and adds them to the current
offering's $rc_monthly and $rc_annual packages next to the App Store products. Nothing is changed or deleted.
Service credentials (the Google service account JSON) are uploaded by the board in the dashboard.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import ApiError, RevenueCat  # noqa: E402

PACKAGE_NAME = "com.roadprint.app"
APP_NAME = "RoadPrint (Play Store)"
PRODUCTS = {"pro:monthly": ("$rc_monthly", "Pro Monthly"), "pro:yearly": ("$rc_annual", "Pro Yearly")}


def run(rc: RevenueCat, create: bool) -> None:
    pid = rc.project_id
    apps = rc.list_all(f"/projects/{pid}/apps")
    app = next((a for a in apps if a.get("type") == "play_store"), None)
    if app is None and create:
        app = rc.send("POST", f"/projects/{pid}/apps",
                      {"name": APP_NAME, "type": "play_store", "play_store": {"package_name": PACKAGE_NAME}})
        print(f"created app {app['id']} ({APP_NAME})")
    if app is None:
        print("Play Store app: not created")
        return
    print(f"Play Store app: {app['id']} {app.get('name')}")

    products = {p["store_identifier"]: p for p in rc.list_all(f"/projects/{pid}/products")
                if p.get("app_id") == app["id"]}
    for ident, (_, name) in PRODUCTS.items():
        if ident not in products and create:
            products[ident] = rc.send("POST", f"/projects/{pid}/products",
                                      {"store_identifier": ident, "app_id": app["id"], "type": "subscription",
                                       "display_name": name})
            print(f"created product {ident}")
        print(f"product {ident}: {'id ' + products[ident]['id'] if ident in products else 'missing'}")

    pro = next(e for e in rc.list_all(f"/projects/{pid}/entitlements") if e.get("lookup_key") == "pro")
    attached = {p["id"] for p in rc.list_all(f"/projects/{pid}/entitlements/{pro['id']}/products")}
    missing = [products[i]["id"] for i in PRODUCTS if i in products and products[i]["id"] not in attached]
    if missing and create:
        rc.send("POST", f"/projects/{pid}/entitlements/{pro['id']}/actions/attach_products", {"product_ids": missing})
        print(f"attached {len(missing)} product(s) to entitlement pro")
        attached |= set(missing)
    print(f"entitlement pro: {sum(products[i]['id'] in attached for i in PRODUCTS if i in products)}/2 Android products")

    offering = next(o for o in rc.list_all(f"/projects/{pid}/offerings") if o.get("is_current"))
    packages = {p["lookup_key"]: p for p in rc.list_all(f"/projects/{pid}/offerings/{offering['id']}/packages")}
    for ident, (package_key, _) in PRODUCTS.items():
        package = packages.get(package_key)
        if package is None or ident not in products:
            print(f"package {package_key}: missing in offering {offering.get('lookup_key')}")
            continue
        in_package = {p["product"]["id"] if isinstance(p.get("product"), dict) else p.get("product_id")
                      for p in rc.list_all(f"/projects/{pid}/packages/{package['id']}/products")}
        if products[ident]["id"] not in in_package and create:
            rc.send("POST", f"/projects/{pid}/packages/{package['id']}/actions/attach_products",
                    {"products": [{"product_id": products[ident]["id"], "eligibility_criteria": "all"}]})
            print(f"added {ident} to package {package_key}")
            in_package.add(products[ident]["id"])
        print(f"package {package_key}: {'has' if products[ident]['id'] in in_package else 'lacks'} {ident}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--create", action="store_true")
    args = parser.parse_args()
    rc = RevenueCat.from_env()
    if not rc.project_id:
        print("REVENUECAT_PROJECT_ID is not set")
        return 1
    try:
        run(rc, args.create)
    except ApiError as e:
        print(f"RevenueCat API error: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
