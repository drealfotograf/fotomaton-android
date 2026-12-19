# fotomaton-android

Fotomatón Pizarro para la tablet **POCO Pad M1 12"** (Android): cámara por USB (o la de la tablet si no hay ninguna), copia de cada foto en la tarjeta de la cámara y en la tablet, y descarga por QR desde la Wi-Fi de la tablet.

Variante del proyecto privado `drealfotograf/fotomaton` (Raspberry Pi). Diseño completo: [`docs/diseno.md`](docs/diseno.md).

## Estado: Fase 3 (Wi-Fi propia y dos QR)

| Hecho | Falta |
|---|---|
| La misma pantalla de la Raspberry dentro de un WebView, con un servidor propio en la app | Ajustes del operador con PIN, avisos y actualización (Fase 4) |
| Sesión completa: inicio → plantilla → foto → QR | |
| Cada foto se guarda en la tablet (`originales`, `sesiones`, `finales`, `miniaturas`) | Impresión (fuera de la primera entrega) |
| Cámara de la tablet (Camera2) como reserva si no hay cámara USB; elección en `/android` (5 toques en la esquina superior izquierda) | |
| Wi-Fi propia de la tablet (punto de acceso local de Android): en la pantalla final salen **dos QR**, 1 · conectar a la Wi-Fi y 2 · abrir la foto | |
| Cámara Canon EOS por USB (protocolo PTP escrito en Kotlin): foto que se queda en la tarjeta de la cámara y se copia a la tablet | |

**Wi-Fi propia — límites de Android:** el nombre y la clave los pone el sistema al azar (cambian en cada arranque); no da internet a los móviles; necesita el permiso de ubicación y la ubicación del sistema encendida; algunos equipos no permiten crearla si la tablet está conectada a una Wi-Fi o con el punto de acceso normal encendido. Si falla, sale un aviso y los invitados solo pueden abrir la foto si están en la misma Wi-Fi que la tablet.

**Probado:** servidor, selección de cámara y protocolo Canon con 23 pruebas automáticas (el protocolo, contra una cámara EOS *simulada*), y la pantalla real en un Chromium de escritorio. El APK compila, pero **ni la cámara de la tablet ni la Canon por USB se han probado todavía con aparatos reales**: el primer ensayo real puede necesitar ajustes (la app escribe el registro en `logcat`, etiquetas `Fotomaton/USB` y `Fotomaton/Canon`).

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
