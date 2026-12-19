package es.pizarro.fotomaton

import kotlinx.serialization.json.*
import java.io.File

/** Qué cámara se usa (Ajustes). */
enum class ModoCamara(val clave: String) {
    AUTO("auto"), USB("usb"), TABLET("tablet");
    companion object { fun de(s: String?) = entries.firstOrNull { it.clave == s } ?: AUTO }
}

/**
 * Elige entre la cámara USB y la de la tablet.
 *  · Automática: USB si está conectada; si no, la de la tablet (cámara de reserva, con aviso al operador).
 *  · Si se estaba usando la de la tablet y se conecta la USB, se vuelve a la USB solo cuando nadie ha usado
 *    la cámara durante [reposoMs] (nunca a mitad de una sesión de un invitado).
 *  · Si la USB se desconecta, se pasa a la de la tablet enseguida.
 */
class CamaraAuto(
    private val usb: Camara?,
    private val tablet: Camara?,
    private val modo: () -> ModoCamara,
    private val reloj: () -> Long = System::currentTimeMillis,
    private val reposoMs: Long = 30_000,
) : Camara {
    private var actual: Camara? = null
    private var ultimoUso = 0L

    @Synchronized private fun activa(usar: Boolean): Camara? {
        val elegida: Camara? = when (modo()) {
            ModoCamara.USB -> usb
            ModoCamara.TABLET -> tablet
            ModoCamara.AUTO -> {
                val candidata = when {
                    usb?.disponible() == true -> usb
                    tablet?.disponible() == true -> tablet
                    else -> usb ?: tablet
                }
                val a = actual
                // Sin soltar la de la tablet a mitad de una sesión
                if (a != null && a === tablet && candidata === usb && a.disponible() && reloj() - ultimoUso < reposoMs) a else candidata
            }
        }
        actual = elegida
        if (usar) ultimoUso = reloj()
        return elegida
    }

    private fun requerida(usar: Boolean) = activa(usar) ?: throw CamaraError("No hay ninguna cámara")

    /** ¿Estamos en la cámara de reserva? (modo automático con la de la tablet) */
    fun enReserva(): Boolean = modo() == ModoCamara.AUTO && usb != null && activa(false) === tablet

    override fun disponible() = activa(false)?.disponible() == true
    override fun vista(): ByteArray = requerida(true).vista()
    override fun capturar(destino: File) = requerida(true).capturar(destino)

    override fun estado(): JsonObject {
        val c = activa(false)
        if (c == null) return buildJsonObject { put("connected", false); put("model", ""); put("tarjeta", false); put("reserva", false) }
        val base = c.estado()
        return JsonObject(base + mapOf("reserva" to JsonPrimitive(enReserva()), "modo" to JsonPrimitive(modo().clave)))
    }

    override fun cerrar() { usb?.cerrar(); tablet?.cerrar() }
}
