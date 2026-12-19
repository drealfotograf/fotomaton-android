package es.pizarro.fotomaton

import kotlinx.serialization.json.*
import java.io.File

class CamaraError(msg: String) : Exception(msg)

/** Una cámara (simulada, USB o la de la tablet). Fase 1: solo la simulada. */
interface Camara {
    /** ¿Se puede usar ahora mismo? (conectada, con permiso…) */
    fun disponible(): Boolean = true
    /** Mismo formato que `camera` en /api/status de la Raspberry. */
    fun estado(): JsonObject
    fun vista(): ByteArray
    /** Guarda el original en `destino` (la tablet). La copia en la tarjeta de la cámara la gestiona cada cámara. */
    fun capturar(destino: File)
    fun cerrar() {}
}

class CamaraSimulada(private val imagenes: Imagenes, private val nombre: String = "Simulada") : Camara {
    private var n = 0
    private val colores = listOf("Cielo", "Arena", "Salvia", "Rosa", "Pizarra")

    override fun estado() = buildJsonObject {
        put("connected", true); put("model", nombre)
        putJsonObject("perfil") { put("id", "otra"); put("nombre", nombre); put("tipo", ""); put("mp", 0); put("jpeg", "L"); putJsonArray("consejos") {} }
        put("libgphoto2", ""); put("tarjeta", false); put("reserva", false)
    }

    @Synchronized override fun vista(): ByteArray = imagenes.jpegSimulado(960, 640, "EN DIRECTO ${colores[(n++ / 10) % colores.size]}")

    @Synchronized override fun capturar(destino: File) {
        destino.parentFile?.mkdirs()
        destino.writeBytes(imagenes.jpegSimulado(3000, 2000, "FOTO ${++n}"))
    }
}
