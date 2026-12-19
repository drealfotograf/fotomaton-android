package es.pizarro.fotomaton

import java.io.File

/** Lo que el servidor necesita de imágenes. Android lo implementa con Bitmap; el ordenador (pruebas) con ImageIO. */
interface Imagenes {
    /** JPEG de relleno para la cámara simulada. */
    fun jpegSimulado(ancho: Int, alto: Int, texto: String): ByteArray

    /** Copia reducida (lado mayor `maxLado`), ya girada según EXIF. */
    fun reducir(origen: File, destino: File, maxLado: Int, calidad: Int)
}

/** Fuente de los archivos de la pantalla (assets de Android o una carpeta en el ordenador). */
interface Recursos {
    fun abrir(ruta: String): java.io.InputStream?
}
