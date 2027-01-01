#!/usr/bin/env python3
"""Prints the newest versionCode on Google Play's production track, or nothing if there isn't one.

Play is the only record of what's in production: a version can be released there by hand. This
lists the track's releases, which is read-only. It opens no Play edit, so it can't disturb an
upload. A version counts from the start of its rollout.

Needs PLAY_SERVICE_ACCOUNT_JSON and `openssl`. Standard library only.
"""

import base64
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Optional

PACKAGE = "app.clothescast"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
RELEASES = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}/tracks/production/releases"


def base64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def signed_claim(account: dict, now: int) -> str:
    """The JWT that Google exchanges for an access token, signed with the service account's key."""
    claims = {
        "iss": account["client_email"],
        "scope": SCOPE,
        "aud": account["token_uri"],
        "iat": now,
        "exp": now + 600,
    }
    unsigned = ".".join(base64url(json.dumps(part).encode()) for part in ({"alg": "RS256", "typ": "JWT"}, claims))
    with tempfile.NamedTemporaryFile("w", suffix=".pem") as key:  # Readable only by this user.
        key.write(account["private_key"])
        key.flush()
        signing = subprocess.run(
            ["openssl", "dgst", "-sha256", "-sign", key.name], input=unsigned.encode(), capture_output=True
        )
    if signing.returncode != 0:
        sys.exit(f"openssl couldn't sign with the service account's key ({signing.returncode})")
    return f"{unsigned}.{base64url(signing.stdout)}"


def fetch(request: urllib.request.Request) -> dict:
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        # Google's own message: it names neither the key nor the token.
        sys.exit(f"{request.host} answered {error.code}: {error.read().decode(errors='replace')[:500]}")
    except OSError as error:
        sys.exit(f"Couldn't reach {request.host}: {error}")


def production_version(answer: dict) -> Optional[int]:
    """The newest version available to production users, from Play's list of the track's releases."""
    return max(
        (
            artifact["versionCode"]
            for release in answer.get("releases", [])
            if release.get("releaseLifecycleState") == "RELEASE_LIFECYCLE_STATE_PUBLISHED"
            for artifact in release.get("activeArtifacts", [])
        ),
        default=None,
    )


def main() -> None:
    raw = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", "")
    if not raw.strip():
        sys.exit("PLAY_SERVICE_ACCOUNT_JSON is empty")
    account = json.loads(raw)
    form = {
        "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
        "assertion": signed_claim(account, int(time.time())),
    }
    token = fetch(urllib.request.Request(account["token_uri"], urllib.parse.urlencode(form).encode()))["access_token"]
    version = production_version(fetch(urllib.request.Request(RELEASES, headers={"Authorization": f"Bearer {token}"})))
    print(f"Production version on Play: {version or 'none'}", file=sys.stderr)
    if version is not None:
        print(version)


if __name__ == "__main__":
    main()
