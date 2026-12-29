#!/usr/bin/env python3
"""Sert NetBioDyn et donne à la galerie une maison dans le répertoire du logiciel.

Un navigateur ne peut pas écrire dans un dossier servi : la galerie ne peut donc
pas vivre dans Gallery/ sans une petite aide côté serveur. Ce script remplace
`python3 -m http.server` et ajoute trois routes :

  GET  /api/gallery   -> contenu de Gallery/local-gallery.json ({"models": [...]})
  POST /api/gallery   -> écrit Gallery/local-gallery.json (JSON validé avant écriture)
  POST /api/model     -> écrit le modèle envoyé dans Gallery/local/<id>.nbd2
                         et renvoie {"path": "Gallery/local/<id>.nbd2"}

Le fichier distribué Gallery/gallery.json n'est jamais modifié : les ajouts de
l'utilisateur vont dans des fichiers « local » qu'il peut sauvegarder, copier ou
supprimer sans toucher à la distribution.

Usage :
    python3 serve.py                # port 8081, dossier web/webroot
    python3 serve.py --port 9000
    python3 serve.py --webroot web/webroot --gallery Gallery
"""

from __future__ import annotations

import argparse
import atexit
import http.client
import json
import os
import re
import shlex
import shutil
import socket
import subprocess
import sys
import time
import uuid
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

MAX_MODEL_BYTES = 8 * 1024 * 1024
SAFE_ID = re.compile(r"^[A-Za-z0-9._-]{1,64}$")


class GalleryHandler(SimpleHTTPRequestHandler):
    gallery_dir: Path
    php_port: int | None = None
    nisma_url: str | None = None  # surcharge de /nisma.json pour les tests (--nisma-url)
    server_version = "NetBioDynGallery/1.0"

    # --- bug-report PHP backend (local development) -----------------------

    def is_php_endpoint(self) -> bool:
        return self.path.split("?")[0] in ("/admin.php", "/report.php")

    def php_unavailable(self) -> None:
        message = (
            "Service PHP local indisponible.\n\n"
            "Lancez le serveur avec 'python3 serve.py' (et non 'python3 -m http.server') "
            "sur une machine ou 'php' (CLI) est installé (commande 'php -v'), ou utilisez "
            "le service PHP une fois admin.php/report.php deployes (ou renseignez bugreport.json).\n"
        )
        body = message.encode("utf-8")
        self.send_response(503)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def proxy_to_php(self) -> None:
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length > 0 else None
        headers = {}
        for name in ("Cookie", "Content-Type", "Accept", "User-Agent"):
            value = self.headers.get(name)
            if value:
                headers[name] = value
        connection = http.client.HTTPConnection("127.0.0.1", self.php_port, timeout=30)
        try:
            connection.request(self.command, self.path, body=body, headers=headers)
            response = connection.getresponse()
            payload = response.read()
            self.send_response(response.status, response.reason)
            for name, value in response.getheaders():
                if name.lower() in ("transfer-encoding", "connection", "content-length", "server", "date"):
                    continue
                self.send_header(name, value)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)
        except OSError as error:
            self.reply_json(502, {"error": f"PHP local indisponible : {error}"})
        finally:
            connection.close()

    # --- helpers ---------------------------------------------------------

    # The bundle has no content hash (`index.html` loads `/js/centyllion/centyllion.js`),
    # so a browser may keep it for hours under its heuristic freshness rules: in
    # development every served file must be revalidated on each load.
    def end_headers(self):
        self.send_header("Cache-Control", "no-store, must-revalidate")
        super().end_headers()

    def local_db(self) -> Path:
        return self.gallery_dir / "local-gallery.json"

    def local_models(self) -> Path:
        directory = self.gallery_dir / "local"
        directory.mkdir(parents=True, exist_ok=True)
        return directory

    def reply_json(self, status: int, payload: object) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def read_body(self, limit: int) -> bytes:
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0:
            raise ValueError("corps vide")
        if length > limit:
            raise ValueError(f"corps trop volumineux ({length} octets)")
        return self.rfile.read(length)

    # --- routes ----------------------------------------------------------

    def do_GET(self) -> None:  # noqa: N802 (nom imposé par http.server)
        if self.is_php_endpoint():
            if self.php_port is None:
                self.php_unavailable()
            else:
                self.proxy_to_php()
            return
        if self.path.split("?")[0] == "/nisma.json" and self.nisma_url is not None:
            self.reply_json(200, {"url": self.nisma_url})
            return
        if self.path.split("?")[0] == "/api/gallery":
            db = self.local_db()
            if not db.is_file():
                self.reply_json(200, {"models": []})
                return
            try:
                payload = json.loads(db.read_text(encoding="utf-8"))
            except json.JSONDecodeError as error:
                self.reply_json(500, {"error": f"local-gallery.json illisible : {error}"})
                return
            self.reply_json(200, payload)
            return
        super().do_GET()

    def do_POST(self) -> None:  # noqa: N802
        if self.is_php_endpoint():
            if self.php_port is None:
                self.php_unavailable()
            else:
                self.proxy_to_php()
            return
        route = self.path.split("?")[0]
        try:
            if route == "/api/gallery":
                raw = self.read_body(4 * 1024 * 1024)
                payload = json.loads(raw.decode("utf-8"))  # valide avant d'écrire
                if not isinstance(payload, dict) or not isinstance(payload.get("models"), list):
                    self.reply_json(400, {"error": "format attendu : {\"models\": [...]}"})
                    return
                target = self.local_db()
                temporary = target.with_suffix(".json.tmp")
                temporary.write_text(
                    json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
                )
                temporary.replace(target)  # écriture atomique
                self.reply_json(200, {"saved": len(payload["models"]), "path": "Gallery/local-gallery.json"})
                return

            if route == "/api/model":
                raw = self.read_body(MAX_MODEL_BYTES)
                text = raw.decode("utf-8")
                json.loads(text)  # un .nbd2 est du JSON : refuser le reste
                identifier = self.headers.get("X-Model-Id") or uuid.uuid4().hex
                if not SAFE_ID.match(identifier):
                    self.reply_json(400, {"error": "identifiant de modèle invalide"})
                    return
                target = self.local_models() / f"{identifier}.nbd2"
                target.write_text(text, encoding="utf-8")
                self.reply_json(200, {"path": f"Gallery/local/{identifier}.nbd2", "bytes": len(raw)})
                return

            self.reply_json(404, {"error": "route inconnue"})
        except (ValueError, json.JSONDecodeError) as error:
            self.reply_json(400, {"error": str(error)})
        except OSError as error:
            self.reply_json(500, {"error": f"écriture impossible : {error}"})

    def log_message(self, format: str, *args: object) -> None:
        # garder la sortie lisible : une ligne par requête, sans le bruit des en-têtes
        sys.stderr.write("%s - %s\n" % (self.address_string(), format % args))


def start_php_backend(project: Path) -> tuple[subprocess.Popen, int, Path] | None:
    """Local stand-in for the PHP bug-report service (admin.php and report.php).

    The static app posts to /report.php and opens /admin.php at the root of the local
    server. A small PHP built-in server serves these two scripts from a private runtime
    private runtime folder (same script/data separation as production); the static server proxies the two routes.
    Mail (2FA code, notifications) is appended to a local log instead of being sent.
    """
    php = shutil.which("php")
    source = project / "tools" / "bugreport"
    if not (source / "admin.php").is_file():
        print("signalement: tools/bugreport introuvable ; service PHP local non démarré", file=sys.stderr)
        return None
    if not php:
        print("signalement: 'php' (CLI) introuvable ; admin.php/report.php ne seront pas servis localement", file=sys.stderr)
        return None

    runtime = project / "web" / ".bugreport-local"
    htdocs = runtime / "htdocs"
    htdocs.mkdir(parents=True, exist_ok=True)
    for name in ("common.php", "report.php", "admin.php"):
        shutil.copy2(source / name, htdocs / name)

    data = runtime / "php-includes" / "netbiodyn-bugreport"
    (data / "reports" / "new").mkdir(parents=True, exist_ok=True)
    (data / "reports" / "done").mkdir(parents=True, exist_ok=True)
    config_dest = data / "config.json"
    config_source = project.parent / "bugreport-config.json"
    if not config_dest.is_file() and config_source.is_file():
        shutil.copyfile(config_source, config_dest)
        os.chmod(config_dest, 0o600)
    if not config_dest.is_file():
        print(
            f"signalement: configuration absente ({config_dest}) ; copie {config_source} vers ce chemin",
            file=sys.stderr,
        )

    mail_log = runtime / "mail.log"
    sendmail = runtime / "sendmail.sh"
    sendmail.write_text(
        "#!/bin/sh\n{\n  printf '=== MAIL ===\\n'\n  printf '%s\\n' \"$@\"\n  cat\n  printf '\\n=== END ===\\n'\n} >> "
        + shlex.quote(str(mail_log))
        + "\n",
        encoding="utf-8",
    )
    sendmail.chmod(0o755)

    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]

    environment = os.environ.copy()
    environment["BUGREPORT_DATA_DIR"] = str(data)
    process = subprocess.Popen(
        [php, "-d", f"sendmail_path={sendmail}", "-S", f"127.0.0.1:{port}", "-t", str(htdocs)],
        env=environment,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    atexit.register(process.terminate)
    for _ in range(50):
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=0.1):
                return process, port, mail_log
        except OSError:
            time.sleep(0.05)
    process.terminate()
    return None


def main() -> int:
    project = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description="Sert NetBioDyn avec la galerie persistante.")
    parser.add_argument("--port", type=int, default=8081)
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--webroot", default=str(project / "web" / "webroot"))
    parser.add_argument("--gallery", default=str(project / "Gallery"))
    parser.add_argument("--no-php", action="store_true", help="ne pas démarrer le service PHP local")
    parser.add_argument("--nisma-url", default=None,
                        help="surcharge /nisma.json pour les tests : URL de l'éditeur PAUL/NISMA "
                             "(le fichier webroot/nisma.json n'est pas modifié)")
    arguments = parser.parse_args()

    webroot = Path(arguments.webroot).resolve()
    gallery = Path(arguments.gallery).resolve()
    if not webroot.is_dir():
        print(f"webroot introuvable : {webroot}\nLance d'abord ./gradlew :web:syncJs", file=sys.stderr)
        return 2
    gallery.mkdir(parents=True, exist_ok=True)

    GalleryHandler.gallery_dir = gallery
    GalleryHandler.php_port = None
    GalleryHandler.nisma_url = arguments.nisma_url
    backend = None if arguments.no_php else start_php_backend(project)
    mail_log: Path | None = None
    if backend is not None:
        _, php_port, mail_log = backend
        GalleryHandler.php_port = php_port

    def handler(*args, **kwargs):
        return GalleryHandler(*args, directory=str(webroot), **kwargs)

    with ThreadingHTTPServer((arguments.bind, arguments.port), handler) as httpd:
        print(f"NetBioDyn  : http://localhost:{arguments.port}/")
        print(f"webroot    : {webroot}")
        print(f"galerie    : {gallery}  (ajouts dans local-gallery.json et local/)")
        if arguments.nisma_url is not None:
            print("nisma.json : surchargé -> " + json.dumps({"url": arguments.nisma_url}, ensure_ascii=False))
        if backend is not None and mail_log is not None:
            print(f"signalement: http://localhost:{arguments.port}/admin.php (PHP local)")
            print(f"courriels locaux (code 2FA) : {mail_log}")
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            print("\narrêt")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
