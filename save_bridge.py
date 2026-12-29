#!/usr/bin/env python3
"""Local save bridge: lets the Centillyon web app open the native OS "save as"
dialog in any browser (Firefox included), where the File System Access API is
not available (it is a Chromium-only API, and also requires a secure context).

Usage:
    python3 save_bridge.py [port]        (default port: 8090)

How it works
------------
The web app's "Save As" falls back to this bridge when the native browser
dialog is unavailable: it POSTs the file content to
    http://127.0.0.1:<port>/save?name=<suggested file name>
This process then opens a native file dialog (tkinter), and answers with JSON:
    {"saved": "<absolute path>"}   when the user saved the file
    {"saved": null}                when the user cancelled the dialog

The bridge must run on the machine where the browser runs, and the app must
be loaded over plain HTTP (an https page cannot fetch http://127.0.0.1 —
mixed-content blocking).

Headless use
------------
Set SAVE_BRIDGE_AUTO=<directory> to skip the dialog and write a complete
project folder (<directory>/<Nom>/<Nom>.nbd2, <Nom>.paul, captures/, exports/)
there (useful for servers / tests).

Security
--------
The server binds to 127.0.0.1 only: it is reachable solely from processes
running on this machine, and every save is confirmed by the dialog
(or by the explicit SAVE_BRIDGE_AUTO directory).

Requires: Python 3 with tkinter (standard on Windows and macOS;
`sudo apt install python3-tk` on Debian/Ubuntu).
"""
import json
import os
import sys
import urllib.parse
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
AUTO_DIR = os.environ.get("SAVE_BRIDGE_AUTO", "")


def pick_save_path(suggested: str):
    """Return the path the user chose (None when cancelled).

    In SAVE_BRIDGE_AUTO mode the dialog is skipped and the file is written
    directly into the auto directory.
    """
    if AUTO_DIR:
        base = os.path.basename(suggested) or "model.nbd2"
        folder = Path(AUTO_DIR) / Path(base).stem
        folder.mkdir(parents=True, exist_ok=True)
        return str(folder / base)

    # tkinter must run on the main thread (Windows in particular): the server
    # below is single-threaded and serves requests from the main loop.
    import tkinter as tk
    from tkinter import filedialog

    root = tk.Tk()
    root.withdraw()
    root.attributes("-topmost", True)
    directory = filedialog.askdirectory(
        title="Dossier parent du projet — le dossier du projet y sera créé",
        mustexist=True,
    )
    root.destroy()
    if not directory:
        return None
    base = os.path.basename(suggested) or "model.nbd2"
    return os.path.join(directory, base)


def project_path_for(path: str) -> Path:
    """Crée le dossier de projet <Nom>/ si besoin et renvoie le chemin du .nbd2 dedans."""
    target = Path(path)
    if target.suffix.lower() not in (".nbd2", ".netbiodyn"):
        return target
    stem = target.stem
    parent = target.parent
    folder = parent if parent.name == stem else parent / stem
    folder.mkdir(parents=True, exist_ok=True)
    return folder / target.name


def create_project_files(path: str) -> None:
    """Crée le descripteur .paul et les sous-dossiers captures/ et exports/ du projet."""
    target = Path(path)
    if target.suffix.lower() not in (".nbd2", ".netbiodyn"):
        return
    directory = target.parent
    stem = target.stem
    (directory / "captures").mkdir(exist_ok=True)
    (directory / "exports").mkdir(exist_ok=True)
    descriptor = directory / f"{stem}.paul"
    if descriptor.exists():
        return
    def esc(value: str) -> str:
        return (value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace('"', "&quot;").replace("'", "&apos;"))
    script = f"{stem}.ni" if (directory / f"{stem}.ni").is_file() else ""
    files = f'    <file name="{esc(target.name)}" kind="model"/>\n'
    if script:
        files += f'    <file name="{esc(script)}" kind="script"/>\n'
    descriptor.write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f'<project id="{esc(stem)}" title="{esc(stem)}" script="{esc(script)}">\n'
        '  <description></description>\n'
        '  <files>\n' + files + '  </files>\n</project>\n',
        encoding="utf-8")


class Handler(BaseHTTPRequestHandler):
    def _send(self, code: int, payload: dict):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        # The web page is served from another origin (http://<host>:<port>):
        # allow the cross-origin fetch.
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        # health check: the web app can probe this endpoint
        self._send(200, {"ok": True, "name": "centyllion-save-bridge"})

    def do_POST(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path != "/save":
            self._send(404, {"saved": None, "error": "not found"})
            return
        name = urllib.parse.parse_qs(parsed.query).get("name", ["model.netbiodyn"])[0]
        length = int(self.headers.get("Content-Length", 0))
        content = self.rfile.read(length)
        try:
            path = pick_save_path(name)
        except Exception as e:  # e.g. tkinter missing or no display
            self._send(200, {"saved": None, "error": str(e)})
            return
        if path is None:
            self._send(200, {"saved": None})  # user cancelled the dialog
            return
        try:
            project_path = project_path_for(path)
            with open(project_path, "wb") as f:
                f.write(content)
            create_project_files(str(project_path))
        except OSError as e:
            self._send(500, {"saved": None, "error": str(e)})
            return
        self._send(200, {"saved": str(project_path)})

    def log_message(self, fmt, *args):
        sys.stderr.write("[save-bridge] " + (fmt % args) + "\n")


def main():
    server = HTTPServer(("127.0.0.1", PORT), Handler)
    # Poll so the (blocking) file dialog always runs on the main thread.
    server.socket.settimeout(0.5)
    mode = f"auto-save into {AUTO_DIR}" if AUTO_DIR else "native dialog"
    print(f"Centillyon save bridge on http://127.0.0.1:{PORT} — {mode} (Ctrl+C to stop)")
    try:
        while True:
            server.handle_request()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
