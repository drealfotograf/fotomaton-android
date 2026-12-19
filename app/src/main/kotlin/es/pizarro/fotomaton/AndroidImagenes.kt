package es.pizarro.fotomaton

import android.graphics.*
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

/** Imágenes con las clases de Android (Bitmap). */
class AndroidImagenes : Imagenes {

    override fun jpegSimulado(ancho: Int, alto: Int, texto: String): ByteArray {
        val bmp = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, ancho.toFloat(), alto.toFloat(), 0xFF3B5B8C.toInt(), 0xFFE8C58F.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, ancho.toFloat(), alto.toFloat(), p)
        p.shader = null; p.color = Color.WHITE; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = alto / 10f
        c.drawText(texto, ancho / 12f, alto / 2f, p)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it); bmp.recycle() }.toByteArray()
    }

    override fun reducir(origen: File, destino: File, maxLado: Int, calidad: Int) {
        // Se decodifica ya reducido (un JPEG de 30 MP no cabe entero en memoria) y después se gira según EXIF
        val lim = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(origen.path, lim)
        var muestra = 1
        while (max(lim.outWidth, lim.outHeight) / (muestra * 2) >= maxLado) muestra *= 2
        var bmp = BitmapFactory.decodeFile(origen.path, BitmapFactory.Options().apply { inSampleSize = muestra })
            ?: throw CamaraError("No se pudo leer la foto")
        val k = maxLado.toFloat() / max(bmp.width, bmp.height)
        val grados = when (ExifInterface(origen.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
        }
        if (k < 1f || grados != 0f) {
            val m = Matrix().apply { if (k < 1f) postScale(k, k); if (grados != 0f) postRotate(grados) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        destino.parentFile?.mkdirs()
        destino.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, calidad, it) }
        bmp.recycle()
    }
}
