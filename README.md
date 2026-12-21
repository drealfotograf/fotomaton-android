# fotomaton-android

Fotomatón Pizarro para la tablet **POCO Pad M1 12"** (Android): cámara por USB (o la de la tablet si no hay ninguna), copia de cada foto en la tarjeta de la cámara y en la tablet, y descarga por QR desde la Wi-Fi de la tablet.

Variante del proyecto privado `drealfotograf/fotomaton` (Raspberry Pi). Diseño completo: [`docs/diseno.md`](docs/diseno.md).

## Estado: Fase 5 (impresión)

| Hecho | Falta |
|---|---|
| La misma pantalla de la Raspberry dentro de un WebView, con un servidor propio en la app | Descarga automática de versiones nuevas (decisión: no; ver «Instalar y actualizar») |
| Sesión completa: inicio → plantilla → foto → QR | |
| Cada foto se guarda en la tablet (`originales`, `sesiones`, `finales`, `miniaturas`) | Impresión directa sin ventana (Android no lo permite con estas impresoras) |
| Cámara de la tablet (Camera2) como reserva si no hay cámara USB; elección en `/android` (5 toques en la esquina superior izquierda) | |
| Wi-Fi propia de la tablet (punto de acceso local de Android): en la pantalla final salen **dos QR**, 1 · conectar a la Wi-Fi y 2 · abrir la foto | |
| **Ajustes del operador** (5 toques en la esquina superior izquierda): PIN de 6–12 cifras (5 fallos = 60 s de bloqueo), nombre y fecha del evento (carpeta nueva `AAAA_mm_dd_nombre`), cámara, estado y **prueba general** (foto real, velocidad de guardado, Wi-Fi, espacio, batería) | |
| **Impresión** con la ventana de impresión de Android: el botón «Imprimir» de la pantalla final abre esa ventana (impresora, papel y copias) y la foto va al servicio de impresión instalado en la tablet; la pantalla muestra «imprimiendo» y «lista» según el trabajo de Android. Se puede quitar el botón en los ajustes | |
| **Avisos** en la pantalla: cámara desconectada o de reserva, Wi-Fi propia caída, poco espacio (<1,5 GB; <300 MB = error) y batería baja (<20 %) | |
| Cámara Canon EOS por USB (protocolo PTP escrito en Kotlin): foto que se queda en la tarjeta de la cámara y se copia a la tablet | |

**Wi-Fi propia — límites de Android:** el nombre y la clave los pone el sistema al azar (cambian en cada arranque); no da internet a los móviles; necesita el permiso de ubicación y la ubicación del sistema encendida; algunos equipos no permiten crearla si la tablet está conectada a una Wi-Fi o con el punto de acceso normal encendido. Si falla, sale un aviso y los invitados solo pueden abrir la foto si están en la misma Wi-Fi que la tablet.

**Probado:** servidor, selección de cámara y protocolo Canon con 23 pruebas automáticas (el protocolo, contra una cámara EOS *simulada*), y la pantalla real en un Chromium de escritorio. El APK compila, pero **ni la cámara de la tablet ni la Canon por USB se han probado todavía con aparatos reales**: el primer ensayo real puede necesitar ajustes (la app escribe el registro en `logcat`, etiquetas `Fotomaton/USB` y `Fotomaton/Canon`).

## Impresión: qué hace falta en la tablet

La app no habla con las impresoras: se las pasa a Android. Cada impresora necesita su **servicio de impresión** en la tablet (Ajustes de Android → Impresión):

- **Canon SELPHY CP1500:** servicio *Canon Print Service* (de Play Store) con la SELPHY en la misma red que la tablet o en su modo directo. No puede estar en la Wi-Fi propia de la tablet (esa red no admite que la tablet se conecte a otra a la vez en muchos equipos).
- **Impresoras de red normales:** el servicio *Mopria* o el del fabricante.
- **DNP DS620 / Fuji ASK por USB:** Android no las maneja (no hay servicio de impresión para ellas). Para esas haría falta el fotomatón con Raspberry o un servidor de impresión.

Cada vez hay que confirmar en la ventana de Android (elegir impresora y pulsar «Imprimir»): es una limitación del sistema, no se puede imprimir sin ventana. Las copias se eligen en esa ventana. **Sin probar con ninguna impresora real.**

## Antes de la primera prueba en Xiaomi / MIUI (por ejemplo Xiaomi Pad 5)

Las tablets de Xiaomi cierran apps y quitan permisos por su cuenta. Antes del evento:

1. **Batería:** Ajustes → Apps → Fotomatón Pizarro → Ahorro de batería → *Sin restricciones*. Activar también *Inicio automático* si aparece.
2. **Permisos:** en la misma pantalla, dar a mano **Cámara** y **Ubicación** («mientras se usa la app»). Si la ventana no salió sola, es normal en MIUI.
3. **OTG:** Ajustes → Ajustes adicionales → *Conexión OTG* activada (en algunos modelos se apaga sola tras unos minutos sin uso). Al enchufar la Canon debe salir el permiso de USB: marcar «usar siempre».
4. **Ubicación del sistema encendida** (la pide Android para crear la Wi-Fi propia) y **punto de acceso normal apagado**.
5. **Wi-Fi:** si la tablet está conectada a otra Wi-Fi y la propia no arranca, desconectarla de esa red (el aviso de los ajustes del operador lo indica).
6. **Cámara:** alimentarla con su propia batería o adaptador de corriente; la tablet puede no dar corriente suficiente por USB-C. Usar un cable de datos bueno y probar en el puerto de la tablet sin hub.
7. **Pantalla:** quitar el bloqueo y el apagado automático de pantalla (la app ya la mantiene encendida, pero MIUI puede forzar el bloqueo).
8. Hacer la **prueba general** en los ajustes del operador (5 toques en la esquina superior izquierda) antes de abrir al público.

Si algo falla, mandar el registro (`adb logcat -s Fotomaton/USB Fotomaton/Canon Fotomaton/Wifi`) y el modelo exacto de tablet.

## Instalar con un enlace (sin complicaciones)

Enlace fijo, siempre a la última versión (para ponerlo en tu app de gestión, en un QR o enviarlo por mensaje):

```
https://github.com/drealfotograf/fotomaton-android/releases/latest/download/fotomaton-pizarro.apk
```

Desde la tablet: abrir el enlace → Descargar → Abrir. Android pide **una sola vez** permitir instalar apps desde ese navegador (botón «Ajustes» → activar), y puede mostrar el aviso de Play Protect («app no verificada»): «Instalar de todos modos». Android **no permite** instalar sin esos avisos ni de forma silenciosa desde un enlace; es una protección del sistema. Para publicar una versión nueva: `scripts/publicar-release.sh X.Y.Z`.

## Instalar y actualizar

1. En la tablet: Ajustes → Seguridad → permitir instalar apps de esta fuente (el navegador o el gestor de archivos desde el que abras el APK).
2. Abrir el APK e instalar. Al abrir la app, aceptar **Cámara** y **Ubicación** (Android la exige para crear la Wi-Fi propia) y, con la Canon enchufada, el permiso de **USB** (marcar «usar siempre»).
3. Para actualizar, instalar el APK nuevo encima: se conservan ajustes y fotos. Si Android dice que no se puede actualizar (firma distinta), habría que desinstalar, y **al desinstalar se borran las fotos**: cópialas antes de la carpeta `Android/data/es.pizarro.fotomaton/files/Fotomaton`.
4. No hay descarga automática de versiones: la tablet no tiene por qué tener internet en el evento y no queremos claves ni accesos en la app.

Las fotos están en `Android/data/es.pizarro.fotomaton/files/Fotomaton/<evento>/` (originales, sesiones, finales, miniaturas; las de la prueba general en `pruebas/`).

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
