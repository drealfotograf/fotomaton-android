package es.pizarro.fotomaton

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log

/** PTP sobre las dos «tuberías» (bulk) de la interfaz de imagen de la cámara. */
class UsbTransporte(private val con: UsbDeviceConnection, private val itf: UsbInterface, private val ent: UsbEndpoint, private val sal: UsbEndpoint) : PtpTransporte {
    override fun enviar(datos: ByteArray) {
        var o = 0
        while (o < datos.size) {
            val n = minOf(16384, datos.size - o)
            val r = con.bulkTransfer(sal, datos.copyOfRange(o, o + n), n, 5000)
            if (r < 0) throw java.io.IOException("No se pudo escribir en la cámara por USB")
            o += r
        }
    }
    override fun recibir(max: Int, esperaMs: Int): ByteArray {
        val b = ByteArray(max)
        val r = con.bulkTransfer(ent, b, max, esperaMs)
        return if (r <= 0) ByteArray(0) else b.copyOf(r)
    }
    override fun cerrar() { runCatching { con.releaseInterface(itf) }; runCatching { con.close() } }
}

/**
 * Busca la cámara conectada por USB, pide el permiso (una vez; si se marca «usar siempre» ya no vuelve a preguntar)
 * y entrega el transporte a [CamaraUsb]. Se entera de enchufes y desenchufes.
 */
class UsbAndroid(private val ctx: Context) {
    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    @Volatile private var pidiendo: String? = null
    @Volatile var ultimoMensaje = ""; private set

    private fun log(s: String) { ultimoMensaje = s; Log.i("Fotomaton/USB", s) }

    private fun esCamara(d: UsbDevice): Boolean {
        for (i in 0 until d.interfaceCount) if (d.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE) return true
        return false
    }
    private fun candidata(): UsbDevice? = usb.deviceList.values.firstOrNull { esCamara(it) }

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACCION_PERMISO -> { pidiendo = null; log(if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) "Permiso de USB concedido" else "Permiso de USB denegado") }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> log("Dispositivo USB conectado")
                UsbManager.ACTION_USB_DEVICE_DETACHED -> log("Dispositivo USB desconectado")
            }
        }
    }

    fun iniciar() {
        val f = IntentFilter().apply { addAction(ACCION_PERMISO); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receptor, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(receptor, f)
    }
    fun parar() { runCatching { ctx.unregisterReceiver(receptor) } }

    /** ¿Hay una cámara enchufada? Si falta el permiso, lo pide (y mientras tanto cuenta como «no disponible»). */
    fun hayCamara(): Boolean {
        val d = candidata() ?: return false
        if (usb.hasPermission(d)) return true
        if (pidiendo != d.deviceName) {
            pidiendo = d.deviceName
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            usb.requestPermission(d, PendingIntent.getBroadcast(ctx, 0, Intent(ACCION_PERMISO).setPackage(ctx.packageName), flags))
            log("Pidiendo permiso para usar la cámara USB")
        }
        return false
    }

    fun abrir(): PtpTransporte? {
        val d = candidata() ?: return null
        if (!usb.hasPermission(d)) return null
        for (n in 0 until d.interfaceCount) {
            val itf = d.getInterface(n)
            if (itf.interfaceClass != UsbConstants.USB_CLASS_STILL_IMAGE) continue
            var ent: UsbEndpoint? = null; var sal: UsbEndpoint? = null
            for (e in 0 until itf.endpointCount) {
                val ep = itf.getEndpoint(e)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_IN) ent = ep else sal = ep
            }
            if (ent == null || sal == null) continue
            val con = usb.openDevice(d) ?: throw java.io.IOException("Android no deja abrir la cámara USB")
            if (!con.claimInterface(itf, true)) { con.close(); throw java.io.IOException("Otra aplicación está usando la cámara") }
            log("Cámara USB abierta: ${d.productName ?: d.deviceName}")
            return UsbTransporte(con, itf, ent, sal)
        }
        return null
    }

    companion object { const val ACCION_PERMISO = "es.pizarro.fotomaton.USB_PERMISO" }
}
