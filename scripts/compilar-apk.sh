#!/usr/bin/env bash
# Compila el APK con la firma definitiva y comprueba que es la de siempre.
# La firma se busca en ~/.fotomaton-firma o en la carpeta de FOTOMATON_FIRMA. Uso: scripts/compilar-apk.sh
set -euo pipefail
cd "$(dirname "$0")/.."
HUELLA="bc0dbf295b386d3373a8f05220a4d50954d6533cc9ae9f6c583d9f1c6e163170"   # huella pública del certificado (no es secreta)
FIRMA="${FOTOMATON_FIRMA:-$HOME/.fotomaton-firma}"
[ -f "$FIRMA/firma.properties" ] || { echo "Falta la firma en $FIRMA (sin ella las tablets no podrían actualizarse)."; exit 1; }
SDK="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null)}"
FIRMADOR=$(ls "$SDK"/build-tools/*/apksigner | sort -V | tail -1)
GRADLE=./gradlew; [ -x ./gradlew ] || GRADLE=gradle; "${GRADLE_CMD:-$GRADLE}" :app:assembleRelease -q
APK=app/build/outputs/apk/release/app-release.apk
"$FIRMADOR" verify --print-certs "$APK" | grep -q "SHA-256 digest: $HUELLA" || { echo "¡La firma no es la definitiva! No instales este APK."; exit 1; }
echo "Listo: $APK (firma definitiva comprobada)"
echo "Cópialo en pizarro-backoffice/descargas/fotomaton-pizarro.apk. No lo publiques en GitHub en público."
