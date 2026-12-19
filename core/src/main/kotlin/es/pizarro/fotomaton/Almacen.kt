package es.pizarro.fotomaton

import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Carpeta del evento en la tablet: `<raiz>/AAAA_mm_dd_<nombre>/{originales,sesiones,finales,miniaturas}`.
 * Todo lo que llega aquí es la copia de la tablet (la de la tarjeta de la cámara la hace la cámara).
 */
class Almacen(raiz: File, nombreEvento: String, hoy: LocalDate = LocalDate.now()) {
    val carpeta: File = File(raiz, hoy.format(DateTimeFormatter.ofPattern("yyyy_MM_dd")) + "_" + limpiar(nombreEvento))
    val carpetasPublicas = listOf("originales", "sesiones", "finales", "miniaturas")

    init { carpetasPublicas.forEach { sub(it).mkdirs() } }

    fun sub(nombre: String) = File(carpeta, nombre)

    /** Solo el nombre de archivo, sin rutas: evita `../`. */
    fun archivo(sub: String, nombre: String): File? {
        if (sub !in carpetasPublicas) return null
        val limpio = File(nombre).name
        if (limpio.isEmpty() || limpio.startsWith(".")) return null
        return File(sub(sub), limpio)
    }

    /** Escritura atómica: un corte de batería nunca deja una foto a medias. */
    fun escribirAtomico(destino: File, datos: ByteArray) {
        destino.parentFile?.mkdirs()
        val tmp = File(destino.parentFile, ".${destino.name}.part")
        tmp.outputStream().use { it.write(datos); it.fd.sync() }
        if (!tmp.renameTo(destino)) { tmp.copyTo(destino, overwrite = true); tmp.delete() }
    }

    companion object {
        fun limpiar(s: String): String {
            val t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            return t.ifEmpty { "evento" }.take(60)
        }
    }
}
