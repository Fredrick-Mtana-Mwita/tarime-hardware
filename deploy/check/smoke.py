"""Run by .github/workflows/deploy-check.yml against a throwaway server and database."""
import json, sys, time, urllib.error, urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8080"
cookie = ""


def call(path, body=None, token=None):
    global cookie
    headers = {"Accept": "application/json"}
    if cookie:
        headers["Cookie"] = cookie.split(";")[0]
    if body is not None:
        headers["Content-Type"] = "application/json"
        headers["X-CSRF-TOKEN"] = token or ""
    request = urllib.request.Request(BASE + path, None if body is None else json.dumps(body).encode(), headers)
    try:
        response = urllib.request.urlopen(request, timeout=90)
    except urllib.error.HTTPError as error:
        response = error
    cookie = response.headers.get("Set-Cookie") or cookie
    return response.status, response.read().decode()


def expect(name, actual, wanted):
    print(("ok    " if actual == wanted else "FAIL  ") + f"{name}: {actual}")
    if actual != wanted:
        sys.exit(1)


start = time.time()
while True:
    try:
        if call("/actuator/health/readiness")[0] == 200:
            break
    except OSError:
        pass
    if time.time() - start > 840:
        sys.exit("The server was not ready within 14 minutes")
    time.sleep(3)
print(f"ready after {time.time() - start:.0f} s")

status, body = call("/api/products")
expect("shop opens", status, 200)
expect("no sample products", json.loads(body)["total"], 0)
expect("staff orders need sign-in", call("/api/staff/orders")[0], 401)
expect("server internals are private", call("/actuator/env")[0], 401)
token = json.loads(call("/api/security/csrf")[1])["token"]
expect("session cookie is protected", all(flag in cookie for flag in ("Secure", "HttpOnly", "SameSite=Lax")), True)
began = time.time()
status, _ = call("/api/auth/register", {"name": "Test Customer", "phone": "0712345678", "password": "A throwaway check phrase 2026"}, token)
expect("customer can register", status, 201)
print(f"registration took {time.time() - began:.1f} s")
expect("customer stays signed in", call("/api/auth/me")[0], 200)
