package es.pizarro.fotomaton

/**
 * Cámaras Canon EOS por PTP (las mismas operaciones que usa libgphoto2: camlibs/ptp2/library.c, config.c y ptp-pack.c).
 * Hecho a partir de ese código; SIN probar todavía con una cámara real.
 */
class CanonEos(private val ses: PtpSesion, private val log: (String) -> Unit = {}) {
    companion object {
        // Operaciones EOS
        const val OP_GET_DEVICE_INFO_EX = 0x9108; const val OP_SET_PROP = 0x9110; const val OP_SET_REMOTE_MODE = 0x9114
        const val OP_SET_EVENT_MODE = 0x9115; const val OP_GET_EVENT = 0x9116; const val OP_TRANSFER_COMPLETE = 0x9117
        const val OP_KEEP_DEVICE_ON = 0x911D; const val OP_PC_HDD_CAPACITY = 0x911A; const val OP_REMOTE_RELEASE = 0x910F
        const val OP_REMOTE_RELEASE_ON = 0x9128; const val OP_REMOTE_RELEASE_OFF = 0x9129; const val OP_SET_OLC_GROUP = 0x913D
        const val OP_GET_VIEWFINDER = 0x9153
        // Propiedades
        const val DPC_CAPTURE_DEST = 0xD11C; const val DPC_EVF_OUTPUT = 0xD1B0; const val DPC_EVF_MODE = 0xD1B1; const val DPC_AVAILABLE_SHOTS = 0xD11B
        const val DEST_HOST = 4L                    // 4 = RAM de la cámara/ordenador; otro valor = la tarjeta
        // Eventos
        const val EV_OBJECT_ADDED = 0xC181L; const val EV_PROP_CHANGED = 0xC189L; const val EV_AVAIL_LIST = 0xC18AL; const val EV_REQUEST_TRANSFER = 0xC186L
        const val RC_BUSY_LV = 0xA102
        const val CAPTURA_ESPERA_MS = 20_000L
    }

    class Objeto(val handle: Long, val storage: Long, val formato: Int, val tamano: Long, val nombre: String, val enTarjeta: Boolean)
    private class Prop(var actual: Long, var valores: List<Long> = emptyList())

    private val props = HashMap<Int, Prop>()
    private val objetos = ArrayDeque<Objeto>()
    lateinit var info: InfoDispositivo; private set
    var guardaEnTarjeta = false; private set
    private var ultimaKeepOn = 0L

    // ———————————————— arranque ————————————————

    fun abrir(): InfoDispositivo {
        info = ses.abrir()
        if (info.vendorExt != Ptp.VENDOR_CANON.toLong() || !(OP_REMOTE_RELEASE_ON in info.operaciones || OP_REMOTE_RELEASE in info.operaciones))
            throw CamaraError("Esta cámara (${info.modelo}) no es una Canon EOS con disparo remoto por USB")
        ses.ok(OP_SET_REMOTE_MODE, listOf(1L))
        ses.ok(OP_SET_EVENT_MODE, listOf(1L))
        if (OP_SET_OLC_GROUP in info.operaciones) ses.ok(OP_SET_OLC_GROUP, listOf(0x1fffL))
        eventos()
        if (OP_GET_DEVICE_INFO_EX in info.operaciones) runCatching { ses.operacion(OP_GET_DEVICE_INFO_EX) }
        eventos()
        var intentos = 10                                       // «la EOS nueva a veces devuelve un conjunto vacío»: se reintenta
        while (--intentos > 0 && DPC_EVF_OUTPUT !in props) { Thread.sleep(50); eventos() }
        destinoTarjeta()
        eventos()
        log("Canon EOS lista: ${info.modelo}, tarjeta=$guardaEnTarjeta")
        return info
    }

    fun cerrar() { runCatching { ses.operacion(OP_SET_EVENT_MODE, listOf(0L), esperaMs = 1000) }; ses.cerrarSesion() }

    // ———————————————— eventos y propiedades ————————————————

    /** Vacía la cola de avisos de la cámara (GetEvent hasta que no haya más) y recuerda propiedades y objetos nuevos. */
    fun eventos() {
        repeat(20) {
            val d = ses.ok(OP_GET_EVENT).datos
            if (analizar(d) == 0) return
        }
    }

    private fun analizar(d: ByteArray): Int {
        var n = 0; var o = 0
        while (o + 8 <= d.size) {
            val tam = leU32(d, o).toInt(); val cod = leU32(d, o + 4)
            if (tam < 8 || o + tam > d.size) break
            if (tam == 8 && cod == 0L) break
            n++
            when (cod) {
                EV_PROP_CHANGED -> if (tam >= 0x0c) {
                    val dpc = leU32(d, o + 8).toInt(); val t = tam - 0x0c
                    val v = when { t >= 4 -> leU32(d, o + 0x0c); t >= 2 -> leU16(d, o + 0x0c).toLong(); t >= 1 -> (d[o + 0x0c].toLong() and 0xff); else -> 0L }
                    props.getOrPut(dpc) { Prop(v) }.actual = v
                }
                EV_AVAIL_LIST -> if (tam >= 0x14) {
                    val dpc = leU32(d, o + 8).toInt(); val tipo = leU32(d, o + 0x0c).toInt(); val cuenta = leU32(d, o + 0x10).toInt()
                    val sz = when (tipo) { 1, 2 -> 1; 3, 4 -> 2; 5, 6 -> 4; else -> 0 }
                    if (sz > 0 && cuenta in 0..512 && o + 0x14 + cuenta * sz <= o + tam) {
                        val vs = List(cuenta) { i -> val p = o + 0x14 + i * sz; when (sz) { 1 -> (d[p].toLong() and 0xff); 2 -> leU16(d, p).toLong(); else -> leU32(d, p) } }
                        props.getOrPut(dpc) { Prop(vs.firstOrNull() ?: 0) }.valores = vs
                    }
                }
                EV_OBJECT_ADDED -> if (tam > 0x28) objetos.addLast(Objeto(
                    handle = leU32(d, o + 0x08), storage = leU32(d, o + 0x0c), formato = leU16(d, o + 0x10), tamano = leU32(d, o + 0x1c),
                    nombre = cadenaC(d, o + 0x28, o + tam), enTarjeta = true))
                EV_REQUEST_TRANSFER -> if (tam > 0x1c) objetos.addLast(Objeto(
                    handle = leU32(d, o + 0x08), storage = 0, formato = leU16(d, o + 0x0c), tamano = leU32(d, o + 0x14),
                    nombre = cadenaC(d, o + 0x1c, o + tam), enTarjeta = false))
            }
            o += tam
        }
        return n
    }

    private fun cadenaC(d: ByteArray, desde: Int, hasta: Int): String {
        var f = desde; while (f < hasta && d[f].toInt() != 0) f++
        return String(d, desde, f - desde, Charsets.ISO_8859_1)
    }

    private fun fijar(dpc: Int, valor: Long) {
        val b = ByteArray(12)
        leBytes(12, 4).copyInto(b, 0); leBytes(dpc.toLong(), 4).copyInto(b, 4); leBytes(valor, 4).copyInto(b, 8)
        val r = ses.operacion(OP_SET_PROP, datosSalida = b)
        if (r.codigo != Ptp.RC_OK && r.codigo != Ptp.RC_DEVICE_BUSY) throw PtpError(r.codigo, "La cámara no acepta el ajuste %04x (%04x)".format(dpc, r.codigo))
        props.getOrPut(dpc) { Prop(valor) }.actual = valor
    }

    /** Las fotos van a la TARJETA de la cámara (copia de seguridad); si no hay tarjeta, a la memoria y no hay copia. */
    private fun destinoTarjeta() {
        val p = props[DPC_CAPTURE_DEST]
        if (p == null) { guardaEnTarjeta = false; log("Sin propiedad CaptureDestination"); return }
        val tarjeta = p.valores.firstOrNull { it != DEST_HOST } ?: p.actual.takeIf { it != DEST_HOST }
        if (tarjeta == null) { guardaEnTarjeta = false; fijarHost(p); return }
        if (p.actual != tarjeta) fijar(DPC_CAPTURE_DEST, tarjeta)
        guardaEnTarjeta = true
    }

    private fun fijarHost(p: Prop) {
        if (p.actual != DEST_HOST) fijar(DPC_CAPTURE_DEST, DEST_HOST)
        // Le dice a la cámara que hay sitio de sobra en el ordenador (como libgphoto2)
        val r = ses.operacion(OP_PC_HDD_CAPACITY, listOf(0x0fffffffL, 0x1000L, 1L))
        if (r.codigo != Ptp.RC_OK && r.codigo != Ptp.RC_DEVICE_BUSY) throw PtpError(r.codigo, "PCHDDCapacity %04x".format(r.codigo))
    }

    private fun mantener() {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaKeepOn > 30_000) { runCatching { ses.operacion(OP_KEEP_DEVICE_ON) }; ultimaKeepOn = ahora }
    }

    // ———————————————— imagen en directo ————————————————

    fun vista(): ByteArray {
        val modo = props[DPC_EVF_MODE]
        if (modo == null || modo.actual != 1L) fijar(DPC_EVF_MODE, 1)
        val salida = props[DPC_EVF_OUTPUT]
        if (salida == null || (salida.actual and 1L.inv()) == 0L) fijar(DPC_EVF_OUTPUT, 2)
        mantener()
        val t0 = System.currentTimeMillis(); var intento = 0
        while (true) {
            eventos()
            val r = ses.operacion(OP_GET_VIEWFINDER, listOf(0x00200000L, 0, 0))
            if (r.codigo == RC_BUSY_LV || r.codigo == Ptp.RC_DEVICE_BUSY) {          // «todavía no hay imagen»
                if (System.currentTimeMillis() - t0 > 3000) throw CamaraError("La cámara no da imagen en directo")
                Thread.sleep(++intento * 5L); continue
            }
            if (r.codigo != Ptp.RC_OK) throw PtpError(r.codigo, "Imagen en directo: %04x".format(r.codigo))
            return jpegDeVista(r.datos) ?: throw CamaraError("La cámara no mandó imagen en directo")
        }
    }

    /** Varios bloques: longitud(4) tipo(4) datos…; tipos 1, 9 y 11 llevan el JPEG. */
    internal fun jpegDeVista(d: ByteArray): ByteArray? {
        var o = 0
        while (o + 8 <= d.size) {
            val largo = leU32(d, o).toInt(); val tipo = leU32(d, o + 4).toInt()
            if (largo < 8) return null
            val fin = minOf(o + largo, d.size)
            if (tipo == 1 || tipo == 11) return d.copyOfRange(o + 8, fin)
            o += largo
        }
        return null
    }

    // ———————————————— disparo ————————————————

    /** Dispara (enfocando) y devuelve los bytes del JPEG. Con destino «tarjeta» la foto se queda en la tarjeta. */
    fun capturar(): ByteArray {
        eventos(); objetos.clear()
        destinoTarjeta()
        // Medio pulsado (enfoca), pulsado a fondo, soltar
        ses.ok(OP_REMOTE_RELEASE_ON, listOf(1L, 0L), esperaMs = 10_000)
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 500) { eventos(); Thread.sleep(50) }          // deja que la cámara termine de enfocar
        val full = ses.operacion(OP_REMOTE_RELEASE_ON, listOf(2L, 0L), esperaMs = 10_000)
        if (full.codigo != Ptp.RC_OK) {
            runCatching { eventos() }; runCatching { ses.operacion(OP_REMOTE_RELEASE_OFF, listOf(1L)) }
            throw CamaraError("La cámara no pudo disparar (%04x). ¿Sin enfoque, tarjeta llena o en modo vídeo?".format(full.codigo))
        }
        ses.ok(OP_REMOTE_RELEASE_OFF, listOf(2L))
        runCatching { eventos() }
        ses.ok(OP_REMOTE_RELEASE_OFF, listOf(1L))

        val limite = System.currentTimeMillis() + CAPTURA_ESPERA_MS
        var obj: Objeto? = null
        while (obj == null && System.currentTimeMillis() < limite) {
            eventos(); mantener()
            while (objetos.isNotEmpty()) {
                val o = objetos.removeFirst()
                if (o.formato == Ptp.OFC_ASSOCIATION) continue
                if (o.formato == Ptp.OFC_EXIF_JPEG || o.nombre.lowercase().let { it.endsWith(".jpg") || it.endsWith(".jpeg") } || !o.enTarjeta) { obj = o; break }
                log("Se ignora ${o.nombre} (formato %04x)".format(o.formato))      // RAW de RAW+JPEG
            }
            if (obj == null) Thread.sleep(80)
        }
        val o = obj ?: throw CamaraError("La cámara no entregó la foto a tiempo")
        val datos = descargar(o)
        if (!o.enTarjeta) runCatching { ses.ok(OP_TRANSFER_COMPLETE, listOf(o.handle)) }
        return datos
    }

    private fun descargar(o: Objeto): ByteArray {
        val salida = java.io.ByteArrayOutputStream()
        var desplazamiento = 0L
        val bloque = 1L * 1024 * 1024            // «la EOS R no soporta 5 MB, pero sí 1 MB»
        while (desplazamiento < o.tamano) {
            val n = minOf(bloque, o.tamano - desplazamiento)
            val r = ses.ok(Ptp.OP_GET_PARTIAL_OBJECT, listOf(o.handle, desplazamiento, n), esperaMs = 15_000)
            if (r.datos.isEmpty()) throw CamaraError("La cámara no entregó la foto completa")
            salida.write(r.datos); desplazamiento += r.datos.size
        }
        return salida.toByteArray()
    }
}
