package es.pizarro.fotomaton

import java.io.File

/** estado: ninguna | imprimiendo | lista | problema */
data class EstadoImpresion(val estado: String, val problema: String? = null)

/** Impresión de la foto final. En Android, la hace el sistema (ventana de impresión de Android y el servicio de la impresora). */
interface Impresion {
    fun disponible(): Boolean
    /** Manda la foto a imprimir; devuelve un texto de error o null si todo va bien. */
    fun imprimir(foto: File, id: String): String?
    fun estado(id: String): EstadoImpresion
}

object SinImpresion : Impresion {
    override fun disponible() = false
    override fun imprimir(foto: File, id: String): String? = "Sin impresora"
    override fun estado(id: String) = EstadoImpresion("ninguna")
}
