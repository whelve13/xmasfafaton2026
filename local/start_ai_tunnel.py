#!/usr/bin/env python3
"""Start LM Studio + Cloudflare Quick Tunnel and register the live URL on the Volunteer backend.

Uses Python 3 standard library only.
Example (Render prod):
  python local/start_ai_tunnel.py --username admin@example.com
Example (local Compose):
  python local/start_ai_tunnel.py --app http://localhost:4200 --keycloak http://localhost:8080 --username admin@example.test
"""

from __future__ import annotations

import argparse
import base64
import getpass
import hashlib
import html
import json
import os
import re
import secrets
import shutil
import signal
import subprocess
import sys
import time
from http.cookiejar import CookieJar, DefaultCookiePolicy
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import HTTPCookieProcessor, HTTPRedirectHandler, Request, build_opener, urlopen


TUNNEL_URL_RE = re.compile(r"https://[a-z0-9-]+\.trycloudflare\.com", re.IGNORECASE)


class _StopAtRedirectPrefix(HTTPRedirectHandler):
    """Capture the OAuth callback URL from Keycloak's 302 without fetching the SPA host."""

    def __init__(self, prefix: str):
        super().__init__()
        self.prefix = prefix
        self.captured_url = ""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if newurl.startswith(self.prefix):
            self.captured_url = newurl
            return None
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def ensure_lmstudio(port: int, model: str) -> None:
    """Verify LM Studio server is up on localhost:<port> and the requested model is loaded."""
    lms = Path.home() / ".lmstudio" / "bin" / ("lms.exe" if sys.platform == "win32" else "lms")
    models_url = f"http://127.0.0.1:{port}/v1/models"
    try:
        data = json.loads(urlopen(models_url, timeout=3).read().decode("utf-8"))
        loaded = [m.get("id") for m in data.get("data", [])]
        if model in loaded:
            print(f"[LM Studio] Model '{model}' already available on port {port}.")
            return
    except Exception:
        if lms.exists():
            print("[LM Studio] Starting local server...")
            subprocess.run([str(lms), "server", "start", "--port", str(port)], check=False)
        else:
            raise RuntimeError(f"LM Studio not reachable on {models_url} and {lms} not found.")

    if lms.exists():
        print(f"[LM Studio] Loading model '{model}'...")
        subprocess.run([str(lms), "load", model, "--yes"], check=True)


def keycloak_pkce_login(app_url: str, kc_url: str, realm: str, client_id: str, username: str, password: str) -> str:
    """Obtain an access token via Keycloak Authorization Code + PKCE flow."""
    app_origin = app_url.rstrip("/")
    oidc = f"{kc_url.rstrip('/')}/realms/{realm}/protocol/openid-connect"
    jar = CookieJar(DefaultCookiePolicy(secure_protocols=("https", "http")))
    stopper = _StopAtRedirectPrefix(app_origin + "/")
    browser = build_opener(HTTPCookieProcessor(jar), stopper)
    browser.addheaders = [("User-Agent", "VolunteerTunnelAgent/1.0")]

    verifier = secrets.token_urlsafe(48)
    digest = hashlib.sha256(verifier.encode()).digest()
    state = secrets.token_urlsafe()
    client = {"client_id": client_id, "redirect_uri": app_origin + "/"}
    query = urlencode(
        dict(
            client,
            response_type="code",
            scope="openid profile email",
            state=state,
            code_challenge_method="S256",
            code_challenge=base64.urlsafe_b64encode(digest).decode().rstrip("="),
        )
    )
    page = browser.open(f"{oidc}/auth?{query}", timeout=30).read().decode("utf-8", errors="replace")
    form = re.search(r'<form[^>]+action="([^"]+)"', page, re.S)
    if not form:
        raise RuntimeError("Keycloak login form not found; check --keycloak / --realm / --client-id.")
    action = html.unescape(form[1])
    fields = urlencode({"username": username, "password": password}).encode("utf-8")
    try:
        callback = browser.open(action, fields, timeout=30)
        callback_url = stopper.captured_url or callback.url
    except HTTPError as exc:
        if stopper.captured_url:
            callback_url = stopper.captured_url
        else:
            raise RuntimeError(f"Keycloak login HTTP {exc.code}: {exc.reason}") from exc
    params = parse_qs(urlsplit(callback_url).query)
    if params.get("state") != [state] or "code" not in params:
        raise RuntimeError(f"Keycloak login failed (redirected to {callback_url}).")
    body = urlencode(
        dict(client, grant_type="authorization_code", code=params["code"][0], code_verifier=verifier)
    ).encode("utf-8")
    token_data = json.loads(browser.open(f"{oidc}/token", body, timeout=30).read().decode("utf-8"))
    return token_data["access_token"]


def put_ai_config(
    api_root: str,
    auth_header: str,
    enabled: bool,
    base_url: str,
    model: str,
    retries: int = 3,
) -> dict:
    """Call PUT /api/v1/admin/shifts/ai-config on the Volunteer backend (tolerates Render cold starts)."""
    endpoint = f"{api_root.rstrip('/')}/api/v1/admin/shifts/ai-config"
    payload = json.dumps({"enabled": enabled, "baseUrl": base_url, "model": model}).encode("utf-8")
    last_err: Exception | None = None
    for attempt in range(1, retries + 1):
        req = Request(
            endpoint,
            data=payload,
            headers={
                "Content-Type": "application/json",
                "Authorization": auth_header,
            },
            method="PUT",
        )
        try:
            with urlopen(req, timeout=75) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except HTTPError as exc:
            body = exc.read().decode("utf-8", errors="replace")
            if exc.code in (502, 503, 504) and attempt < retries:
                print(f"[Backend] Waking up (HTTP {exc.code}), retrying ({attempt}/{retries})...")
                time.sleep(5)
                last_err = exc
                continue
            raise RuntimeError(f"Backend HTTP {exc.code} at {endpoint}: {body}") from exc
        except (URLError, TimeoutError) as exc:
            if attempt < retries:
                print(f"[Backend] Connection wait ({exc}), retrying ({attempt}/{retries})...")
                time.sleep(5)
                last_err = exc
                continue
            raise RuntimeError(f"Failed reaching {endpoint}: {exc}") from exc
    raise RuntimeError(f"Failed reaching {endpoint}: {last_err}")


def wait_for_tunnel_ready(tunnel_url: str, timeout_sec: int = 30) -> None:
    """Wait until the Cloudflare tunnel routes to LM Studio /v1/models."""
    deadline = time.time() + timeout_sec
    probe_url = f"{tunnel_url.rstrip('/')}/v1/models"
    while time.time() < deadline:
        try:
            with urlopen(probe_url, timeout=4) as resp:
                if resp.status == 200:
                    return
        except (URLError, HTTPError, TimeoutError):
            time.sleep(1.0)
    raise RuntimeError(f"Timed out waiting for tunnel {probe_url} to become reachable.")


def prompt_secret(label: str) -> str:
    """Read a password showing '*' feedback on Windows consoles so input never looks stuck."""
    if sys.platform == "win32" and sys.stdin.isatty():
        import msvcrt

        sys.stdout.write(label)
        sys.stdout.flush()
        chars: list[str] = []
        while True:
            ch = msvcrt.getwch()
            if ch in ("\r", "\n"):
                sys.stdout.write("\n")
                sys.stdout.flush()
                return "".join(chars)
            if ch == "\x03":
                raise KeyboardInterrupt()
            if ch in ("\b", "\x7f"):
                if chars:
                    chars.pop()
                    sys.stdout.write("\b \b")
                    sys.stdout.flush()
                continue
            if ch in ("\x00", "\xe0"):
                msvcrt.getwch()
                continue
            chars.append(ch)
            sys.stdout.write("*")
            sys.stdout.flush()
    return getpass.getpass(label)


def resolve_auth_header(args: argparse.Namespace) -> str:
    if args.token:
        return f"Bearer {args.token.strip()}"
    if args.basic_user:
        pw = args.basic_pass or prompt_secret(f"Basic password for {args.basic_user}: ")
        encoded = base64.b64encode(f"{args.basic_user}:{pw}".encode("utf-8")).decode("ascii")
        return f"Basic {encoded}"
    username = args.username or input("Admin email/username: ").strip()
    password = args.password or prompt_secret(f"Password for {username}: ")
    token = keycloak_pkce_login(args.app, args.keycloak, args.realm, args.client_id, username, password)
    return f"Bearer {token}"


def find_cloudflared() -> str | None:
    found = shutil.which("cloudflared")
    if found:
        return found
    for candidate in (
        r"C:\Program Files (x86)\cloudflared\cloudflared.exe",
        r"C:\Program Files\cloudflared\cloudflared.exe",
    ):
        if Path(candidate).exists():
            return candidate
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description="Expose local LM Studio via cloudflared and register it on Volunteer.")
    parser.add_argument("--app", default=os.environ.get("VOLUNTEER_APP_URL", "https://cluster-backend-4fpm.onrender.com"),
                        help="Backend/App base URL (without /api)")
    parser.add_argument("--frontend", default=os.environ.get("VOLUNTEER_FE_URL", ""),
                        help="Frontend redirect origin for Keycloak PKCE (defaults to --app)")
    parser.add_argument("--keycloak", default=os.environ.get("VOLUNTEER_KC_URL", "https://keycloak-z129.onrender.com"),
                        help="Keycloak base URL")
    parser.add_argument("--realm", default="volunteer")
    parser.add_argument("--client-id", default="volunteer-fe")
    parser.add_argument("--lm-port", type=int, default=1234)
    parser.add_argument("--model", default="qwen/qwen3-1.7b")
    parser.add_argument("--token", default=os.environ.get("ADMIN_BEARER_TOKEN", ""))
    parser.add_argument("--username", default=os.environ.get("ADMIN_USERNAME", ""))
    parser.add_argument("--password", default=os.environ.get("ADMIN_PASSWORD", ""))
    parser.add_argument("--basic-user", default="")
    parser.add_argument("--basic-pass", default="")
    args = parser.parse_args()

    cloudflared = find_cloudflared()
    if not cloudflared:
        print("cloudflared is not installed. Install it on Windows with:\n  winget install Cloudflare.cloudflared", file=sys.stderr)
        return 1

    ensure_lmstudio(args.lm_port, args.model)

    # Authenticate before opening tunnel so invalid credentials fail fast
    fe_origin = args.frontend or args.app
    auth_args = argparse.Namespace(**vars(args))
    auth_args.app = fe_origin
    auth_header = resolve_auth_header(auth_args)

    print(f"[Tunnel] Starting cloudflared -> http://127.0.0.1:{args.lm_port} ...")
    proc = subprocess.Popen(
        [cloudflared, "tunnel", "--url", f"http://127.0.0.1:{args.lm_port}", "--no-autoupdate"],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    )

    tunnel_url = ""
    try:
        assert proc.stdout is not None
        deadline = time.time() + 30
        while time.time() < deadline:
            line = proc.stdout.readline()
            if not line:
                if proc.poll() is not None:
                    raise RuntimeError("cloudflared exited unexpectedly.")
                continue
            match = TUNNEL_URL_RE.search(line)
            if match:
                tunnel_url = match.group(0)
                break
        if not tunnel_url:
            raise RuntimeError("Could not find trycloudflare.com URL in cloudflared output.")

        print(f"[Tunnel] URL assigned: {tunnel_url}")
        wait_for_tunnel_ready(tunnel_url)
        res = put_ai_config(args.app, auth_header, True, f"{tunnel_url}/v1", args.model)
        print(f"[Backend] Registered AI config: {json.dumps(res)}")
        print("[Ready] Keep this terminal open while using 'Analizează cu AI'. Press Ctrl+C to disable and stop.")

        def handle_sig(_sig, _frame):
            raise KeyboardInterrupt()

        signal.signal(signal.SIGINT, handle_sig)
        if hasattr(signal, "SIGTERM"):
            signal.signal(signal.SIGTERM, handle_sig)

        while proc.poll() is None:
            proc.stdout.readline()
    except KeyboardInterrupt:
        print("\n[Shutdown] Disabling AI on backend...")
    finally:
        if tunnel_url:
            try:
                put_ai_config(args.app, auth_header, False, "", args.model)
                print("[Backend] AI disabled cleanly.")
            except Exception as exc:
                print(f"[Backend] Warning: failed to disable AI cleanly: {exc}", file=sys.stderr)
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
