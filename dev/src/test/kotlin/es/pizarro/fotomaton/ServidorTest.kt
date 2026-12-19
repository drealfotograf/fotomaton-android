package es.pizarro.fotomaton

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.*

class ServidorTest {
    private lateinit var base: File
    private lateinit var srv: Servidor
    private var puerto = 0
    private val http = HttpClient.newHttpClient()
    private var token: String? = null
    private val comoInvitado = http   // las peticiones con la cabecera X-Invitado se tratan como un móvil ajeno

    @BeforeTest fun arrancar() {
        base = Files.createTempDirectory("fotomaton").toFile()
        File(base, "web/_datos").mkdirs()
        File(base, "web/index.html").writeText("<html>hola</html>")
        File(base, "web/_datos/config.json").writeText("""{"event":{"name":"Laura & Daniel","slug":"boda"},"printer":{"enabled":true}}""")
        File(base, "web/_datos/status.json").writeText("""{"net":{"mode":"x"},"alertas":[]}""")
        puerto = java.net.ServerSocket(0).use { it.localPort }
        srv = crearServidorDev(base, File(base, "fotos"), puerto, esLocal = { it.headers["x-invitado"] == null }).also { it.start(5000, false) }
    }

    @AfterTest fun parar() { srv.stop(); base.deleteRecursively() }

    private fun url(r: String) = URI("http://127.0.0.1:$puerto$r")
    private fun get(r: String, invitado: Boolean = false) = http.send(HttpRequest.newBuilder(url(r)).also { if (invitado) it.header("X-Invitado", "1") }.also { b -> token?.let { b.header("X-Token", it) } }.build(), HttpResponse.BodyHandlers.ofByteArray())

    private fun formulario(r: String, campos: Map<String, String>): HttpResponse<ByteArray> =
        http.send(HttpRequest.newBuilder(url(r)).header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8").also { b -> token?.let { b.header("X-Token", it) } }
            .POST(HttpRequest.BodyPublishers.ofString(campos.entries.joinToString("&") { (k, v) -> java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8") })).build(), HttpResponse.BodyHandlers.ofByteArray())

    private fun multipart(r: String, campos: Map<String, String>, fichero: Pair<String, ByteArray>? = null): HttpResponse<ByteArray> {
        val b = "----t${System.nanoTime()}"; val out = java.io.ByteArrayOutputStream()
        campos.forEach { (k, v) -> out.write("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray()) }
        fichero?.let { (k, d) ->
            out.write("--$b\r\nContent-Disposition: form-data; name=\"$k\"; filename=\"a.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray()); out.write(d); out.write("\r\n".toByteArray())
        }
        out.write("--$b--\r\n".toByteArray())
        return http.send(HttpRequest.newBuilder(url(r)).header("Content-Type", "multipart/form-data; boundary=$b").also { b2 -> token?.let { b2.header("X-Token", it) } }
            .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(), HttpResponse.BodyHandlers.ofByteArray())
    }

    @Test fun `sirve la pantalla y los datos`() {
        assertTrue(String(get("/").body()).startsWith("<html>hola</html>"))
        val cfg = String(get("/api/config").body())
        assertTrue("\"guest_base\":\"http://127.0.0.1:$puerto\"" in cfg)
        assertTrue("\"enabled\":false" in cfg, "la impresión va desactivada en Android")
        assertTrue("Simulada" in String(get("/api/status").body()))
    }

    @Test fun `sin impresora no avisa de problemas`() {
        val e = String(get("/api/print/estado?id=x").body())
        assertTrue("\"impresora_ok\":true" in e && "\"estado\":\"ninguna\"" in e)
    }

    @Test fun `no sirve los datos de ajuste como archivos`() { assertEquals(404, get("/_datos/config.json").statusCode()) }

    @Test fun `captura guarda el original en la tablet y una copia reducida`() {
        val r = multipart("/api/capture", mapOf("session" to "abc12345", "shot" to "0"))
        assertEquals(200, r.statusCode())
        val nombre = Regex("originales/([^\"]+)").find(String(r.body()))!!.groupValues[1]
        assertTrue(File(base, "fotos").walk().any { it.name == nombre && it.parent.endsWith("originales") })
        assertEquals(200, get("/media/sesiones/$nombre").statusCode())
        assertEquals(400, multipart("/api/capture", mapOf("session" to "../x", "shot" to "0")).statusCode())
    }

    @Test fun `foto final guarda, da QR y la descarga el invitado desde otra direccion`() {
        val jpg = ImagenesJvm().jpegSimulado(300, 450, "final")
        val r = multipart("/api/final", mapOf("template" to "clasica", "meta" to "{}"), "image" to jpg)
        assertEquals(200, r.statusCode())
        val cuerpo = String(r.body())
        val id = Regex("\"id\":\"([^\"]+)\"").find(cuerpo)!!.groupValues[1]
        assertTrue("<svg" in cuerpo && "qrline" in cuerpo)
        assertTrue(File(base, "fotos").walk().any { it.name == "$id.jpg" && it.parent.endsWith("finales") })
        assertTrue(File(base, "fotos").walk().any { it.name == "$id.jpg" && it.parent.endsWith("miniaturas") })
        // Invitado (otra IP): puede ver su página y descargarla…
        assertEquals(200, get("/g/$id", true).statusCode())
        val d = get("/descargar/$id", true)
        assertEquals(200, d.statusCode()); assertContentEquals(jpg, d.body())
        assertTrue("attachment" in d.headers().firstValue("Content-Disposition").get())
        // …pero no entrar en la pantalla, ni en la API, ni en los originales
        assertEquals(403, get("/api/config", true).statusCode())
        assertEquals(403, get("/media/originales/x.jpg", true).statusCode())
        assertEquals(200, get("/media/miniaturas/$id.jpg", true).statusCode())
        assertEquals(404, get("/g/no-existe").statusCode())
    }

    @Test fun `no se puede salir de la carpeta`() {
        assertEquals(404, get("/media/finales/..%2F..%2Fx.jpg").statusCode())
        assertEquals(404, get("/..%2F..%2Fetc/passwd").statusCode())
    }

    @Test fun `la imagen en directo llega como flujo de JPEG`() {
        val r = http.send(HttpRequest.newBuilder(url("/api/liveview")).build(), HttpResponse.BodyHandlers.ofInputStream())
        r.body().use { val cab = it.readNBytes(200); assertTrue("--frame" in String(cab, Charsets.ISO_8859_1)) }
    }

    @Test fun `solo 127_0_0_1 cuenta como la tablet`() {
        assertTrue(ipEsLocal("127.0.0.1") && ipEsLocal("::1"))
        assertFalse(ipEsLocal("192.168.43.20") || ipEsLocal("127.0.0.2") || ipEsLocal(null))
    }

    private fun entrar(pin: String = "123456"): HttpResponse<ByteArray> {
        val ant = token; token = null
        val r = multipart("/api/android/login", mapOf("pin" to pin)); token = ant
        if (r.statusCode() == 200) token = Regex("\"token\":\"(\\w+)\"").find(String(r.body()))!!.groupValues[1]
        return r
    }

    @Test fun `la pagina de ajustes de camara guarda el modo y solo se abre desde la tablet`() {
        assertEquals(200, get("/android").statusCode())
        assertEquals(403, get("/api/android/camara").statusCode(), "sin PIN no se puede")
        assertEquals(200, entrar().statusCode())
        assertEquals(403, get("/android", true).statusCode())
        assertEquals(403, get("/api/android/camara", true).statusCode())
        val f = multipart("/api/android/camara", mapOf("modo" to "tablet", "lente" to "trasera"))
        assertEquals(200, f.statusCode())
        val r = String(get("/api/android/camara").body())
        assertTrue("\"modo\":\"tablet\"" in r && "\"lente\":\"trasera\"" in r)
        multipart("/api/android/camara", mapOf("modo" to "cualquier-cosa"))
        assertTrue("\"modo\":\"tablet\"" in String(get("/api/android/camara").body()), "un valor inválido no se guarda")
    }

    @Test fun `con Wi-Fi propia la pantalla final da red y clave reales y hay QR de Wi-Fi`() {
        srv.stop()
        val red = object : RedInvitados { override fun estado() = RedEstado(true, "Fotomaton-AB12", "clave;12", "192.168.43.1") }
        srv = crearServidorDev(base, File(base, "fotos"), puerto, esLocal = { it.headers["x-invitado"] == null }, red = red).also { it.start(5000, false) }
        val w = String(get("/api/android/wifi").body())
        assertTrue("\"activa\":true" in w && "Fotomaton-AB12" in w && "<svg" in w)
        assertEquals(403, get("/api/android/wifi", invitado = true).statusCode(), "los invitados no ven la clave")
        val f = multipart("/api/final", mapOf("template" to "clasica", "meta" to "{}"), "image" to ImagenesJvm().jpegSimulado(300, 450, "final"))
        val j = String(f.body()); assertTrue("Fotomaton-AB12" in j && "clave;12" in j, j)
        assertTrue("android-extra.js" in String(get("/").body()), "se añade el script a la pantalla")
        assertTrue("QR de" !in String(get("/android-extra.js").body()) && "qr-wifi" in String(get("/android-extra.js").body()))
    }

    @Test fun `texto del QR de Wi-Fi escapa los caracteres especiales`() {
        assertEquals("WIFI:T:WPA;S:a\\;b;P:p\\:q;;", QrWifi.texto("a;b", "p:q"))
        assertEquals("WIFI:T:nopass;S:x;;", QrWifi.texto("x", ""))
    }

    @Test fun `PIN - el primero crea, los fallos bloquean, y sin PIN no se cambia nada`() {
        assertTrue("\"pin_definido\":false" in String(get("/api/android/sesion").body()))
        assertEquals(400, entrar("123").statusCode(), "PIN corto no vale")
        assertEquals(200, entrar("246810").statusCode())
        assertEquals(400, multipart("/api/android/pin", mapOf("actual" to "246810", "nuevo" to "12")).statusCode())
        assertEquals(200, multipart("/api/android/pin", mapOf("actual" to "246810", "nuevo" to "13579024")).statusCode())
        assertEquals(403, get("/api/android/estado").statusCode(), "cambiar el PIN cierra las sesiones")
        assertEquals(200, entrar("13579024").statusCode())
        val buena = token; token = null
        assertEquals(403, multipart("/api/android/evento", mapOf("nombre" to "x")).statusCode())
        repeat(4) { assertEquals(403, entrar("000000").statusCode()) }
        assertEquals(429, entrar("000000").statusCode(), "5 fallos = bloqueo")
        assertEquals(429, entrar("13579024").statusCode(), "ni con el bueno mientras dura el bloqueo")
        token = buena
    }

    @Test fun `cambiar el evento crea carpeta nueva y cambia el nombre de la pantalla`() {
        entrar()
        val r = formulario("/api/android/evento", mapOf("nombre" to "Comunión de Lucía", "subtitulo" to "5 · 5 · 2027"))
        assertEquals(200, r.statusCode()); assertTrue("comunion_de_lucia" in String(r.body()), String(r.body()))
        val cfg = String(get("/api/config").body())
        assertTrue("Comunión de Lucía" in cfg && "5 · 5 · 2027" in cfg, cfg.take(400))
        val f = multipart("/api/final", mapOf("template" to "clasica", "meta" to "{}"), "image" to ImagenesJvm().jpegSimulado(300, 450, "final"))
        assertEquals(200, f.statusCode())
        assertTrue(File(base, "fotos").walkTopDown().any { it.path.contains("comunion_de_lucia") && it.name.endsWith(".jpg") }, File(base, "fotos").walkTopDown().joinToString { it.path.removePrefix(base.path) } + " " + String(f.body()))
        assertTrue("\"fotos\":1" in String(get("/api/android/estado").body()), String(get("/api/android/estado").body()))
    }

    @Test fun `la prueba general hace una foto de prueba aparte y da un informe`() {
        entrar()
        val r = String(multipart("/api/android/prueba", mapOf("x" to "1")).body())
        assertTrue("Foto con la cámara" in r && "Guardado en la tablet" in r && "Espacio libre" in r, r)
        assertTrue(File(base, "fotos").walk().any { it.parentFile.name == "pruebas" && it.extension == "jpg" })
        assertTrue("\"fotos\":0" in String(get("/api/android/estado").body()), "la foto de prueba no cuenta")
    }

    @Test fun `con impresion disponible el boton sale, imprime la foto final y cuenta su estado`() {
        srv.stop()
        val enviados = ArrayList<String>(); var est = EstadoImpresion("ninguna")
        val imp = object : Impresion {
            override fun disponible() = true
            override fun imprimir(foto: File, id: String): String? { enviados.add(foto.name); est = EstadoImpresion("imprimiendo"); return null }
            override fun estado(id: String) = est
        }
        srv = crearServidorDev(base, File(base, "fotos"), puerto, esLocal = { it.headers["x-invitado"] == null }, impresion = imp).also { it.start(5000, false) }
        assertTrue("\"enabled\":true" in String(get("/api/config").body()))
        val f = String(multipart("/api/final", mapOf("template" to "clasica", "meta" to "{}"), "image" to ImagenesJvm().jpegSimulado(300, 450, "final")).body())
        val id = Regex("\"id\":\"([^\"]+)\"").find(f)!!.groupValues[1]
        assertEquals(200, multipart("/api/print", mapOf("id" to id, "copies" to "1")).statusCode())
        assertEquals(listOf("$id.jpg"), enviados)
        assertTrue("\"estado\":\"imprimiendo\"" in String(get("/api/print/estado?id=$id").body()))
        est = EstadoImpresion("lista"); assertTrue("\"estado\":\"lista\"" in String(get("/api/print/estado?id=$id").body()))
        assertEquals(404, multipart("/api/print", mapOf("id" to "../../etc/passwd")).statusCode(), "solo fotos finales")
        assertEquals(403, comoInvitado.send(HttpRequest.newBuilder(url("/api/print")).header("X-Invitado", "1").POST(HttpRequest.BodyPublishers.ofString("id=$id")).build(), HttpResponse.BodyHandlers.ofByteArray()).statusCode(), "un invitado no imprime desde su móvil")
        entrar()
        assertEquals(200, formulario("/api/android/impresion", mapOf("on" to "0")).statusCode())
        assertTrue("\"enabled\":false" in String(get("/api/config").body()))
        assertEquals(503, multipart("/api/print", mapOf("id" to id)).statusCode(), "desactivada = no imprime")
    }
}
