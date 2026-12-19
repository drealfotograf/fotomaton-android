package es.pizarro.fotomaton

import kotlinx.serialization.json.*
import java.io.File

/** Qué modelo es y qué conviene ajustar en la propia cámara (igual que `perfil_camara` de la Raspberry). */
object PerfilesCamara {
    private val mirrorless = listOf(
        "Ponla en modo FOTO (no vídeo) y el dial en M.",
        "Desactiva el apagado automático y el ahorro de energía: si se duerme, el fotomatón pierde la cámara.",
        "Wi-Fi y Bluetooth de la cámara apagados; cable USB-C directo a la tablet.",
        "Si la cámara pregunta cómo usar el USB, elige disparo remoto / PC (no «importar fotos»).",
        "Enfoque «Un solo disparo» (One Shot).",
        "En eventos largos usa el acoplador DC de la cámara: la batería no aguanta horas de imagen en directo.",
        "Pon el tamaño de JPEG que quieras en la propia cámara (con «M» sobra para papel y la descarga es más rápida).",
    )
    private class P(val re: Regex, val id: String, val nombre: String, val tipo: String, val mp: Int, val jpeg: String, val consejos: List<String>)
    private val lista = listOf(
        P(Regex("5d\\s*mark\\s*iv|5dm4"), "5dm4", "Canon EOS 5D Mark IV", "réflex", 30, "L", listOf(
            "Dial en M; ISO, diafragma y velocidad se cambian en la cámara.", "Wi-Fi de la cámara apagado.", "El interruptor del objetivo en AF.")),
        P(Regex("r5\\s*(m2|mark\\s*ii|ii)\\b"), "r5m2", "Canon EOS R5 Mark II", "mirrorless", 45, "M", mirrorless),
        P(Regex("r6\\s*(m2|mark\\s*ii|ii)\\b"), "r6m2", "Canon EOS R6 Mark II", "mirrorless", 24, "L", mirrorless),
        P(Regex("eos\\s*r\\d*|\\br(5|6|7|8|10)\\b"), "eos-r", "Canon EOS R (mirrorless)", "mirrorless", 24, "L", mirrorless),
    )

    fun de(modelo: String): JsonObject {
        val m = modelo.lowercase().replace(Regex("\\s+"), " ")
        val p = lista.firstOrNull { it.re.containsMatchIn(m) }
        return buildJsonObject {
            put("id", p?.id ?: "otra"); put("nombre", p?.nombre ?: modelo.ifEmpty { "Cámara" }); put("tipo", p?.tipo ?: "")
            put("mp", p?.mp ?: 0); put("jpeg", p?.jpeg ?: "L"); putJsonArray("consejos") { p?.consejos?.forEach { add(it) } }
        }
    }
}

/**
 * Cámara Canon EOS por USB. `abrirTransporte` la da la parte Android cuando hay una cámara conectada y con permiso
 * (o null si no la hay). Se conecta al usarla y vuelve a intentarlo sola si se cae (cada 3 s como mucho).
 */
class CamaraUsb(
    private val abrirTransporte: () -> PtpTransporte?,
    private val hayCamara: () -> Boolean,
    private val log: (String) -> Unit = {},
    private val reloj: () -> Long = System::currentTimeMillis,
) : Camara {
    private val cerrojo = java.util.concurrent.locks.ReentrantLock()
    @Volatile private var eos: CanonEos? = null
    @Volatile private var ultimoIntento = 0L
    @Volatile private var ultimoError: String? = null
    @Volatile private var ultimoEstado: JsonObject? = null

    /** Cámara conectada, o enchufada y sin fallos recientes (si falla, durante 15 s se considera no disponible y se usa la reserva). */
    override fun disponible() = eos != null || (hayCamara() && !(ultimoError != null && reloj() - ultimoIntento < 15_000))

    private fun conectada(): CanonEos {
        eos?.let { return it }
        if (reloj() - ultimoIntento < 3000 && ultimoError != null) throw CamaraError(ultimoError!!)
        ultimoIntento = reloj()
        val t = try { abrirTransporte() } catch (e: Exception) {
            ultimoError = "No se pudo abrir el USB: ${e.message}"; log(ultimoError!!)
            throw CamaraError(ultimoError!!)
        } ?: throw CamaraError("No hay cámara USB conectada").also { ultimoError = it.message }
        try {
            val c = CanonEos(PtpSesion(t, log), log); c.abrir(); eos = c; ultimoError = null; return c
        } catch (e: Exception) {
            runCatching { t.cerrar() }
            ultimoError = "No se pudo conectar con la cámara: ${e.message}"; log(ultimoError!!)
            throw CamaraError(ultimoError!!)
        }
    }

    /** Si algo falla en el USB se suelta la cámara y se reconecta en el siguiente uso. */
    private fun <T> usar(f: (CanonEos) -> T): T {
        cerrojo.lock()
        try {
            val c = conectada()
            try { return f(c) } catch (e: CamaraError) { throw e } catch (e: Exception) {
                log("Fallo de la cámara: $e"); soltar()
                throw CamaraError(if (e is PtpError) e.message ?: "Error de la cámara" else "Se perdió la conexión con la cámara")
            }
        } finally { cerrojo.unlock() }
    }

    private fun soltar() { eos?.let { runCatching { it.cerrar() } }; eos = null }

    override fun vista(): ByteArray = usar { it.vista() }

    override fun capturar(destino: File) {
        val jpg = usar { it.capturar() }
        destino.parentFile?.mkdirs(); destino.writeBytes(jpg)
    }

    /** No espera si la cámara está ocupada (disparando): devuelve el último estado conocido. */
    override fun estado(): JsonObject {
        if (!cerrojo.tryLock()) return ultimoEstado ?: buildJsonObject { put("connected", true); put("model", "Canon EOS"); put("tarjeta", false); put("reserva", false) }
        try {
            if (eos == null && hayCamara()) runCatching { conectada() }
            val c = eos
            val e = if (c != null) buildJsonObject {
                put("connected", true); put("model", c.info.modelo); put("perfil", PerfilesCamara.de(c.info.modelo))
                put("libgphoto2", ""); put("tarjeta", c.guardaEnTarjeta); put("reserva", false)
            } else buildJsonObject {
                put("connected", false); put("model", ""); put("tarjeta", false); put("reserva", false); put("hay_camara_usb", hayCamara())
                ultimoError?.let { put("error", it) }
            }
            ultimoEstado = e; return e
        } finally { cerrojo.unlock() }
    }

    override fun cerrar() { cerrojo.lock(); try { soltar() } finally { cerrojo.unlock() } }
}
