# Fotomatón Pizarro para Android · POCO Pad M1 12"

Fecha: 19/12/2026 · Estado: **fases 1 a 5 hechas en código (19/12/2026); nada probado todavía en la tablet ni con cámaras e impresoras reales**

Variante del proyecto privado `drealfotograf/fotomaton` (Raspberry Pi). Este repositorio es aparte: reutiliza su pantalla (`frontend/`) pero lleva su propio código.

## Qué se quiere (petición del usuario)
- Usar el fotomatón en una **POCO Pad M1 12"** (Android) conectada por USB a una cámara.
- Si **no hay ninguna cámara USB**, se puede usar **la cámara de la tablet**.
- Los invitados **descargan la foto con un QR** conectándose a la tablet.
- Cada foto se guarda **a la vez en la tarjeta de la cámara y en la tablet**.

## Decisiones (19/12/2026)
1. **App Android nativa (APK)**, no Termux ni PWA: la cámara por USB sin root solo es fiable con la API USB Host de Android, y una PWA no puede hacer de servidor para el QR.
2. **Wi-Fi propio de la tablet**: los móviles se unen a un punto de acceso creado por la tablet (sin internet). Dos QR: Wi-Fi y foto.
3. La **pantalla es la misma** que la de la Raspberry (`frontend/`), dentro de un WebView a pantalla completa. No se reescribe el diseño.

## Arquitectura
```
APK (Kotlin)
├─ WebView a pantalla completa  → http://127.0.0.1:8000  (frontend/ empaquetado en assets)
├─ Servidor HTTP embebido        → mismas rutas /api/* que usa la pantalla
│    · local (127.0.0.1): todo
│    · invitados (IP del hotspot): SOLO /g/<id>, /d/<id>/<formato>, miniaturas y descargas
├─ Módulo cámara (USB Host)      → liveview, captura, copia a tarjeta, descarga a la tablet
├─ Módulo Wi-Fi                  → LocalOnlyHotspot + QR «WIFI:T:WPA;S:…;P:…;;»
└─ Almacén                       → /Android/data/<app>/files/Fotomaton/<AAAA_mm_dd_evento>/
                                   (+ copia opcional a Descargas/Galería con MediaStore)
```
Reutilización del servidor: **spike de Fase 1** con Chaquopy (Python dentro del APK) para llevar `backend/app.py` casi tal cual y dejar en Kotlin solo cámara, Wi-Fi y almacén. Si no arranca FastAPI/Pillow/pydantic allí, se reescribe en Kotlin solo el subconjunto necesario (capturar, liveview, `/api/final`, `/g/`, ajustes, estado).

## Cámara
- **libgphoto2 + libusb compilados para Android (JNI)**, abriendo el dispositivo con el descriptor que da `UsbManager` (`libusb_wrap_sys_device`). Reutiliza lo ya hecho en `camera.py` (perfiles 5D IV / R6 II / R5 II, `capturetarget`, JPEG «M», viewfinder).
- Alternativa si la compilación da problemas: PTP propio en Kotlin con las extensiones de Canon (más trabajo, menos modelos).
- **Copia en la cámara:** `capturetarget = Memory card` (ya existe como `guardar_tarjeta`): la foto queda en la tarjeta y no se borra.
- **Copia en la tablet:** tras cada captura se baja el original a `originales/` y se guarda la final en `finales/` (escritura atómica, como en 1.21.0).
- Permiso USB: filtro `device_filter.xml` para Canon (vendor 0x04A9) para que Android abra la app al conectar y recuerde el permiso.

## Cámara de la tablet (reserva)
Igual que la webcam de reserva de la Raspberry (1.48.0), con la cámara de la tablet (CameraX).
- Ajustes → Cámara → «Cámara a usar»: **Automática** (por defecto: USB si está, si no la de la tablet), «Solo la USB» o «Solo la tablet».
- Frontal o trasera a elegir; **frontal por defecto** (propuesta, el usuario aún no ha elegido): el invitado se ve. Vista en directo en espejo, foto sin espejo.
- Aviso al operador mientras se use («cámara de reserva»). Al conectar la cámara USB se vuelve a ella solo cuando no haya nadie en la pantalla.
- La foto se guarda siempre en la tablet; la copia en tarjeta solo existe con la cámara USB.
- Calidad menor que la de la Canon (límite conocido). Sin autoenfoque por USB ni flash externo.

## Descarga con QR en la tablet
- Android **no permite elegir SSID/clave** del hotspot (LocalOnlyHotspot da nombre y clave aleatorios, necesita permiso de ubicación/«dispositivos Wi-Fi cercanos») ni portal cautivo. Por eso: QR de Wi-Fi al empezar el evento (y siempre visible en el inicio) y QR de la foto con `http://<IP del hotspot>:8000/g/<id>` en la pantalla final.
- Las páginas del móvil (`guest.py`, `idiomas.py`) se reutilizan; la IP se detecta de la interfaz del hotspot.
- Aviso al operador si la tablet pierde el hotspot (alerta como `camara`, `disco`).

## Fuera de la primera entrega
Impresión (habría que usar el servicio de impresión de Android), centro de impresión, mensajes de vídeo, recorte con IA, galería R2, tablets vinculadas.

## Fases
| Fase | Resultado | Cómo se prueba |
|---|---|---|
| 1 ✅ | APK con WebView + servidor + cámara simulada, mismas pantallas, foto final guardada en la tablet. Hecho con servidor Kotlin (NanoHTTPD): Chaquopy no es viable aquí (sus paquetes están en un host no permitido). Verificado en ordenador; **falta ejecutarlo en la tablet** | emulador/tablet |
| 2 ✅ | Cámara de la tablet (Camera2) como reserva y Canon EOS por USB con el protocolo PTP escrito en Kotlin (imagen en directo, disparo, foto en la tarjeta y copia en la tablet). Probado solo contra una cámara EOS simulada | Canon + POCO Pad |
| 3 ✅ | Wi-Fi propia (LocalOnlyHotspot), dos QR en la pantalla final (Wi-Fi y foto). Sin probar en la tablet | 2 móviles |
| 4 ✅ | Ajustes del operador con PIN, evento, estado, avisos de disco/batería/Wi-Fi/cámara y prueba general. Actualización: instalar el APK encima (sin descarga automática, decisión) | evento real |
| 5 ✅ | Impresión con la ventana de impresión de Android (SELPHY con Canon Print Service, impresoras de red con Mopria). DNP DS620 y Fuji ASK por USB no son posibles desde Android | impresora real |

## Riesgos / por confirmar con la tablet
- Que el USB-C de la POCO Pad M1 dé corriente suficiente a la cámara (conviene alimentar la cámara con batería simulada/DC) y haga OTG.
- Que el hotspot local funcione con la Wi-Fi de la tablet apagada o con otra Wi-Fi a la vez (depende del fabricante).
- Modelo exacto de cámara (la R5 II sigue sin confirmarse en libgphoto2).
- **No hay SDK de Android en el entorno de Claude**: el APK se compila en el ordenador del usuario o en GitHub Actions; nada de esto está probado todavía.
