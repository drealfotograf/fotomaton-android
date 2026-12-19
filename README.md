# fotomaton-android

Fotomatón Pizarro para la tablet **POCO Pad M1 12"** (Android): cámara por USB (o la de la tablet si no hay ninguna), copia de cada foto en la tarjeta de la cámara y en la tablet, y descarga por QR desde la Wi-Fi de la tablet.

Variante del proyecto privado `drealfotograf/fotomaton` (Raspberry Pi). Diseño completo: [`docs/diseno.md`](docs/diseno.md).

## Estado: Fase 1 (cámara simulada)

| Hecho | Falta |
|---|---|
| La misma pantalla de la Raspberry dentro de un WebView, con un servidor propio en la app | Cámara USB real (Fase 2) |
| Sesión completa: inicio → plantilla → foto → QR | Cámara de la tablet (Fase 2) |
| Cada foto se guarda en la tablet (`originales`, `sesiones`, `finales`, `miniaturas`) | Wi-Fi propio de la tablet y QR de Wi-Fi (Fase 3) |
| Los móviles ajenos solo pueden ver y descargar su foto | Impresión (fuera de la primera entrega) |

**Probado:** el servidor con 8 pruebas automáticas y la pantalla real en un Chromium de escritorio (sesión completa sin errores). El APK compila (`assembleDebug`), pero **todavía no se ha ejecutado en la tablet**.

## Estructura

- `core/` — servidor (NanoHTTPD), almacén, cámara, QR. Kotlin puro, sin Android.
- `dev/` — pruebas y arranque en el ordenador (`gradle :dev:test`, `gradle :dev:run`).
- `app/` — la app Android (WebView, imágenes con `Bitmap`).
- `scripts/sync-frontend.sh` — copia la pantalla del proyecto privado.

La pantalla **no está en este repositorio** (el otro es privado): se copia con el script y queda fuera de git.

## Compilar

Hace falta el SDK de Android (Android Studio o `ANDROID_HOME`) y una copia de `fotomaton`:

```bash
scripts/sync-frontend.sh /ruta/a/fotomaton /ruta/a/python-con-sus-dependencias
./gradlew :app:assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`. Para instalarlo: copiarlo a la tablet, o `adb install -r app-debug.apk` con la depuración USB activada.

Para probar sin tablet:

```bash
./gradlew :dev:test
./gradlew :dev:run --args="dev/assets 8000"   # y abrir http://127.0.0.1:8000/
```

## Rutas del servidor

Solo desde la propia tablet (127.0.0.1): la pantalla y `/api/*`. Desde otros móviles: `/g/<id>`, `/descargar/<id>` y las imágenes de `finales` y `miniaturas`; todo lo demás da 403.
