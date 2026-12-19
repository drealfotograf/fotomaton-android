package es.pizarro.fotomaton

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintJob
import android.print.PrintManager
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Impresión con el sistema de Android: abre su ventana de impresión (impresora, papel y copias) y la foto se manda
 * al servicio de impresión que tenga la tablet (Canon Print Service, Mopria, el de la marca…).
 */
class ImpresionAndroid(private val act: Activity) : Impresion {
    private val pm = act.getSystemService(Context.PRINT_SERVICE) as PrintManager
    private val trabajos = java.util.concurrent.ConcurrentHashMap<String, PrintJob>()

    override fun disponible() = true

    override fun imprimir(foto: File, id: String): String? {
        var error: String? = null; val listo = CountDownLatch(1)
        act.runOnUiThread {
            try {
                val atributos = PrintAttributes.Builder().setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
                trabajos[id] = pm.print("Foto $id", AdaptadorFoto(foto), atributos)
            } catch (e: Exception) { error = "No se pudo abrir la impresión de Android: ${e.message}" }
            listo.countDown()
        }
        if (!listo.await(8, TimeUnit.SECONDS)) return "Android no respondió"
        return error
    }

    override fun estado(id: String): EstadoImpresion {
        val t = trabajos[id] ?: return EstadoImpresion("ninguna")
        return when (t.info.state) {
            android.print.PrintJobInfo.STATE_COMPLETED -> EstadoImpresion("lista")
            android.print.PrintJobInfo.STATE_FAILED -> EstadoImpresion("problema", "Falló la impresión: revisa la impresora y el papel")
            android.print.PrintJobInfo.STATE_CANCELED -> { trabajos.remove(id); EstadoImpresion("ninguna") }
            else -> EstadoImpresion("imprimiendo")
        }
    }
}

/** Dibuja la foto en una página PDF del tamaño de papel elegido (girada si hace falta y sin recortar). */
private class AdaptadorFoto(private val foto: File) : PrintDocumentAdapter() {
    private var atributos: PrintAttributes? = null

    override fun onLayout(ant: PrintAttributes?, nuevos: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
        atributos = nuevos
        if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
        cb.onLayoutFinished(PrintDocumentInfo.Builder(foto.nameWithoutExtension + ".pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build(), ant != nuevos)
    }

    override fun onWrite(paginas: Array<out PageRange>, destino: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
        val pdf = PdfDocument()
        try {
            val m = atributos?.mediaSize
            val ancho = ((m?.widthMils ?: 4000) / 1000f * 72).toInt().coerceAtLeast(72)
            val alto = ((m?.heightMils ?: 6000) / 1000f * 72).toInt().coerceAtLeast(72)
            val pagina = pdf.startPage(PdfDocument.PageInfo.Builder(ancho, alto, 1).create())
            val bmp = cargar(foto)
            val girar = (bmp.width > bmp.height) != (ancho > alto)
            val w = if (girar) bmp.height else bmp.width; val h = if (girar) bmp.width else bmp.height
            val k = minOf(ancho / w.toFloat(), alto / h.toFloat())
            val mat = Matrix()
            if (girar) { mat.postRotate(90f); mat.postTranslate(bmp.height.toFloat(), 0f) }
            mat.postScale(k, k); mat.postTranslate((ancho - w * k) / 2f, (alto - h * k) / 2f)
            pagina.canvas.drawBitmap(bmp, mat, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            bmp.recycle(); pdf.finishPage(pagina)
            FileOutputStream(destino.fileDescriptor).use { pdf.writeTo(it) }
            cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) { cb.onWriteFailed(e.message) } finally { pdf.close() }
    }

    private fun cargar(f: File): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        var s = 1; while (o.outWidth / s > 3600 || o.outHeight / s > 3600) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }
}
