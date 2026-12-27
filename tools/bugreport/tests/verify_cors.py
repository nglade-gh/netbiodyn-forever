#!/usr/bin/env python3
"""Vérifie le CORS et le stockage de report.php (PHP CLI requis).

Démarre le serveur PHP intégré sur un port libre avec un dossier de données
temporaire et une allowlist `allowed_origins`, puis contrôle :
- OPTIONS autorisé -> 204 + Access-Control-Allow-Origin exact ;
- OPTIONS refusé -> 403 sans Access-Control-Allow-Origin ;
- POST autorisé -> 200 + rapport stocké ;
- POST d'une origine refusée -> 403, aucun rapport ;
- POST sans Origin (curl/proxy local) -> 200 ;
- POST même origine -> 200.

Usage : python3 tools/bugreport/tests/verify_cors.py
"""

import http.client
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from pathlib import Path

FORGE = "https://forge.example"
EVIL = "https://evil.example"
ROOT = Path(__file__).resolve().parents[1]


def fail(message):
    print("ECHEC :", message)
    sys.exit(1)


def check(condition, message):
    if not condition:
        fail(message)


def request(port, method, path, headers=None, body=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    try:
        connection.request(method, path, body=body, headers=headers or {})
        response = connection.getresponse()
        payload = response.read().decode("utf-8", "replace")
        return response.status, {k.lower(): v for k, v in response.getheaders()}, payload
    finally:
        connection.close()


def main():
    php = shutil.which("php")
    if not php:
        fail("php (CLI) introuvable")
    php = str(php)
    data = Path(tempfile.mkdtemp(prefix="bugreport-cors-"))
    (data / "reports" / "new").mkdir(parents=True)
    (data / "reports" / "done").mkdir(parents=True)
    (data / "config.json").write_text(json.dumps({
        "admins": [{"username": "test", "email": "test@example.org"}],
        "notify": [], "mail_from": "bugs@example.org",
        "allowed_origins": [FORGE],
    }), encoding="utf-8")
    os.chmod(data / "config.json", 0o600)

    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    env = os.environ.copy()
    env["BUGREPORT_DATA_DIR"] = str(data)
    process = subprocess.Popen(
        [php, "-S", f"127.0.0.1:{port}", "-t", str(ROOT)],
        env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    controls = 0
    try:
        for _ in range(50):
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=0.1):
                    break
            except OSError:
                time.sleep(0.05)

        status, headers, _ = request(port, "OPTIONS", "/report.php", {
            "Origin": FORGE, "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "content-type",
        })
        check(status == 204, f"OPTIONS autorisé : 204 attendu, {status}")
        check(headers.get("access-control-allow-origin") == FORGE,
              "Access-Control-Allow-Origin exact pour l'origine autorisée")
        check("POST" in headers.get("access-control-allow-methods", ""), "méthodes OPTIONS")
        controls += 3

        status, headers, _ = request(port, "OPTIONS", "/report.php", {
            "Origin": EVIL, "Access-Control-Request-Method": "POST",
        })
        check(status == 403, f"OPTIONS refusé : 403 attendu, {status}")
        check("access-control-allow-origin" not in headers,
              "aucun Access-Control-Allow-Origin pour une origine refusée")
        controls += 2

        status, headers, payload = request(port, "GET", "/report.php?health=1", {
            "Origin": FORGE,
        })
        check(status == 200, f"sonde santé autorisée : 200 attendu, {status}")
        check(headers.get("access-control-allow-origin") == FORGE,
              "CORS sur la sonde santé")
        health = json.loads(payload)
        check(health.get("ok") is True and health.get("service") == "netbiodyn-bugreport",
              "sonde santé : service vérifié")
        controls += 3

        status, headers, _ = request(port, "GET", "/report.php?health=1", {
            "Origin": EVIL,
        })
        check(status == 403, f"sonde santé origine refusée : 403 attendu, {status}")
        check("access-control-allow-origin" not in headers,
              "pas de CORS sur sonde refusée")
        controls += 2

        status, headers, payload = request(port, "POST", "/report.php", {
            "Origin": FORGE, "Content-Type": "application/json",
        }, json.dumps({"description": "test forge"}))
        check(status == 200, f"POST autorisé : 200 attendu, {status}")
        check(headers.get("access-control-allow-origin") == FORGE, "CORS POST autorisé")
        check(json.loads(payload).get("ok") is True, "réponse JSON ok")
        controls += 2

        status, headers, _ = request(port, "POST", "/report.php", {
            "Origin": EVIL, "Content-Type": "application/json",
        }, json.dumps({"description": "refusé"}))
        check(status == 403, f"POST refusé : 403 attendu, {status}")
        check("access-control-allow-origin" not in headers, "pas de CORS sur POST refusé")
        controls += 2

        status, _, _ = request(port, "POST", "/report.php", {
            "Content-Type": "application/json",
        }, json.dumps({"description": "sans origin"}))
        check(status == 200, f"POST sans Origin : 200 attendu, {status}")
        controls += 1

        status, headers, _ = request(port, "POST", "/report.php", {
            "Host": "virtulab.example", "X-Forwarded-Proto": "https",
            "Origin": "https://virtulab.example", "Content-Type": "application/json",
        }, json.dumps({"description": "même origine"}))
        check(status == 200, f"POST même origine : 200 attendu, {status}")
        check(headers.get("access-control-allow-origin") == "https://virtulab.example",
              "CORS même origine")
        controls += 2

        reports = list((data / "reports" / "new").glob("*.json"))
        check(len(reports) == 3, f"3 rapports stockés attendus, trouvé {len(reports)}")
        controls += 1
        print(f"OK bugreport CORS/stockage : {controls} contrôles")
    finally:
        process.terminate()
        process.wait(timeout=5)
        shutil.rmtree(data, ignore_errors=True)


if __name__ == "__main__":
    main()
