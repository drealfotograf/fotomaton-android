package es.pizarro.fotomaton

import java.security.MessageDigest
import java.security.SecureRandom

/** Lo que la app necesita saber de la tablet (batería); en Android lo da el sistema. */
interface Sistema { fun bateria(): Int?; fun cargando(): Boolean }
object SistemaNulo : Sistema { override fun bateria(): Int? = null; override fun cargando() = false }

/**
 * PIN del operador. El PIN se guarda como huella con sal (nunca en claro). Tras entrar se da una llave temporal (30 min);
 * 5 fallos seguidos = 60 s sin poder probar.
 */
class Operador(private val ajustes: Ajustes, private val reloj: () -> Long = System::currentTimeMillis) {
    private val azar = SecureRandom()
    private val llaves = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var fallos = 0
    private var bloqueadoHasta = 0L

    fun definido() = !ajustes.leer(ClavesAjustes.PIN).isNullOrEmpty()

    private fun huella(pin: String, sal: String) = MessageDigest.getInstance("SHA-256").digest("$sal:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
    private fun guardar(pin: String) { val sal = ByteArray(12).also { azar.nextBytes(it) }.joinToString("") { "%02x".format(it) }; ajustes.guardar(ClavesAjustes.PIN, "$sal:${huella(pin, sal)}") }
    fun pinValido(pin: String) = pin.length in 6..12 && pin.all { it.isDigit() }

    sealed class Res { data class Ok(val llave: String) : Res(); object Mal : Res(); data class Bloqueado(val seg: Int) : Res(); object Invalido : Res() }

    /** Si todavía no hay PIN, el primero que se escribe pasa a ser el PIN (solo se puede desde la propia tablet). */
    @Synchronized fun entrar(pin: String): Res {
        val ahora = reloj()
        if (ahora < bloqueadoHasta) return Res.Bloqueado(((bloqueadoHasta - ahora) / 1000 + 1).toInt())
        if (!definido()) { if (!pinValido(pin)) return Res.Invalido; guardar(pin); return Res.Ok(nuevaLlave()) }
        val (sal, h) = ajustes.leer(ClavesAjustes.PIN)!!.split(":")
        if (huella(pin, sal) == h) { fallos = 0; return Res.Ok(nuevaLlave()) }
        if (++fallos >= 5) { fallos = 0; bloqueadoHasta = ahora + 60_000; return Res.Bloqueado(60) }
        return Res.Mal
    }

    @Synchronized fun cambiar(actual: String, nuevo: String): Boolean {
        if (!pinValido(nuevo) || entrar(actual) !is Res.Ok) return false
        guardar(nuevo); llaves.clear(); return true
    }

    private fun nuevaLlave(): String { val l = ByteArray(24).also { azar.nextBytes(it) }.joinToString("") { "%02x".format(it) }; llaves[l] = reloj() + 30 * 60_000; return l }
    fun llaveValida(l: String?): Boolean { if (l == null) return false; val t = llaves[l] ?: return false; if (reloj() > t) { llaves.remove(l); return false }; llaves[l] = reloj() + 30 * 60_000; return true }
}
