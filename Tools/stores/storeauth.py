"""Shared auth and HTTP helpers for App Store Connect, Google Play and RevenueCat.

Keys come only from environment variables (docs/release/AGENT_STORE_ACCESS.md).
Nothing here prints, logs or writes a key or token anywhere except a private
temporary file that is deleted right after an `openssl` call.

Signing uses the `cryptography` package when it is installed, otherwise the
`openssl` command line tool (present on the Paperclip server and in Git Bash).
"""

from __future__ import annotations

import base64
import json
import os
import shutil
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

USER_AGENT = "roadprint-store-tools/1"
ASC_API = "https://api.appstoreconnect.apple.com"
PLAY_API = "https://androidpublisher.googleapis.com/androidpublisher/v3"
PLAY_SCOPE = "https://www.googleapis.com/auth/androidpublisher"
REVENUECAT_API = "https://api.revenuecat.com/v2"
DEFAULT_BUNDLE_ID = "com.rimasbac.roadprint"  # iOS / App Store Connect
DEFAULT_PLAY_PACKAGE = "com.roadprint.app"  # Google Play (fixed by the first upload)

# Values that must never reach output. Filled as secrets are read.
_SECRETS: set[str] = set()


class MissingConfig(Exception):
    """A required environment variable is not set."""


class ApiError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(f"HTTP {status}: {message}")
        self.status = status
        self.message = message


def redact(text: str) -> str:
    """Remove every known secret (and anything token-shaped we created) from text."""
    for value in sorted(_SECRETS, key=len, reverse=True):
        if value and len(value) >= 8:
            text = text.replace(value, "[redacted]")
    return text


def _remember(value: str) -> str:
    _SECRETS.add(value)
    return value


def env(name: str, *, secret: bool = False, required: bool = True, default: str | None = None) -> str | None:
    value = os.environ.get(name, "").strip()
    if not value:
        if required and default is None:
            raise MissingConfig(name)
        return default
    if secret:
        _remember(value)
    return value


def _file_or_text(value: str) -> str:
    """Env values may hold the file text itself or a path to the file."""
    if len(value) < 400 and not value.lstrip().startswith(("{", "-----")):
        path = Path(value).expanduser()
        if path.is_file():
            return _remember(path.read_text(encoding="utf-8"))
    return value


def _normalise_pem(pem: str) -> str:
    # A PEM pasted into a single-line secret field often arrives with literal "\n".
    if "\\n" in pem and "\n" not in pem.strip():
        pem = pem.replace("\\n", "\n")
    pem = pem.strip() + "\n"
    return _remember(pem)


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


# ---------------------------------------------------------------- signing


def der_to_raw_ecdsa(der: bytes, size: int = 32) -> bytes:
    """Convert an ASN.1 DER ECDSA signature (SEQUENCE{r, s}) to JOSE raw r||s."""
    if len(der) < 8 or der[0] != 0x30:
        raise ValueError("not a DER ECDSA signature")
    i = 2 if der[1] < 0x80 else 2 + (der[1] & 0x7F)
    parts = []
    for _ in range(2):
        if der[i] != 0x02:
            raise ValueError("bad DER integer")
        length = der[i + 1]
        value = der[i + 2 : i + 2 + length]
        i += 2 + length
        value = value.lstrip(b"\x00")
        if len(value) > size:
            raise ValueError("integer too long")
        parts.append(value.rjust(size, b"\x00"))
    return parts[0] + parts[1]


def raw_to_der_ecdsa(raw: bytes) -> bytes:
    """Inverse of der_to_raw_ecdsa (used by tests to verify with openssl)."""
    half = len(raw) // 2

    def integer(b: bytes) -> bytes:
        b = b.lstrip(b"\x00") or b"\x00"
        if b[0] & 0x80:
            b = b"\x00" + b
        return bytes([0x02, len(b)]) + b

    body = integer(raw[:half]) + integer(raw[half:])
    return bytes([0x30, len(body)]) + body


def _sign_with_cryptography(alg: str, pem: str, data: bytes) -> bytes | None:
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec, padding
        from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
    except ImportError:
        return None
    key = serialization.load_pem_private_key(pem.encode(), password=None)
    if alg == "ES256":
        der = key.sign(data, ec.ECDSA(hashes.SHA256()))
        r, s = decode_dss_signature(der)
        return r.to_bytes(32, "big") + s.to_bytes(32, "big")
    return key.sign(data, padding.PKCS1v15(), hashes.SHA256())


def _sign_with_openssl(alg: str, pem: str, data: bytes) -> bytes:
    openssl = shutil.which("openssl")
    if not openssl:
        raise RuntimeError("need the 'cryptography' Python package or the 'openssl' command to sign requests")
    fd, path = tempfile.mkstemp(prefix="rp-key-", suffix=".pem")
    try:
        os.chmod(path, 0o600)
        with os.fdopen(fd, "w", encoding="ascii") as f:
            f.write(pem)
        result = subprocess.run(
            [openssl, "dgst", "-sha256", "-sign", path],
            input=data,
            capture_output=True,
            check=False,
        )
    finally:
        try:
            os.remove(path)
        except OSError:
            pass
    if result.returncode != 0:
        # openssl's stderr names the problem (bad key format); it does not echo the key.
        raise RuntimeError("openssl could not sign: " + redact(result.stderr.decode(errors="replace").strip()[:200]))
    sig = result.stdout
    return der_to_raw_ecdsa(sig) if alg == "ES256" else sig


def sign(alg: str, pem: str, data: bytes, *, backend: str = "auto") -> bytes:
    if alg not in ("ES256", "RS256"):
        raise ValueError(alg)
    if backend in ("auto", "cryptography"):
        sig = _sign_with_cryptography(alg, pem, data)
        if sig is not None:
            return sig
        if backend == "cryptography":
            raise RuntimeError("cryptography is not installed")
    return _sign_with_openssl(alg, pem, data)


def make_jwt(alg: str, pem: str, header: dict, claims: dict, *, backend: str = "auto") -> str:
    header = {"alg": alg, "typ": "JWT", **header}
    signing_input = (
        b64url(json.dumps(header, separators=(",", ":")).encode())
        + "."
        + b64url(json.dumps(claims, separators=(",", ":")).encode())
    )
    signature = sign(alg, pem, signing_input.encode("ascii"), backend=backend)
    return _remember(signing_input + "." + b64url(signature))


# ---------------------------------------------------------------- HTTP


def http(method: str, url: str, *, token: str | None = None, body: dict | None = None,
         form: dict | None = None, timeout: int = 30) -> dict:
    headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    data = None
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    elif form is not None:
        data = urllib.parse.urlencode(form).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    request = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
    except urllib.error.HTTPError as error:
        raise ApiError(error.code, _error_message(error.read())) from None
    except urllib.error.URLError as error:
        raise ApiError(0, f"network error: {error.reason}") from None
    return json.loads(raw) if raw else {}


def _error_message(raw: bytes) -> str:
    try:
        payload = json.loads(raw)
    except ValueError:
        return redact(raw.decode(errors="replace").strip()[:300])
    parts = []
    if isinstance(payload, dict):
        err = payload.get("error")
        if isinstance(err, dict):  # Google
            parts.append(str(err.get("message", "")))
        elif isinstance(err, str):  # OAuth token endpoint
            parts.append(err + ": " + str(payload.get("error_description", "")))
        for e in payload.get("errors", []) or []:  # Apple
            if isinstance(e, dict):
                parts.append(f"{e.get('title', '')} {e.get('detail', '')}".strip())
        if "message" in payload and not parts:  # RevenueCat
            parts.append(str(payload["message"]))
    text = "; ".join(p for p in parts if p) or json.dumps(payload)[:300]
    return redact(text[:300])


# ---------------------------------------------------------------- per service


@dataclass
class AppStoreConnect:
    key_id: str
    issuer_id: str
    pem: str
    app_id: str | None
    bundle_id: str

    @classmethod
    def from_env(cls) -> "AppStoreConnect":
        return cls(
            key_id=env("ASC_KEY_ID"),
            issuer_id=env("ASC_ISSUER_ID"),
            pem=_normalise_pem(_file_or_text(env("ASC_KEY_P8", secret=True))),
            app_id=env("ASC_APP_ID", required=False),
            bundle_id=env("ASC_BUNDLE_ID", required=False, default=DEFAULT_BUNDLE_ID),
        )

    def token(self) -> str:
        now = int(time.time())
        return make_jwt(
            "ES256",
            self.pem,
            {"kid": self.key_id},
            {"iss": self.issuer_id, "iat": now, "exp": now + 15 * 60, "aud": "appstoreconnect-v1"},
        )

    def get(self, path: str, params: dict | None = None) -> dict:
        query = ("?" + urllib.parse.urlencode(params)) if params else ""
        return http("GET", ASC_API + path + query, token=self.token())

    def send(self, method: str, path: str, body: dict | None = None) -> dict:
        """POST / PATCH / DELETE. Callers ask the board first for prices, releases and deletions."""
        return http(method, ASC_API + path, token=self.token(), body=body)


@dataclass
class GooglePlay:
    client_email: str
    pem: str
    token_uri: str
    package_name: str
    _token: str | None = None

    @classmethod
    def from_env(cls) -> "GooglePlay":
        raw = _file_or_text(env("PLAY_SERVICE_ACCOUNT_JSON", secret=True))
        try:
            info = json.loads(raw)
        except ValueError:
            raise MissingConfig("PLAY_SERVICE_ACCOUNT_JSON (not valid JSON or a path to the .json file)") from None
        if info.get("type") != "service_account" or "private_key" not in info:
            raise MissingConfig("PLAY_SERVICE_ACCOUNT_JSON (not a service account key file)")
        return cls(
            client_email=info["client_email"],
            pem=_normalise_pem(info["private_key"]),
            token_uri=info.get("token_uri", "https://oauth2.googleapis.com/token"),
            package_name=env("PLAY_PACKAGE_NAME", required=False, default=DEFAULT_PLAY_PACKAGE),
        )

    def token(self) -> str:
        if self._token is None:
            now = int(time.time())
            assertion = make_jwt(
                "RS256",
                self.pem,
                {},
                {"iss": self.client_email, "scope": PLAY_SCOPE, "aud": self.token_uri, "iat": now, "exp": now + 3600},
            )
            response = http(
                "POST",
                self.token_uri,
                form={"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": assertion},
            )
            self._token = _remember(response["access_token"])
        return self._token

    def get(self, path: str, params: dict | None = None) -> dict:
        query = ("?" + urllib.parse.urlencode(params)) if params else ""
        return http("GET", PLAY_API + path + query, token=self.token())


@dataclass
class RevenueCat:
    api_key: str
    project_id: str | None

    @classmethod
    def from_env(cls) -> "RevenueCat":
        return cls(
            api_key=env("REVENUECAT_API_KEY", secret=True),
            project_id=env("REVENUECAT_PROJECT_ID", required=False),
        )

    def get(self, path: str, params: dict | None = None) -> dict:
        query = ("?" + urllib.parse.urlencode(params)) if params else ""
        return http("GET", REVENUECAT_API + path + query, token=self.api_key)

    def send(self, method: str, path: str, body: dict | None = None) -> dict:
        """POST / DELETE. Callers ask the board first for grants, refunds and deletions."""
        return http(method, REVENUECAT_API + path, token=self.api_key, body=body)

    def list_all(self, path: str, params: dict | None = None, limit: int = 500) -> list[dict]:
        items: list[dict] = []
        page = self.get(path, params)
        while True:
            items.extend(page.get("items", []))
            nxt = page.get("next_page")
            if not nxt or len(items) >= limit:
                return items
            # next_page is a path starting with /v2/...
            page = http("GET", "https://api.revenuecat.com" + nxt, token=self.api_key)
