package es.pizarro.fotomaton

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response.Status
import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Servidor del fotomatón en la tablet. Habla el mismo «idioma» (rutas /api/…) que el servidor de la Raspberry,
 * así la pantalla (`frontend/`) funciona sin cambios.
 *
 *  · Desde la propia tablet (127.0.0.1): todo.
 *  · Desde otros móviles (invitados): solo su foto (/g, /descargar y las imágenes de finales/miniaturas).
 */
class Servidor(
    puerto: Int,
    private val recursos: Recursos,
    almacenInicial: Almacen,
    private val camara: Camara,
    private val imagenes: Imagenes,
    private val config: JsonObject,
    private val estadoBase: JsonObject,
    /** Dirección que ven los móviles de los invitados (Fase 3: IP del punto de acceso de la tablet). */
    private val baseInvitados: () -> String,
    private val ajustes: Ajustes = AjustesMemoria(),
    private val version: String = "android-0.5.0",
    /** Wi-Fi propia de la tablet para los invitados (Fase 3). */
    private val red: RedInvitados = SinRed,
    private val sistema: Sistema = SistemaNulo,
    private val impresion: Impresion = SinImpresion,
    /** Crea la carpeta de un evento nuevo (cuando el operador cambia el nombre). */
    private val crearAlmacen: (String) -> Almacen = { Almacen(almacenInicial.carpeta.parentFile, it) },
    private val reloj: () -> Long = System::currentTimeMillis,
    /** Quién es «la tablet». Por defecto, quien se conecta desde 127.0.0.1; las pruebas lo cambian. */
    private val esLocal: (IHTTPSession) -> Boolean = { ipEsLocal(it.remoteIpAddress) },
) : NanoHTTPD(puerto) {

    private val json = Json { prettyPrint = false }
    private val aleatorio = SecureRandom()
    private val nombreEvento = config["event"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull ?: "Fotomatón"

    @Volatile private var ultimaFoto: String? = null
    @Volatile private var almacen: Almacen = almacenInicial
    private val operador = Operador(ajustes, reloj)
    private val arranque = reloj()
    init { ajustes.leer(ClavesAjustes.EVENTO_NOMBRE)?.takeIf { it.isNotBlank() }?.let { almacen = crearAlmacen(it) } }

    override fun serve(s: IHTTPSession): Response = try {
        val local = esLocal(s)
        val ruta = s.uri.substringBefore('?')
        val m = s.method
        when {
            // —— invitados y local ——
            m == Method.GET && ruta.startsWith("/g/") -> pagina(ruta.removePrefix("/g/"))
            m == Method.GET && ruta.startsWith("/descargar/") -> descargar(ruta.removePrefix("/descargar/"))
            m == Method.GET && ruta.startsWith("/media/") -> media(ruta.removePrefix("/media/"), local)
            // —— el resto solo desde la tablet ——
            !local -> { if (m == Method.POST || m == Method.PUT) runCatching { s.parseBody(HashMap()) }; texto(Status.FORBIDDEN, "No disponible") }   // se lee el cuerpo para no estropear la conexión
            m == Method.GET && ruta == "/api/config" -> jsonResp(configActual())
            m == Method.GET && ruta == "/api/status" -> jsonResp(estadoActual())
            m == Method.GET && ruta == "/api/reposo" -> jsonResp(buildJsonObject { putJsonArray("fotos") {} })
            m == Method.GET && ruta == "/android-extra.js" -> newFixedLengthResponse(Status.OK, "text/javascript; charset=utf-8", ScriptAndroid.js)
            m == Method.GET && ruta == "/api/android/wifi" && local -> wifiJson()
            m == Method.GET && ruta == "/android" -> newFixedLengthResponse(Status.OK, "text/html; charset=utf-8", PaginaAndroid.html)
            m == Method.GET && ruta == "/api/android/sesion" && local -> jsonResp(buildJsonObject { put("pin_definido", operador.definido()) })
            m == Method.POST && ruta == "/api/android/login" && local -> entrar(s)
            ruta.startsWith("/api/android/") && m != Method.GET && ruta != "/api/android/login" && !(local && operador.llaveValida(s.headers["x-token"])) -> {
                runCatching { s.parseBody(HashMap()) }
                jsonResp(buildJsonObject { put("detail", "Hace falta el PIN") }, Status.FORBIDDEN)
            }
            m == Method.GET && ruta in setOf("/api/android/camara", "/api/android/estado") && !(local && operador.llaveValida(s.headers["x-token"])) ->
                jsonResp(buildJsonObject { put("detail", "Hace falta el PIN") }, Status.FORBIDDEN)
            m == Method.GET && ruta == "/api/android/estado" -> estadoOperador()
            m == Method.POST && ruta == "/api/android/evento" -> cambiarEvento(s)
            m == Method.POST && ruta == "/api/android/prueba" -> pruebaGeneral()
            m == Method.POST && ruta == "/api/android/pin" -> cambiarPin(s)
            m == Method.GET && ruta == "/api/android/camara" -> jsonResp(buildJsonObject {
                put("modo", ModoCamara.de(ajustes.leer(ClavesAjustes.MODO_CAMARA)).clave)
                put("lente", ajustes.leer(ClavesAjustes.LENTE_TABLET) ?: "frontal"); put("camera", camara.estado())
            })
            m == Method.POST && ruta == "/api/android/camara" -> ajustarCamara(s)
            m == Method.GET && ruta == "/api/liveview" -> liveview()
            m == Method.GET && ruta == "/api/print/estado" -> estadoImpresion(s.parameters["id"]?.firstOrNull())
            m == Method.POST && ruta == "/api/print" -> imprimir(s)
            m == Method.POST && ruta == "/api/android/impresion" -> { val (c, _) = cuerpo(s); ajustes.guardar(ClavesAjustes.IMPRESION, if (c["on"] == "0") "no" else "si"); jsonResp(buildJsonObject { put("ok", true) }) }
            m == Method.POST && ruta == "/api/capture" -> capturar(s)
            m == Method.POST && ruta == "/api/final" -> finalizar(s)
            m == Method.GET && ruta.startsWith("/api/share/") -> compartir(ruta.removePrefix("/api/share/"))
            m == Method.POST && ruta in vacias -> jsonResp(buildJsonObject {})
            ruta.startsWith("/api/") -> jsonResp(buildJsonObject { put("detail", "No disponible en la versión Android") }, Status.NOT_FOUND)
            m == Method.GET -> estatico(ruta)
            else -> texto(Status.METHOD_NOT_ALLOWED, "No")
        }
    } catch (e: CamaraError) {
        jsonResp(buildJsonObject { put("detail", e.message ?: "Error de cámara") }, Status.SERVICE_UNAVAILABLE)
    } catch (e: Exception) {
        System.err.println("Error en ${s.uri}: $e")
        jsonResp(buildJsonObject { put("detail", "Error interno") }, Status.INTERNAL_ERROR)
    }

    // ———————————————— datos ————————————————

    private fun impresionActiva() = impresion.disponible() && ajustes.leer(ClavesAjustes.IMPRESION) != "no"

    private fun eventoActual(): JsonObject {
        val ev = config["event"] as? JsonObject ?: JsonObject(emptyMap())
        val n = ajustes.leer(ClavesAjustes.EVENTO_NOMBRE)?.takeIf { it.isNotBlank() }; val st = ajustes.leer(ClavesAjustes.EVENTO_SUBTITULO)
        return JsonObject(ev + listOfNotNull(n?.let { "name" to JsonPrimitive(it) }, st?.let { "subtitle" to JsonPrimitive(it) }))
    }

    private fun configActual() = JsonObject(config + mapOf(
        "event" to eventoActual(),
        "guest_base" to JsonPrimitive(baseInvitados()),
        "printer" to buildJsonObject { put("enabled", impresionActiva()); put("max_copies", 1) },
    ))

    private fun estadoActual(): JsonObject {
        val net = (estadoBase["net"] as? JsonObject ?: JsonObject(emptyMap()))
        return JsonObject(estadoBase + mapOf(
            "camera" to camara.estado(),
            "alertas" to alertasCamara(),
            "printer" to buildJsonObject { put("available", false); put("name", ""); put("state", "Sin impresora (Android)") },
            "storage" to JsonPrimitive(almacen.carpeta.absolutePath),
            "net" to JsonObject(net + ("base" to JsonPrimitive(baseInvitados()))),
            "version" to JsonPrimitive(version),
        ))
    }

    /** Mismos avisos que la Raspberry: cámara de reserva o cámara desconectada. */
    private fun alertasCamara(): JsonArray {
        val r = red.estado()
        val e = camara.estado()
        val conectada = e["connected"]?.jsonPrimitive?.booleanOrNull == true
        val reserva = e["reserva"]?.jsonPrimitive?.booleanOrNull == true
        return buildJsonArray {
            if (r.error != null) add(buildJsonObject { put("id", "wifi"); put("nivel", "aviso"); put("titulo", "Sin Wi-Fi propia de la tablet")
                put("detalle", r.error + " Los invitados solo podrán abrir su foto si están en la misma Wi-Fi que la tablet.") })
            val libre = almacen.carpeta.usableSpace / 1_000_000
            if (libre < 300) add(buildJsonObject { put("id", "disco"); put("nivel", "error"); put("titulo", "Casi sin espacio en la tablet"); put("detalle", "Quedan $libre MB. Libera espacio antes de seguir.") })
            else if (libre < 1500) add(buildJsonObject { put("id", "disco"); put("nivel", "aviso"); put("titulo", "Poco espacio en la tablet"); put("detalle", "Quedan $libre MB.") })
            val bat = sistema.bateria()
            if (bat != null && !sistema.cargando() && bat < 20) add(buildJsonObject { put("id", "bateria"); put("nivel", if (bat < 10) "error" else "aviso")
                put("titulo", "Batería baja ($bat %)"); put("detalle", "Conecta el cargador de la tablet.") })
            if (!conectada) add(buildJsonObject { put("id", "camara"); put("nivel", "error"); put("titulo", "Cámara desconectada")
                put("detalle", "Conecta la cámara por USB, enciéndela y acepta el permiso en la tablet; o activa la cámara de la tablet.") })
            else if (reserva) add(buildJsonObject { put("id", "camara_reserva"); put("nivel", "aviso"); put("titulo", "Se está usando la cámara de la tablet")
                put("detalle", "No hay cámara USB conectada. Las fotos salen con la cámara de la tablet y con menos calidad; no hay copia en tarjeta.") })
        }
    }

    // ———————————————— cámara y fotos ————————————————

    private fun liveview(): Response {
        val flujo = object : InputStream() {
            private var buf = ByteArray(0); private var pos = 0
            override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= buf.size) {
                    val jpg = try { camara.vista() } catch (e: CamaraError) { Thread.sleep(1000); return 0 }
                    val cab = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpg.size}\r\n\r\n".toByteArray()
                    buf = cab + jpg + "\r\n".toByteArray(); pos = 0
                    Thread.sleep(100)
                }
                val n = minOf(len, buf.size - pos)
                System.arraycopy(buf, pos, b, off, n); pos += n
                return n
            }
        }
        return newChunkedResponse(Status.OK, "multipart/x-mixed-replace; boundary=frame", flujo).also { it.addHeader("Cache-Control", "no-store") }
    }

    private fun cuerpo(s: IHTTPSession): Pair<Map<String, String>, Map<String, String>> {
        val ficheros = HashMap<String, String>()
        s.parseBody(ficheros)
        val campos = s.parameters.mapValues { it.value.firstOrNull() ?: "" }
        return campos to ficheros
    }

    private fun ajustarCamara(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        c["modo"]?.let { if (ModoCamara.entries.any { m -> m.clave == it }) ajustes.guardar(ClavesAjustes.MODO_CAMARA, it) }
        c["lente"]?.let { if (it == "frontal" || it == "trasera") ajustes.guardar(ClavesAjustes.LENTE_TABLET, it) }
        return jsonResp(buildJsonObject { put("ok", true) })
    }

    private fun capturar(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        val sesion = c["session"] ?: return texto(Status.BAD_REQUEST, "sesión inválida")
        if (!sesion.replace("-", "").all { it.isLetterOrDigit() } || sesion.isEmpty()) return texto(Status.BAD_REQUEST, "sesión inválida")
        val disparo = c["shot"]?.toIntOrNull() ?: return texto(Status.BAD_REQUEST, "disparo inválido")
        val nombre = "${marca()}_${sesion.take(8)}_$disparo.jpg"
        val original = File(almacen.sub("originales"), nombre)
        camara.capturar(original)                       // la tablet guarda el original (y la cámara su copia en tarjeta)
        imagenes.reducir(original, File(almacen.sub("sesiones"), nombre), 2400, 92)
        return jsonResp(buildJsonObject { put("original", "/media/originales/$nombre"); put("work", "/media/sesiones/$nombre") })
    }

    // ———————————————— operador (PIN, evento, prueba) ————————————————

    private fun entrar(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        return when (val r = operador.entrar(c["pin"] ?: "")) {
            is Operador.Res.Ok -> jsonResp(buildJsonObject { put("token", r.llave) })
            is Operador.Res.Bloqueado -> jsonResp(buildJsonObject { put("detail", "Demasiados intentos. Espera ${r.seg} s.") }, Status.TOO_MANY_REQUESTS)
            Operador.Res.Invalido -> jsonResp(buildJsonObject { put("detail", "El PIN nuevo debe tener entre 6 y 12 cifras.") }, Status.BAD_REQUEST)
            Operador.Res.Mal -> jsonResp(buildJsonObject { put("detail", "PIN incorrecto") }, Status.FORBIDDEN)
        }
    }

    private fun cambiarPin(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        return if (operador.cambiar(c["actual"] ?: "", c["nuevo"] ?: "")) jsonResp(buildJsonObject { put("ok", true) })
        else jsonResp(buildJsonObject { put("detail", "El PIN actual no es correcto o el nuevo no vale (6 a 12 cifras).") }, Status.BAD_REQUEST)
    }

    private fun cambiarEvento(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        val nombre = (c["nombre"] ?: "").trim().take(60)
        if (nombre.isEmpty()) return jsonResp(buildJsonObject { put("detail", "Escribe el nombre del evento") }, Status.BAD_REQUEST)
        ajustes.guardar(ClavesAjustes.EVENTO_NOMBRE, nombre); ajustes.guardar(ClavesAjustes.EVENTO_SUBTITULO, (c["subtitulo"] ?: "").trim().take(80))
        almacen = crearAlmacen(nombre)        // carpeta nueva: AAAA_mm_dd_<nombre>
        return jsonResp(buildJsonObject { put("ok", true); put("carpeta", almacen.carpeta.name) })
    }

    private fun contar(sub: String) = almacen.sub(sub).listFiles { f -> f.isFile && !f.name.startsWith(".") && f.extension == "jpg" }?.size ?: 0

    private fun estadoOperador(): Response {
        val r = red.estado(); val e = eventoActual()
        return jsonResp(buildJsonObject {
            put("version", version); put("minutos_encendida", (reloj() - arranque) / 60000)
            put("evento", e["name"] ?: JsonNull); put("subtitulo", e["subtitle"] ?: JsonNull); put("carpeta", almacen.carpeta.absolutePath)
            put("fotos", contar("finales")); put("originales", contar("originales"))
            put("libre_mb", almacen.carpeta.usableSpace / 1_000_000)
            sistema.bateria()?.let { put("bateria", it) }; put("cargando", sistema.cargando())
            put("impresion", buildJsonObject { put("disponible", impresion.disponible()); put("activa", impresionActiva()) })
            put("wifi", buildJsonObject { put("activa", r.activa); put("ssid", r.ssid); put("error", r.error ?: "") })
            put("camera", camara.estado()); put("alertas", alertasCamara())
        })
    }

    /** Recorre lo que hace un invitado: foto real, escritura en disco, Wi-Fi, espacio y batería. Las fotos de prueba van a `pruebas/` y no cuentan. */
    private fun pruebaGeneral(): Response {
        val pasos = ArrayList<JsonObject>()
        fun paso(n: String, ok: Boolean, d: String) = pasos.add(buildJsonObject { put("paso", n); put("ok", ok); put("detalle", d) })
        val dir = File(almacen.carpeta, "pruebas").also { it.mkdirs() }
        val t0 = reloj()
        try {
            val f = File(dir, "prueba_${marca()}.jpg"); camara.capturar(f)
            val seg = (reloj() - t0) / 1000.0
            paso("Foto con la cámara", f.length() > 1000, "%.1f s, %d KB (%s)".format(seg, f.length() / 1024, camara.estado()["model"]?.jsonPrimitive?.contentOrNull ?: "cámara"))
            val t1 = reloj(); almacen.escribirAtomico(File(dir, "velocidad.tmp"), ByteArray(5_000_000) { it.toByte() }); File(dir, "velocidad.tmp").delete()
            val ms = maxOf(1, reloj() - t1); paso("Guardado en la tablet", ms < 4000, "5 MB en $ms ms")
        } catch (e: Exception) { paso("Foto con la cámara", false, e.message ?: "falló") }
        val r = red.estado(); paso("Wi-Fi propia de la tablet", r.activa, if (r.activa) "${r.ssid} (${r.ip ?: "sin IP"})" else (r.error ?: "apagada"))
        val libre = almacen.carpeta.usableSpace / 1_000_000; paso("Espacio libre", libre >= 1500, "$libre MB")
        sistema.bateria()?.let { paso("Batería", it >= 30 || sistema.cargando(), "$it %" + if (sistema.cargando()) " (cargando)" else "") }
        return jsonResp(buildJsonObject { putJsonArray("pasos") { pasos.forEach { add(it) } }; put("ok", pasos.all { it["ok"]!!.jsonPrimitive.boolean }) })
    }

    private fun estadoImpresion(id: String?): Response {
        val e = if (id != null) impresion.estado(File(id).name) else EstadoImpresion("ninguna")
        return jsonResp(buildJsonObject {
            put("impresora_ok", e.estado != "problema"); put("problema", e.problema?.let { JsonPrimitive(it) } ?: JsonNull)
            put("en_cola", if (e.estado == "imprimiendo") 1 else 0); put("segundos_copia", 0)
            put("estado", e.estado); put("maximo", 1); put("restantes", JsonNull); put("limite_tipo", JsonNull)
            put("delante", 0); put("eta", if (e.estado == "imprimiendo") 45 else 0)
        })
    }

    private fun imprimir(s: IHTTPSession): Response {
        val (c, _) = cuerpo(s)
        val id = File(c["id"] ?: "").name
        val foto = File(almacen.sub("finales"), "$id.jpg")
        if (!impresionActiva()) return jsonResp(buildJsonObject { put("detail", "La impresión está desactivada") }, Status.SERVICE_UNAVAILABLE)
        if (!foto.exists()) return jsonResp(buildJsonObject { put("detail", "Foto no encontrada") }, Status.NOT_FOUND)
        impresion.imprimir(foto, id)?.let { return jsonResp(buildJsonObject { put("detail", it) }, Status.SERVICE_UNAVAILABLE) }
        return jsonResp(buildJsonObject { put("ok", true) })
    }

    private fun ssidInv() = red.estado().let { if (it.activa) it.ssid else "la misma Wi-Fi que el fotomatón" }

    private fun wifiJson(): Response {
        val e = red.estado()
        return jsonResp(buildJsonObject {
            put("activa", e.activa); put("ssid", e.ssid); put("clave", e.clave); put("ip", e.ip ?: ""); put("error", e.error ?: "")
            put("qr", if (e.activa) Qr.svg(QrWifi.texto(e.ssid, e.clave)) else "")
        })
    }

    private fun finalizar(s: IHTTPSession): Response {
        val (c, f) = cuerpo(s)
        val tmp = f["image"] ?: return texto(Status.BAD_REQUEST, "falta la imagen")
        val pid = SimpleDateFormat("yyyyMMdd-HHmmss-", Locale.ROOT).format(Date()) + ByteArray(3).also { aleatorio.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val destino = File(almacen.sub("finales"), "$pid.jpg")
        almacen.escribirAtomico(destino, File(tmp).readBytes())
        imagenes.reducir(destino, File(almacen.sub("miniaturas"), "$pid.jpg"), 600, 80)
        val meta = buildJsonObject { put("template", c["template"] ?: ""); put("created", System.currentTimeMillis() / 1000); put("meta", c["meta"] ?: "{}") }
        almacen.escribirAtomico(File(almacen.sub("finales"), "$pid.json"), json.encodeToString(JsonObject.serializer(), meta).toByteArray())
        ultimaFoto = pid
        return jsonResp(buildJsonObject {
            put("id", pid); put("image", "/media/finales/$pid.jpg")
            put("ssid", ssidInv()); put("wifi_password", red.estado().clave); put("anim", false)
            put("state", "ready"); put("mode", "local"); put("qr", Qr.svg("${baseInvitados()}/g/$pid"))
        })
    }

    private fun compartir(pid: String): Response {
        val id = File(pid).name
        if (!File(almacen.sub("finales"), "$id.jpg").exists()) return texto(Status.NOT_FOUND, "No encontrada")
        return jsonResp(buildJsonObject {
            put("state", "ready"); put("mode", "local"); put("qr", Qr.svg("${baseInvitados()}/g/$id"))
            put("ssid", ssidInv()); put("wifi_password", red.estado().clave); put("anim", false)
        })
    }

    // ———————————————— lo que ve el invitado ————————————————

    private fun pagina(pid: String): Response {
        val id = File(pid).name
        if (!File(almacen.sub("finales"), "$id.jpg").exists()) return texto(Status.NOT_FOUND, "Foto no encontrada")
        return newFixedLengthResponse(Status.OK, "text/html; charset=utf-8", Invitados.pagina(nombreEvento, id))
    }

    private fun descargar(pid: String): Response {
        val id = File(pid).name
        val f = File(almacen.sub("finales"), "$id.jpg")
        if (!f.exists()) return texto(Status.NOT_FOUND, "Foto no encontrada")
        return fichero(f, "image/jpeg").also {
            it.addHeader("Content-Disposition", "attachment; filename=\"${Almacen.limpiar(nombreEvento)}-$id.jpg\"")
        }
    }

    private fun media(resto: String, local: Boolean): Response {
        val sub = resto.substringBefore('/'); val nombre = resto.substringAfter('/', "")
        if (!local && sub !in setOf("finales", "miniaturas")) return texto(Status.FORBIDDEN, "No disponible")
        val f = almacen.archivo(sub, nombre)?.takeIf { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg") } ?: return texto(Status.NOT_FOUND, "No encontrado")
        return fichero(f, "image/jpeg")
    }

    private fun fichero(f: File, mime: String) = newFixedLengthResponse(Status.OK, mime, f.inputStream(), f.length()).also { it.addHeader("Cache-Control", "no-cache") }

    // ———————————————— pantalla (archivos estáticos) ————————————————

    private fun estatico(ruta: String): Response {
        val limpia = (if (ruta == "/") "/index.html" else ruta).trimStart('/').removePrefix("static/")   // /static/… = la carpeta de la pantalla, como en la Raspberry
        if (limpia.split('/').any { it == ".." || it.startsWith("_") }) return texto(Status.NOT_FOUND, "No encontrado")
        val flujo = recursos.abrir("web/$limpia") ?: return texto(Status.NOT_FOUND, "No encontrado")
        if (limpia == "index.html") {   // se añade el script de la tablet (QR de la Wi-Fi) sin tocar la pantalla copiada
            val html = flujo.use { String(it.readBytes(), Charsets.UTF_8) }
            val con = if ("</body>" in html) html.replace("</body>", "<script src=\"/android-extra.js\"></script></body>") else html + "<script src=\"/android-extra.js\"></script>"
            return newFixedLengthResponse(Status.OK, mime(limpia), con).also { it.addHeader("Cache-Control", "no-cache") }
        }
        return newChunkedResponse(Status.OK, mime(limpia), flujo).also { it.addHeader("Cache-Control", "no-cache") }
    }

    // ———————————————— utilidades ————————————————

    private fun marca() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    private fun texto(st: Status, t: String) = newFixedLengthResponse(st, "text/plain; charset=utf-8", t)
    private fun jsonResp(o: JsonObject, st: Status = Status.OK) = newFixedLengthResponse(st, "application/json; charset=utf-8", json.encodeToString(JsonObject.serializer(), o)).also { it.addHeader("Cache-Control", "no-store") }

    private fun mime(n: String) = when (n.substringAfterLast('.', "").lowercase()) {
        "html" -> "text/html; charset=utf-8"; "js", "mjs" -> "text/javascript; charset=utf-8"; "css" -> "text/css; charset=utf-8"
        "json" -> "application/json"; "svg" -> "image/svg+xml"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"; "woff2" -> "font/woff2"; "woff" -> "font/woff"; "ttf" -> "font/ttf"; "wasm" -> "application/wasm"
        "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "ico" -> "image/x-icon"; else -> "application/octet-stream"
    }

    private val vacias = setOf("/api/kiosk/pantalla", "/api/cliente-error", "/api/medida", "/api/share/end", "/api/enfocar", "/api/kiosk/demo/parar")
}

fun ipEsLocal(ip: String?) = ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1"
