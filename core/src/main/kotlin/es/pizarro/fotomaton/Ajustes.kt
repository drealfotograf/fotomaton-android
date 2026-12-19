package es.pizarro.fotomaton

/** Ajustes propios de la versión Android (en la tablet: SharedPreferences). */
interface Ajustes {
    fun leer(clave: String): String?
    fun guardar(clave: String, valor: String)
}

class AjustesMemoria : Ajustes {
    private val m = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun leer(clave: String) = m[clave]
    override fun guardar(clave: String, valor: String) { m[clave] = valor }
}

object ClavesAjustes {
    const val MODO_CAMARA = "camara_modo"      // auto | usb | tablet
    const val LENTE_TABLET = "camara_lente"    // frontal | trasera
    const val IMPRESION = "impresion_on"       // si | no (botón Imprimir en la pantalla final)
    const val PIN = "operador_pin"             // sal:huella
    const val EVENTO_NOMBRE = "evento_nombre"
    const val EVENTO_SUBTITULO = "evento_subtitulo"
}
