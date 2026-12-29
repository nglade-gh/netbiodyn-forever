#!/usr/bin/env bash
# launch.sh — construit et lance NetBioDyn Forever (site web statique local).
#
# Actions (une seule ; par défaut : build + déploiement) :
#   --build           construit seulement le bundle web (gradlew … :syncJs)
#   --deploy          relance le serveur sans reconstruire
#   --launch          construit, déploie et ouvre la page dans Chromium
#   --stop            arrête le serveur lancé par ce script
#   --status          état du serveur (PID, URL, santé)
#   --logs            affiche la fin du journal du serveur
#   --open            ouvre la page dans Chromium sans redémarrer
#   --help            cette aide
#
# Options de test de déploiement :
#   --port N          port du serveur (défaut : 8081)
#   --nisma-url URL   pointe /nisma.json vers cette URL d'éditeur PAUL/NISMA sans
#                     modifier le fichier suivi web/webroot/nisma.json (surcharge de
#                     serve.py pour tester PAUL statique 8080, service 5080, etc.)
#   --no-php          ne pas démarrer le service PHP local (signalement de bugs)
#   --no-build        avec --launch : ne pas reconstruire avant de déployer
#
# Exemples :
#   ./launch.sh                                  # build + serveur 8081
#   ./launch.sh --launch                         # build + déploie + Chromium
#   ./launch.sh --deploy --nisma-url http://localhost:8080/   # NF face à PAUL statique
#   ./launch.sh --deploy --nisma-url http://localhost:5080/   # NF face au service local
#   ./launch.sh --status | --logs | --stop
#
# Variables : CHROMIUM ; port via NF_PORT.
if [ -z "${BASH_VERSION:-}" ]; then
  exec bash "$0" "$@"
fi
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ACTION="default"
PORT="${NF_PORT:-8081}"
NISMA_URL_OVERRIDE=""
NO_PHP=0
DO_BUILD=1
DO_DEPLOY=1
DO_OPEN=0

die() { printf 'launch: erreur : %s\n' "$*" >&2; exit 1; }
log() { printf 'launch: %s\n' "$*"; }

usage() {
  sed -n '2,31p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [ $# -gt 0 ]; do
  case "$1" in
    --build)   ACTION="build";  DO_BUILD=1; DO_DEPLOY=0; DO_OPEN=0 ;;
    --deploy)  ACTION="deploy"; DO_BUILD=0; DO_DEPLOY=1; DO_OPEN=0 ;;
    --launch)  ACTION="launch"; DO_BUILD=1; DO_DEPLOY=1; DO_OPEN=1 ;;
    --stop)    ACTION="stop" ;;
    --status)  ACTION="status" ;;
    --logs)    ACTION="logs" ;;
    --open)    ACTION="open" ;;
    --no-php)  NO_PHP=1 ;;
    --no-build) DO_BUILD=0 ;;
    --port)
      [ $# -ge 2 ] || die "--port attend un numéro"
      PORT="$2"; shift ;;
    --nisma-url)
      [ $# -ge 2 ] || die "--nisma-url attend une URL"
      NISMA_URL_OVERRIDE="$2"; shift ;;
    --help|-h) usage; exit 0 ;;
    *) die "option inconnue : $1 (voir --help)" ;;
  esac
  shift
done

case "$PORT" in
  ''|*[!0-9]*) die "port invalide : $PORT" ;;
esac

RUN_DIR="${XDG_RUNTIME_DIR:-/tmp}/paul-launch-$(id -u)"
mkdir -p "$RUN_DIR"
PIDFILE="$RUN_DIR/forever.pid"
LOGFILE="$RUN_DIR/forever.log"
URL="http://localhost:$PORT/"

http_ok() {
  if command -v curl >/dev/null 2>&1; then
    curl -fsS --max-time 2 "$1" >/dev/null 2>&1
  else
    python3 - "$1" <<'PY' >/dev/null 2>&1
import sys, urllib.request
urllib.request.urlopen(sys.argv[1], timeout=2).read(1)
PY
  fi
}

server_pid() {
  if [ -f "$PIDFILE" ]; then
    pid="$(cat "$PIDFILE" 2>/dev/null || true)"
    if [ -n "${pid:-}" ] && kill -0 "$pid" 2>/dev/null; then printf '%s' "$pid"; return 0; fi
  fi
  return 1
}

stop_server() {
  if pid="$(server_pid)"; then
    log "arrêt de NetBioDyn Forever (PID $pid)"
    kill "$pid" 2>/dev/null || true
    for _ in $(seq 1 20); do kill -0 "$pid" 2>/dev/null || break; sleep 0.25; done
    if kill -0 "$pid" 2>/dev/null; then kill -9 "$pid" 2>/dev/null || true; fi
  fi
  rm -f "$PIDFILE"
}

open_browser() {
  local url="$1"
  local browser="${CHROMIUM:-}"
  if [ -z "$browser" ]; then
    for candidate in chromium chromium-browser google-chrome google-chrome-stable; do
      if command -v "$candidate" >/dev/null 2>&1; then browser="$(command -v "$candidate")"; break; fi
    done
  fi
  if [ -n "$browser" ]; then
    log "ouverture de $url dans $browser"
    nohup "$browser" --new-window "$url" >/dev/null 2>&1 &
    return 0
  fi
  if command -v xdg-open >/dev/null 2>&1; then
    log "Chromium introuvable : ouverture via xdg-open"
    nohup xdg-open "$url" >/dev/null 2>&1 &
    return 0
  fi
  log "avertissement : aucun navigateur trouvé, ouvrir $url manuellement"
}

build_web() {
  log "build NetBioDyn Forever (bundle web : jsBrowserProductionWebpack + syncJs)"
  if ! ( cd "$ROOT" && ./gradlew --offline :web:jsBrowserProductionWebpack :web:syncJs ); then
    log "build hors-ligne impossible, nouvelle tentative avec accès réseau"
    ( cd "$ROOT" && ./gradlew :web:jsBrowserProductionWebpack :web:syncJs )
  fi
  log "build NetBioDyn Forever terminé"
}

start_server() {
  command -v python3 >/dev/null 2>&1 || die "python3 introuvable"
  : > "$LOGFILE"
  local args=(serve.py --port "$PORT" --bind 127.0.0.1)
  [ "$NO_PHP" -eq 1 ] && args+=(--no-php)
  [ -n "$NISMA_URL_OVERRIDE" ] && args+=(--nisma-url "$NISMA_URL_OVERRIDE")
  ( cd "$ROOT" && exec nohup python3 "${args[@]}" ) >>"$LOGFILE" 2>&1 < /dev/null &
  echo $! > "$PIDFILE"
  local pid
  pid="$(cat "$PIDFILE")"
  for _ in $(seq 1 60); do
    if http_ok "http://localhost:$PORT/index.html"; then
      log "NetBioDyn Forever lancé (PID $pid) : $URL"
      if [ -n "$NISMA_URL_OVERRIDE" ]; then
        log "nisma.json : surchargé -> $NISMA_URL_OVERRIDE"
      elif [ -f "$ROOT/web/webroot/nisma.json" ]; then
        log "nisma.json : $(tr -d '\n' < "$ROOT/web/webroot/nisma.json")"
      fi
      return 0
    fi
    kill -0 "$pid" 2>/dev/null || break
    sleep 0.25
  done
  tail -n 30 "$LOGFILE" >&2 || true
  die "NetBioDyn Forever n'a pas répondu sur http://localhost:$PORT/index.html"
}

deploy_web() {
  stop_server
  if http_ok "http://localhost:$PORT/index.html"; then
    die "le port $PORT est déjà utilisé par un autre serveur (le libérer ou changer --port)"
  fi
  start_server
}

status_server() {
  if pid="$(server_pid)"; then
    log "NetBioDyn Forever : en cours (PID $pid) sur $URL"
    if http_ok "http://localhost:$PORT/index.html"; then log "santé : OK"; else log "santé : pas de réponse HTTP"; fi
  else
    log "NetBioDyn Forever : arrêté"
  fi
  if [ -f "$LOGFILE" ]; then log "journal : $LOGFILE"; fi
}

case "$ACTION" in
  build)
    build_web ;;
  deploy)
    deploy_web ;;
  launch)
    [ "$DO_BUILD" -eq 1 ] && build_web
    deploy_web
    open_browser "$URL" ;;
  stop)
    stop_server
    log "NetBioDyn Forever arrêté" ;;
  status)
    status_server ;;
  logs)
    if [ -f "$LOGFILE" ]; then tail -n 40 "$LOGFILE"; else log "aucun journal ($LOGFILE)"; fi ;;
  open)
    open_browser "$URL" ;;
  default)
    [ "$DO_BUILD" -eq 1 ] && build_web
    [ "$DO_DEPLOY" -eq 1 ] && deploy_web ;;
esac
