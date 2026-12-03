#!/usr/bin/env python3
"""Read-only check that agents can reach App Store Connect, Google Play and RevenueCat.

Usage:
    python3 Tools/stores/check.py                 # all three
    python3 Tools/stores/check.py --only google   # apple | google | revenuecat

Keys come from env vars (docs/release/AGENT_STORE_ACCESS.md). The script only
reads: it never creates, edits or deletes anything, and never prints a key or
token. Exit code 1 if any service FAILs; SKIP (not configured) and WARN don't fail.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from storeauth import (  # noqa: E402
    ApiError,
    AppStoreConnect,
    GooglePlay,
    MissingConfig,
    RevenueCat,
    redact,
)


class Result:
    def __init__(self, name: str):
        self.name = name
        self.status = "OK"
        self.lines: list[str] = []

    def note(self, text: str) -> None:
        self.lines.append(text)

    def warn(self, text: str) -> None:
        if self.status == "OK":
            self.status = "WARN"
        self.lines.append("! " + text)

    def fail(self, text: str) -> None:
        self.status = "FAIL"
        self.lines.append("✗ " + text)

    def skip(self, text: str) -> None:
        self.status = "SKIP"
        self.lines.append(text)

    def render(self) -> str:
        out = [f"{self.status:<4}  {self.name}"]
        out += [f"      {redact(line)}" for line in self.lines]
        return "\n".join(out)


# ---------------------------------------------------------------- Apple


def check_apple() -> Result:
    r = Result("App Store Connect")
    try:
        asc = AppStoreConnect.from_env()
    except MissingConfig as missing:
        r.skip(f"not configured: {missing} is not set")
        return r

    try:
        if asc.app_id:
            app = asc.get(f"/v1/apps/{asc.app_id}", {"fields[apps]": "name,bundleId"})["data"]
        else:
            found = asc.get("/v1/apps", {"filter[bundleId]": asc.bundle_id, "fields[apps]": "name,bundleId"})["data"]
            if not found:
                r.fail(f"key works, but no app with bundle ID {asc.bundle_id} is visible to it")
                return r
            app = found[0]
            r.warn(f"ASC_APP_ID is not set; RoadPrint's Apple ID is {app['id']} (set ASC_APP_ID to it)")
    except ApiError as e:
        if e.status == 401:
            r.fail(f"key rejected ({e.message}). Check ASC_KEY_ID, ASC_ISSUER_ID and that the .p8 matches the key ID")
        elif e.status == 403:
            r.fail(f"key works but lacks access ({e.message}). Give the key the App Manager role")
        else:
            r.fail(str(e))
        return r
    except Exception as e:  # signing problems: bad PEM, no openssl
        r.fail(f"could not sign the request: {e}")
        return r

    attrs = app["attributes"]
    r.note(f"app: {attrs.get('name')} ({attrs.get('bundleId')}, Apple ID {app['id']})")

    try:
        groups = asc.get(
            f"/v1/apps/{app['id']}/subscriptionGroups",
            {"include": "subscriptions", "fields[subscriptions]": "productId,state,name", "limit": "20"},
        )
        subs = [i for i in groups.get("included", []) if i.get("type") == "subscriptions"]
        if not groups.get("data"):
            r.warn("no subscription group yet")
        for s in subs:
            a = s["attributes"]
            r.note(f"subscription: {a.get('productId')}  {a.get('state')}")
    except ApiError as e:
        r.warn(f"could not list subscriptions: {e}")
    return r


# ---------------------------------------------------------------- Google


def check_google() -> Result:
    r = Result("Google Play")
    try:
        play = GooglePlay.from_env()
    except MissingConfig as missing:
        r.skip(f"not configured: {missing} is not set")
        return r

    r.note(f"service account: {play.client_email}")
    try:
        play.token()
    except ApiError as e:
        r.fail(f"Google rejected the key ({e.message}). The key may be deleted or the JSON incomplete")
        return r
    except Exception as e:
        r.fail(f"could not sign the request: {e}")
        return r
    r.note("key valid: Google issued an access token")

    try:
        subs = play.get(f"/applications/{play.package_name}/subscriptions").get("subscriptions", [])
    except ApiError as e:
        text = e.message.lower()
        if e.status == 404 or "not found" in text:
            r.warn(f"app {play.package_name} not found in Play yet: create the app and upload the first AAB by hand")
        elif e.status == 403:
            r.fail(
                f"no permission for {play.package_name} ({e.message}). Invite the service account in Play Console → "
                "Users and permissions; new permissions can take up to ~36 h"
            )
        else:
            r.fail(str(e))
        return r

    r.note(f"app: {play.package_name}")
    if not subs:
        r.warn("no subscriptions yet (expected: product 'pro' with base plans 'monthly' and 'yearly')")
    for s in subs:
        plans = ", ".join(f"{b.get('basePlanId')} {b.get('state', '')}".strip() for b in s.get("basePlans", []))
        r.note(f"subscription: {s.get('productId')}  [{plans or 'no base plans'}]")
    return r


# ---------------------------------------------------------------- RevenueCat


def check_revenuecat() -> Result:
    r = Result("RevenueCat")
    try:
        rc = RevenueCat.from_env()
    except MissingConfig as missing:
        r.skip(f"not configured: {missing} is not set")
        return r

    try:
        if not rc.project_id:
            projects = rc.list_all("/projects")
            if len(projects) == 1:
                rc.project_id = projects[0]["id"]
                r.warn(f"REVENUECAT_PROJECT_ID is not set; the key's project is {rc.project_id} (set it)")
            else:
                r.fail("REVENUECAT_PROJECT_ID is not set. Projects this key sees: "
                       + ", ".join(f"{p['id']} ({p.get('name')})" for p in projects))
                return r
        apps = rc.list_all(f"/projects/{rc.project_id}/apps")
    except ApiError as e:
        if e.status in (401, 403):
            r.fail(f"key rejected ({e.message}). It must be an API v2 secret key (sk_) for this project")
        else:
            r.fail(str(e))
        return r

    r.note(f"project: {rc.project_id}")
    app_types = {a["id"]: a.get("type", "?") for a in apps}
    for a in apps:
        r.note(f"app: {a.get('name')}  ({a.get('type')})")
    if "play_store" not in app_types.values():
        r.warn("no Play Store app in RevenueCat yet")

    try:
        entitlements = rc.list_all(f"/projects/{rc.project_id}/entitlements")
        pro = next((e for e in entitlements if e.get("lookup_key") == "pro"), None)
        if not pro:
            r.fail("entitlement 'pro' not found")
        else:
            products = rc.list_all(f"/projects/{rc.project_id}/entitlements/{pro['id']}/products")
            if not products:
                r.fail("entitlement 'pro' has no products: buyers would pay and stay Free")
            for p in products:
                r.note(f"pro ← {p.get('store_identifier')}  ({app_types.get(p.get('app_id'), '?')})")
            if not any(app_types.get(p.get("app_id")) == "app_store" for p in products):
                r.warn("no App Store product attached to 'pro'")

        offerings = rc.list_all(f"/projects/{rc.project_id}/offerings")
        current = next((o for o in offerings if o.get("is_current")), None)
        if not current:
            r.fail("no current offering: the app would show no prices")
        else:
            packages = rc.list_all(f"/projects/{rc.project_id}/offerings/{current['id']}/packages")
            keys = ", ".join(p.get("lookup_key", "?") for p in packages) or "none"
            r.note(f"current offering: {current.get('lookup_key')}  [packages: {keys}]")
    except ApiError as e:
        if e.status == 403:
            r.warn(f"key can't read project configuration ({e.message}); give it Project configuration: Read")
        else:
            r.fail(str(e))
    return r


CHECKS = {"apple": check_apple, "google": check_google, "revenuecat": check_revenuecat}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--only", choices=sorted(CHECKS), action="append")
    args = parser.parse_args(argv)
    names = args.only or list(CHECKS)
    results = [CHECKS[n]() for n in names]
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    print("\n\n".join(r.render() for r in results))
    return 1 if any(r.status == "FAIL" for r in results) else 0


if __name__ == "__main__":
    sys.exit(main())
