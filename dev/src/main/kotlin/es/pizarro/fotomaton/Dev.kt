package es.pizarro.fotomaton

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Imágenes en el ordenador (solo para pruebas; la tablet usa Bitmap). */
class ImagenesJvm : Imagenes {
    private fun jpeg(im: BufferedImage, calidad: Int): ByteArray {
        val w = ImageIO.getImageWritersByFormatName("jpeg").next()
        val p = w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = calidad / 100f }
        val out = ByteArrayOutputStream()
        w.output = ImageIO.createImageOutputStream(out)
        w.write(null, IIOImage(im, null, null), p); w.dispose()
        return out.toByteArray()
    }

    override fun jpegSimulado(ancho: Int, alto: Int, texto: String): ByteArray {
        val im = BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB)
        val g = im.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = java.awt.GradientPaint(0f, 0f, Color(0x3b5b8c), ancho.toFloat(), alto.toFloat(), Color(0xe8c58f))
        g.fillRect(0, 0, ancho, alto)
        g.color = Color.WHITE; g.font = Font(Font.SANS_SERIF, Font.BOLD, alto / 10)
        g.drawString(texto, ancho / 12, alto / 2)
        g.dispose()
        return jpeg(im, 85)
    }

    override fun reducir(origen: File, destino: File, maxLado: Int, calidad: Int) {
        val im = ImageIO.read(origen)
        val k = minOf(1.0, maxLado.toDouble() / maxOf(im.width, im.height))
        val out = if (k < 1.0) {
            val w = (im.width * k).toInt(); val h = (im.height * k).toInt()
            BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { r ->
                r.createGraphics().apply { setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(im, 0, 0, w, h, null); dispose() }
            }
        } else BufferedImage(im.width, im.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(im, 0, 0, null); dispose() } }
        destino.parentFile?.mkdirs()
        destino.writeBytes(jpeg(out, calidad))
    }
}

class RecursosCarpeta(private val raiz: File) : Recursos {
    override fun abrir(ruta: String) = File(raiz, ruta).takeIf { it.isFile }?.inputStream()
}

/** Arranca el servidor en el ordenador: `gradle :dev:run --args="<carpeta con web/> <puerto> <carpeta de fotos>"`. */
fun main(args: Array<String>) {
    val base = File(args.getOrElse(0) { "dev/assets" })
    val puerto = args.getOrElse(1) { "8000" }.toInt()
    val srv = crearServidorDev(base, File(args.getOrElse(2) { "build/fotos-dev" }), puerto,
        red = if (System.getenv("FOTOMATON_RED_DEMO") != null) object : RedInvitados { override fun estado() = RedEstado(true, "AndroidShare_1234", "k9x2Lp0qZw", "192.168.43.1") } else SinRed)
    srv.start(5000, false)
    println("Fotomatón (pruebas) en http://127.0.0.1:$puerto/")
    Thread.currentThread().join()
}

/** `base` contiene `web/` (la pantalla) y `web/_datos/{config,status}.json`, igual que los assets de la app. */
fun crearServidorDev(base: File, fotos: File, puerto: Int, camara: Camara? = null, ajustes: Ajustes = AjustesMemoria(), esLocal: (fi.iki.elonen.NanoHTTPD.IHTTPSession) -> Boolean = { ipEsLocal(it.remoteIpAddress) }, red: RedInvitados = SinRed, impresion: Impresion = SinImpresion): Servidor {
    val datos = File(base, "web/_datos")
    val cfg = Json.parseToJsonElement(File(datos, "config.json").readText()) as JsonObject
    val est = Json.parseToJsonElement(File(datos, "status.json").readText()) as JsonObject
    val nombre = ((cfg["event"] as JsonObject)["slug"] as JsonPrimitive).content
    val img = ImagenesJvm()
    return Servidor(puerto, RecursosCarpeta(base), Almacen(fotos, nombre), camara ?: CamaraSimulada(img), img, cfg, est, { "http://127.0.0.1:$puerto" }, ajustes = ajustes, esLocal = esLocal, red = red, impresion = impresion)
}
