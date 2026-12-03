"""Offline tests for Tools/stores. No network: HTTP is replaced by fakes.

Run: python3 -m unittest discover -s Tools/stores -p 'test_*.py'
Needs the `openssl` command (keys are generated with it); the `cryptography`
backend is also tested when that package is installed.
"""

from __future__ import annotations

import base64
import contextlib
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import check  # noqa: E402
import storeauth  # noqa: E402

OPENSSL = shutil.which("openssl")
try:
    import cryptography  # noqa: F401

    HAVE_CRYPTOGRAPHY = True
except ImportError:
    HAVE_CRYPTOGRAPHY = False

ENV_KEYS = [
    "ASC_KEY_ID", "ASC_ISSUER_ID", "ASC_KEY_P8", "ASC_APP_ID", "ASC_BUNDLE_ID",
    "PLAY_SERVICE_ACCOUNT_JSON", "PLAY_PACKAGE_NAME", "REVENUECAT_API_KEY", "REVENUECAT_PROJECT_ID",
]


def b64url_decode(s: str) -> bytes:
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


@unittest.skipUnless(OPENSSL, "openssl not installed")
class KeysMixin:
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp()
        cls.ec_key = Path(cls.tmp, "ec.pem")
        cls.rsa_key = Path(cls.tmp, "rsa.pem")
        subprocess.run([OPENSSL, "genpkey", "-algorithm", "EC", "-pkeyopt", "ec_paramgen_curve:P-256",
                        "-out", str(cls.ec_key)], check=True, capture_output=True)
        subprocess.run([OPENSSL, "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048",
                        "-out", str(cls.rsa_key)], check=True, capture_output=True)
        for key in (cls.ec_key, cls.rsa_key):
            pub = key.with_suffix(".pub")
            subprocess.run([OPENSSL, "pkey", "-in", str(key), "-pubout", "-out", str(pub)],
                           check=True, capture_output=True)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def verify(self, pub: Path, data: bytes, sig: bytes) -> bool:
        sig_file = Path(self.tmp, "sig.bin")
        sig_file.write_bytes(sig)
        result = subprocess.run([OPENSSL, "dgst", "-sha256", "-verify", str(pub), "-signature", str(sig_file)],
                                input=data, capture_output=True)
        return result.returncode == 0


class SigningTests(KeysMixin, unittest.TestCase):
    def backends(self):
        return ["openssl"] + (["cryptography"] if HAVE_CRYPTOGRAPHY else [])

    def test_es256_both_backends_verify(self):
        pem = self.ec_key.read_text()
        for backend in self.backends():
            with self.subTest(backend=backend):
                sig = storeauth.sign("ES256", pem, b"hello", backend=backend)
                self.assertEqual(len(sig), 64)  # JOSE raw r||s
                self.assertTrue(self.verify(self.ec_key.with_suffix(".pub"), b"hello",
                                            storeauth.raw_to_der_ecdsa(sig)))

    def test_rs256_both_backends_verify(self):
        pem = self.rsa_key.read_text()
        for backend in self.backends():
            with self.subTest(backend=backend):
                sig = storeauth.sign("RS256", pem, b"hello", backend=backend)
                self.assertTrue(self.verify(self.rsa_key.with_suffix(".pub"), b"hello", sig))

    def test_jwt_shape(self):
        token = storeauth.make_jwt("ES256", self.ec_key.read_text(), {"kid": "ABC"}, {"aud": "x"},
                                   backend="openssl")
        header, claims, sig = token.split(".")
        self.assertEqual(json.loads(b64url_decode(header)), {"alg": "ES256", "typ": "JWT", "kid": "ABC"})
        self.assertEqual(json.loads(b64url_decode(claims)), {"aud": "x"})
        self.assertEqual(len(b64url_decode(sig)), 64)

    def test_der_raw_round_trip_with_short_integers(self):
        raw = b"\x00" * 31 + b"\x01" + b"\x80" + b"\x11" * 31
        self.assertEqual(storeauth.der_to_raw_ecdsa(storeauth.raw_to_der_ecdsa(raw)), raw)

    def test_escaped_newlines_in_pem_are_restored(self):
        pem = self.ec_key.read_text()
        flattened = pem.strip().replace("\n", "\\n")
        self.assertEqual(storeauth._normalise_pem(flattened), pem.strip() + "\n")


class RedactionTests(unittest.TestCase):
    def test_known_secrets_are_removed(self):
        storeauth._SECRETS.add("sk_supersecretvalue123")
        self.assertEqual(storeauth.redact("bad key sk_supersecretvalue123!"), "bad key [redacted]!")

    def test_error_message_is_redacted(self):
        storeauth._SECRETS.add("ya29.token-value-xyz")
        body = json.dumps({"error": {"message": "echo ya29.token-value-xyz"}}).encode()
        self.assertNotIn("ya29", storeauth._error_message(body))


class FakeHttp:
    """Routes (method, url-prefix) → response dict or ApiError."""

    def __init__(self, routes):
        self.routes = routes
        self.calls = []

    def __call__(self, method, url, **kwargs):
        self.calls.append((method, url))
        for (m, prefix), response in self.routes:
            if m == method and url.startswith(prefix):
                if isinstance(response, Exception):
                    raise response
                return response
        raise AssertionError(f"unexpected request {method} {url}")


class CheckTests(KeysMixin, unittest.TestCase):
    def setUp(self):
        self.env = mock.patch.dict(os.environ, {k: "" for k in ENV_KEYS})
        self.env.start()
        self.addCleanup(self.env.stop)

    def run_check(self, fn, routes):
        fake = FakeHttp(routes)
        with mock.patch.object(storeauth, "http", fake):
            return fn(), fake

    def set_apple(self, app_id="123"):
        os.environ.update({"ASC_KEY_ID": "KEYID12345", "ASC_ISSUER_ID": "issuer",
                           "ASC_KEY_P8": str(self.ec_key), "ASC_APP_ID": app_id})

    def set_google(self):
        info = {"type": "service_account", "client_email": "agent@x.iam.gserviceaccount.com",
                "private_key": self.rsa_key.read_text(), "token_uri": "https://oauth2.googleapis.com/token"}
        os.environ["PLAY_SERVICE_ACCOUNT_JSON"] = json.dumps(info)

    def test_unconfigured_services_skip_and_exit_zero(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = check.main([])
        self.assertEqual(code, 0)
        self.assertEqual(out.getvalue().count("SKIP"), 3)

    def test_apple_ok_lists_subscriptions(self):
        self.set_apple()
        api = storeauth.ASC_API
        r, fake = self.run_check(check.check_apple, [
            (("GET", f"{api}/v1/apps/123/subscriptionGroups"), {"data": [{"id": "g"}], "included": [
                {"type": "subscriptions", "attributes": {"productId": "com.rimasbac.roadprint.pro.yearly",
                                                         "state": "READY_TO_SUBMIT"}}]}),
            (("GET", f"{api}/v1/apps/123"), {"data": {"id": "123", "attributes": {
                "name": "RoadPrint", "bundleId": "com.rimasbac.roadprint"}}}),
        ])
        self.assertEqual(r.status, "OK", r.render())
        self.assertIn("pro.yearly  READY_TO_SUBMIT", r.render())
        self.assertTrue(all(m == "GET" for m, _ in fake.calls))

    def test_apple_401_fails_with_hint(self):
        self.set_apple()
        r, _ = self.run_check(check.check_apple, [
            (("GET", storeauth.ASC_API), storeauth.ApiError(401, "NOT_AUTHORIZED")),
        ])
        self.assertEqual(r.status, "FAIL")
        self.assertIn("ASC_KEY_ID", r.render())

    def test_apple_finds_app_id_when_missing(self):
        self.set_apple(app_id="")
        api = storeauth.ASC_API
        r, _ = self.run_check(check.check_apple, [
            (("GET", f"{api}/v1/apps?"), {"data": [{"id": "999", "attributes": {
                "name": "RoadPrint", "bundleId": "com.rimasbac.roadprint"}}]}),
            (("GET", f"{api}/v1/apps/999/subscriptionGroups"), {"data": [], "included": []}),
        ])
        self.assertEqual(r.status, "WARN")
        self.assertIn("Apple ID is 999", r.render())

    def test_google_app_missing_is_a_warning(self):
        self.set_google()
        r, _ = self.run_check(check.check_google, [
            (("POST", "https://oauth2.googleapis.com/token"), {"access_token": "ya29.fake-access-token"}),
            (("GET", storeauth.PLAY_API), storeauth.ApiError(404, "Package not found: com.roadprint.app.")),
        ])
        self.assertEqual(r.status, "WARN", r.render())
        self.assertIn("upload the first AAB", r.render())
        self.assertNotIn("ya29", r.render())

    def test_google_permission_missing_fails(self):
        self.set_google()
        r, _ = self.run_check(check.check_google, [
            (("POST", "https://oauth2.googleapis.com/token"), {"access_token": "ya29.fake-access-token"}),
            (("GET", storeauth.PLAY_API), storeauth.ApiError(403, "The caller does not have permission")),
        ])
        self.assertEqual(r.status, "FAIL")
        self.assertIn("Users and permissions", r.render())

    def test_google_lists_base_plans(self):
        self.set_google()
        r, _ = self.run_check(check.check_google, [
            (("POST", "https://oauth2.googleapis.com/token"), {"access_token": "ya29.fake-access-token"}),
            (("GET", storeauth.PLAY_API), {"subscriptions": [{"productId": "pro", "basePlans": [
                {"basePlanId": "monthly", "state": "ACTIVE"}, {"basePlanId": "yearly", "state": "ACTIVE"}]}]}),
        ])
        self.assertEqual(r.status, "OK", r.render())
        self.assertIn("pro  [monthly ACTIVE, yearly ACTIVE]", r.render())

    def revenuecat_routes(self, pro_products):
        base = f"{storeauth.REVENUECAT_API}/projects/proj1"
        return [
            (("GET", f"{base}/apps"), {"items": [{"id": "a1", "name": "RoadPrint", "type": "app_store"}]}),
            (("GET", f"{base}/entitlements/e1/products"), {"items": pro_products}),
            (("GET", f"{base}/entitlements"), {"items": [{"id": "e1", "lookup_key": "pro"}]}),
            (("GET", f"{base}/offerings/o1/packages"), {"items": [{"lookup_key": "$rc_monthly"},
                                                                 {"lookup_key": "$rc_annual"}]}),
            (("GET", f"{base}/offerings"), {"items": [{"id": "o1", "lookup_key": "defaults", "is_current": True}]}),
        ]

    def test_revenuecat_pro_without_products_fails(self):
        os.environ.update({"REVENUECAT_API_KEY": "sk_test_key_value", "REVENUECAT_PROJECT_ID": "proj1"})
        r, _ = self.run_check(check.check_revenuecat, self.revenuecat_routes([]))
        self.assertEqual(r.status, "FAIL")
        self.assertIn("pay and stay Free", r.render())

    def test_revenuecat_ok_shows_offering(self):
        os.environ.update({"REVENUECAT_API_KEY": "sk_test_key_value", "REVENUECAT_PROJECT_ID": "proj1"})
        r, _ = self.run_check(check.check_revenuecat, self.revenuecat_routes(
            [{"store_identifier": "com.rimasbac.roadprint.pro.yearly", "app_id": "a1"}]))
        # WARN only because there's no Play Store app yet.
        self.assertEqual(r.status, "WARN", r.render())
        self.assertIn("current offering: defaults  [packages: $rc_monthly, $rc_annual]", r.render())
        self.assertNotIn("sk_test_key_value", r.render())


if __name__ == "__main__":
    unittest.main()
