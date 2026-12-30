"""Run against disposable PostgreSQL and the packaged Product and Inventory apps.

From the repo root, package both services, install PyJWT[crypto], then run this
script with Python 3, Docker, and JDK 21 on PATH.
"""
from contextlib import ExitStack
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import uuid4
import json
import os
import socket
import subprocess
import threading
import traceback
import time

import jwt
from cryptography.hazmat.primitives.asymmetric import rsa

ROOT = Path(__file__).resolve().parents[4]


def docker(*args, text=None):
    return subprocess.run(["docker", *args], input=text, text=True,
                          check=True, stdout=subprocess.PIPE).stdout.strip()


def wait_for(description, probe, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if probe():
            return
        time.sleep(0.25)
    raise AssertionError(f"Timed out waiting for {description}")


def database(stack):
    container = docker("run", "--rm", "-d", "-p", "127.0.0.1::5432",
                       "-e", "POSTGRES_PASSWORD=test-only", "postgres:17")
    stack.callback(docker, "stop", container)
    port = docker("port", container, "5432/tcp").split(":")[-1]
    wait_for("PostgreSQL TCP", lambda: subprocess.run(
        ["docker", "exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0)
    for service in ("product", "inventory"):
        script = (ROOT / "infrastructure/postgres" / f"{service}-db.sql").read_text()
        docker("exec", "-i", "-e", f"{service.upper()}_DB_PASSWORD=test-only", container,
               "psql", "-U", "postgres", "-v", "ON_ERROR_STOP=1", text=script)
    return port


def issuer(stack):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    public = json.loads(jwt.algorithms.RSAAlgorithm.to_jwk(key.public_key()))
    public.update(kid="test", alg="RS256", use="sig")
    keys = json.dumps({"keys": [public]}).encode()

    class KeyHandler(BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path != "/keys":
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(keys)))
            self.end_headers()
            self.wfile.write(keys)

        def log_message(self, *args):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), KeyHandler)
    stack.callback(server.server_close)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    stack.callback(server.shutdown)
    url = f"http://127.0.0.1:{server.server_port}"

    def token(subject, scope, audience="inventory-service", lifetime=300):
        return jwt.encode({"iss": url, "sub": subject, "scope": scope, "aud": audience,
                           "exp": int(time.time()) + lifetime}, key, algorithm="RS256", headers={"kid": "test"})

    return url, token


def app(stack, service, env, logs):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    prefix = service.upper()
    jars = list((ROOT / f"{service}-service/target").glob("*.jar"))
    if len(jars) != 1:
        raise ValueError(f"Expected one executable {service} jar, found {jars}")
    log_path = logs / f"{service}.log"
    log = stack.enter_context(log_path.open("w"))
    process = subprocess.Popen(["java", "-jar", str(jars[0])], stdout=log, stderr=subprocess.STDOUT,
                               env={**os.environ, **env, f"{prefix}_PORT": str(port),
                                    "SERVER_ADDRESS": "127.0.0.1"})
    def stop():
        if process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
    stack.callback(stop)
    url = f"http://127.0.0.1:{port}"
    ready_path = "/api/v1/products" if service == "product" else "/api/v1/inventory/availability/UNKNOWN"

    def ready():
        if process.poll() is not None:
            raise RuntimeError(f"{service} exited:\n{log_path.read_text()[-4000:]}")
        try:
            with urlopen(url + ready_path, timeout=2) as response:
                return response.status == 200
        except HTTPError as error:
            return service == "inventory" and error.code == 404
        except (URLError, TimeoutError):
            return False
    wait_for(service, ready)
    return url


def call(method, url, expected, bearer=None, body=None, key=None):
    headers = {"Accept": "application/json"}
    if bearer:
        headers["Authorization"] = "Bearer " + bearer
    if key:
        headers["Idempotency-Key"] = key
    payload = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        payload = json.dumps(body).encode()
    try:
        response = urlopen(Request(url, data=payload, headers=headers, method=method), timeout=10)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        if response.status != expected:
            raise AssertionError(f"{method} {url} expected {expected}, got {response.status}: {raw[:300]!r}")
    return json.loads(raw) if raw else None


def check(product, inventory, token):
    staff = token("warehouse", "inventory.adjust")
    order = token("order-service", "inventory.reserve")
    seller = token("seller", "catalog.write", "product-service")
    sku = "TRAIL-GUIDE"
    setup = inventory + "/api/v1/inventory/stock/" + sku
    available = inventory + "/api/v1/inventory/availability/" + sku
    reserve = inventory + "/internal/v1/reservations"
    created = call("POST", product + "/api/v1/seller/products", 201, seller,
                   {"sku": sku, "details": {"name": "Trail guide", "price": 12, "currency": "USD"}})
    binding = {"productId": created["id"]}
    call("PUT", setup, 401, body=binding)
    call("PUT", setup, 401, seller, binding)
    call("PUT", setup, 401, token("warehouse", "inventory.adjust", lifetime=-600), binding)
    call("PUT", setup, 403, order, binding)
    call("PUT", setup, 404, staff, binding)
    call("GET", available, 404)
    call("PUT", product + f"/api/v1/seller/products/{created['id']}/publication", 200, seller)
    call("PUT", setup.replace(sku, "WRONG"), 409, staff, binding)
    assert call("PUT", setup, 200, staff, binding)["available"] == 0

    adjustment = {"delta": 10, "reason": "Delivery"}
    key = str(uuid4())
    receipt = call("POST", setup + "/adjustments", 200, staff, adjustment, key)
    assert receipt["onHandAfter"] == 10 and receipt["reservedAfter"] == 0
    assert call("POST", setup + "/adjustments", 200, staff, adjustment, key) == receipt
    call("POST", setup + "/adjustments", 409, staff, {**adjustment, "delta": 9}, key)
    call("POST", setup + "/adjustments", 400, staff, adjustment)
    call("POST", setup + "/adjustments", 400, staff, {**adjustment, "delta": 1.5}, str(uuid4()))
    assert call("PUT", setup, 200, staff, binding)["onHand"] == 10
    assert call("GET", available, 200) == {"sku": sku, "available": 10}

    def hold(ref, quantity):
        key = str(uuid4())
        payload = {"orderReference": ref, "items": [{"sku": sku, "quantity": quantity}]}
        result = call("POST", reserve, 200, order, payload, key)
        assert result["status"] == "ACTIVE" and result["id"] == key and result["items"] == {sku: quantity}
        return reserve + "/" + key, payload, key

    first, payload, key = hold("ORDER-COMMIT", 3)
    assert call("GET", available, 200)["available"] == 7
    assert call("POST", reserve, 200, order, payload, key)["id"] == key
    call("POST", reserve, 409, order, {**payload, "orderReference": "OTHER"}, key)
    call("POST", reserve, 403, staff, payload, key)
    call("POST", setup + "/adjustments", 409, staff, {**adjustment, "delta": -8}, str(uuid4()))
    call("GET", first, 401)
    assert call("GET", first, 200, order)["status"] == "ACTIVE"
    for _ in range(2):
        assert call("PUT", first + "/commit", 200, order)["status"] == "COMMITTED"
    call("PUT", first + "/release", 409, order)
    second, _, _ = hold("ORDER-RELEASE", 2)
    for _ in range(2):
        assert call("PUT", second + "/release", 200, order)["status"] == "RELEASED"
    call("PUT", second + "/commit", 409, order)
    assert call("GET", available, 200)["available"] == 7
    call("GET", reserve + "/" + str(uuid4()), 404, order)

    timed, _, _ = hold("ORDER-EXPIRE", 1)
    wait_for("scheduled expiry", lambda: call("GET", timed, 200, order)["status"] == "EXPIRED", timeout=45)
    call("PUT", timed + "/commit", 409, order)
    assert call("GET", available, 200)["available"] == 7
    movements = call("GET", setup + "/movements", 200, staff)
    assert [r["type"] for r in movements] == ["EXPIRE", "RESERVE", "RELEASE", "RESERVE",
                                                "COMMIT", "RESERVE", "ADJUST"]
    assert movements[0]["onHandAfter"] == 7 and movements[0]["reservedAfter"] == 0
    assert movements[-1]["subject"] == "warehouse"
    assert call("GET", setup + "/movements?page=0&size=1", 200, staff) == movements[:1]
    call("GET", setup + "/movements?size=101", 400, staff)
    call("GET", setup + "/movements", 403, order)
    print("PASS: 8 Inventory routes; Product publication, receipt replay, commit, release, expiry and ledger")


def main():
    with ExitStack() as stack:
        db = database(stack)
        url, token = issuer(stack)
        logs = Path(stack.enter_context(TemporaryDirectory()))
        env = {"OIDC_ISSUER_URI": url, "SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI": url + "/keys"}
        for service in ("product", "inventory"):
            env[service.upper() + "_DB_URL"] = f"jdbc:postgresql://127.0.0.1:{db}/commercehub_{service}_db"
            env[service.upper() + "_DB_PASSWORD"] = "test-only"
        product = app(stack, "product", env, logs)
        inventory = app(stack, "inventory", {**env, "PRODUCT_SERVICE_URL": product,
                        "INVENTORY_RESERVATION_TTL": "12s", "INVENTORY_EXPIRY_DELAY": "250ms"}, logs)
        check(product, inventory, token)


if __name__ == "__main__":
    try:
        main()
    except Exception as failure:
        if os.environ.get("GITHUB_ACTIONS"):
            last = traceback.extract_tb(failure.__traceback__)[-1]
            message = f"{last.name}, line {last.lineno}: {last.line} — {failure}"
            print("::error title=Inventory live check::" + " ".join(message.split())[:1500].replace("%", "%25"))
        raise
