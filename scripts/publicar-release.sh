#!/usr/bin/env bash
# Publica el APK como versión de GitHub con un enlace fijo de descarga:
#   https://github.com/drealfotograf/fotomaton-android/releases/latest/download/fotomaton-pizarro.apk
# Uso: scripts/publicar-release.sh 0.5.0     (hace falta `gh auth login` en tu ordenador)
set -euo pipefail
V="${1:?Uso: $0 <versión, p. ej. 0.5.0>}"
cd "$(dirname "$0")/.."
./gradlew :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk /tmp/fotomaton-pizarro.apk     # el nombre del archivo no cambia nunca: así el enlace es fijo
gh release create "v$V" /tmp/fotomaton-pizarro.apk --title "Fotomatón Pizarro Android $V" --notes "Instalación: ver README." --latest
echo "Enlace fijo: https://github.com/drealfotograf/fotomaton-android/releases/latest/download/fotomaton-pizarro.apk"
