package es.pizarro.fotomaton

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object Qr {
    /** QR como SVG en unidades de módulo (la pantalla lo escala). Mismo aspecto que el de la Raspberry. */
    fun svg(texto: String, color: String = "#1c2a44"): String {
        val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, 0, 0,
            mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
        val w = m.width; val h = m.height
        val d = StringBuilder()
        for (y in 0 until h) {
            var x = 0
            while (x < w) {
                if (m[x, y]) { var l = 1; while (x + l < w && m[x + l, y]) l++; d.append("M$x ${y}h${l}v1h-${l}z"); x += l } else x++
            }
        }
        return """<svg viewBox="0 0 $w $h" class="segno" shape-rendering="crispEdges"><path fill="#fff" d="M0 0h${w}v${h}h-${w}z"/><path class="qrline" fill="$color" d="$d"/></svg>"""
    }
}
