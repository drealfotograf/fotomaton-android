#!/usr/bin/env bash
# Copia la pantalla del proyecto privado «fotomaton» a esta app (no se sube a GitHub: ese repositorio es privado)
# y graba las respuestas reales de /api/config y /api/status con la cámara simulada.
#
# Uso:  scripts/sync-frontend.sh /ruta/a/fotomaton [python]
#   python: intérprete con las dependencias del proyecto privado (requirements.txt); por defecto python3
set -euo pipefail
ORIGEN="${1:?Falta la ruta al repositorio fotomaton}"
PY="${2:-python3}"
AQUI="$(cd "$(dirname "$0")/.." && pwd)"
PUERTO=8765

for DEST in "$AQUI/app/src/main/assets" "$AQUI/dev/assets"; do
  rm -rf "$DEST/web"; mkdir -p "$DEST/web"
  # Fase 1: sin centro de impresión, app de la tablet del operador, PWA ni recorte con IA
  cp -r "$ORIGEN/frontend/." "$DEST/web/"
  ( cd "$DEST/web" && rm -rf vendor/mediapipe imprimir.html imprimir.css centro.html js/imprimir.js js/centro-panel.js \
      app-operador.html pwa sw.js sin-servidor.html )
  mkdir -p "$DEST/web/_datos"
done

TMP="$(mktemp -d)"
( cd "$ORIGEN/backend" && FOTOMATON_CAMERA=mock FOTOMATON_DRYRUN=1 FOTOMATON_GUEST_BASE="http://127.0.0.1:$PUERTO" \
    "$PY" -m uvicorn app:app --host 127.0.0.1 --port "$PUERTO" >"$TMP/srv.log" 2>&1 ) &
PID=$!
trap 'kill $PID 2>/dev/null || true; rm -rf "$TMP"' EXIT
for i in $(seq 1 40); do curl -sf "http://127.0.0.1:$PUERTO/api/status" -o "$TMP/status.json" && break; sleep 0.5; done
curl -sf "http://127.0.0.1:$PUERTO/api/config" -o "$TMP/config.json"
for DEST in "$AQUI/app/src/main/assets" "$AQUI/dev/assets"; do cp "$TMP/config.json" "$TMP/status.json" "$DEST/web/_datos/"; done
echo "Listo: pantalla y datos copiados."
