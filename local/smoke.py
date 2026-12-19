"""Local Compose integration check. Run with python3 local/smoke.py."""
import base64
import hashlib
import html
import json
import re
import secrets
from http.cookiejar import CookieJar, DefaultCookiePolicy
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import HTTPCookieProcessor, Request, build_opener

APP = "http://localhost:4200"
OIDC = "http://localhost:8080/realms/volunteer/protocol/openid-connect"


def login(role):
    # Browsers treat HTTP localhost as a secure context for Keycloak cookies.
    jar = CookieJar(DefaultCookiePolicy(secure_protocols=("https", "http")))
    browser = build_opener(HTTPCookieProcessor(jar))
    verifier = secrets.token_urlsafe(48)
    digest = hashlib.sha256(verifier.encode()).digest()
    state = secrets.token_urlsafe()
    client = {"client_id": "volunteer-fe", "redirect_uri": APP + "/"}
    query = urlencode(dict(client, response_type="code", scope="openid profile email",
                           state=state, code_challenge_method="S256",
                           code_challenge=base64.urlsafe_b64encode(digest).decode().rstrip("=")))
    page = browser.open(OIDC + "/auth?" + query, timeout=15).read().decode()
    form = re.search(r'<form[^>]+action="([^"]+)"', page, re.S)
    assert form, "Keycloak login form missing"
    action = html.unescape(form[1])
    assert action.startswith("http://localhost:8080/realms/volunteer/")
    fields = urlencode({"username": role + "@example.test", "password": "Volunteer123!"})
    callback = browser.open(action, fields.encode(), timeout=20)
    params = parse_qs(urlsplit(callback.url).query)
    assert callback.url.startswith(APP + "/") and params.get("state") == [state], "Login failed"
    body = urlencode(dict(client, grant_type="authorization_code", code=params["code"][0],
                          code_verifier=verifier))
    return json.load(browser.open(OIDC + "/token", body.encode(), timeout=15))["access_token"]


def graphql(query, token=None, public=False):
    headers = {"Content-Type": "application/json", "Accept-Language": "en"}
    if token:
        headers["Authorization"] = "Bearer " + token
    url = APP + ("/graphql/public" if public else "/graphql")
    request = Request(url, json.dumps({"query": query}).encode(), headers)
    response = json.load(build_opener().open(request, timeout=15))
    assert not response.get("errors"), response.get("errors")
    return response["data"]


def main():
    browser = build_opener()
    assert b"<app-root" in browser.open(APP, timeout=10).read()
    assert "total" in json.load(browser.open("http://localhost:8025/api/v1/messages", timeout=10))
    graphql("{ getLastThreeActiveEvents { id } }", public=True)
    me = "{ getCurrentUser { id email role } }"
    try:
        graphql(me)
    except HTTPError as error:
        assert error.code == 401
    else:
        raise AssertionError("Private GraphQL accepted anonymous access")
    print("Angular, Mailpit, public query and private access check passed")
    for role in ("ngo", "moderator", "volunteer", "admin"):
        user = graphql(me, login(role))["getCurrentUser"]
        assert user["email"] == role + "@example.test" and user["role"] == role.upper()
        print(role, "login and current user passed")


if __name__ == "__main__":
    main()
