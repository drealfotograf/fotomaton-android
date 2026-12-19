package es.pizarro.fotomaton

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.WindowManager
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * La cámara de la propia tablet (Camera2). Es la cámara de reserva cuando no hay una cámara USB.
 *  · Se abre al usarla y se cierra a los [CIERRE_MS] sin uso (libera la cámara y la batería).
 *  · Imagen en directo ~1280×720 en JPEG (frontal: en espejo, como un espejo de verdad); la foto sale sin espejo.
 *  · No hay copia en tarjeta: la foto solo queda en la tablet.
 */
class CamaraTablet(private val ctx: Context, private val ajustes: Ajustes) : Camara {
    private val gestor = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val hilo = HandlerThread("camara-tablet").apply { start() }
    private val h = Handler(hilo.looper)

    private var dispositivo: CameraDevice? = null
    private var sesion: CameraCaptureSession? = null
    private var lector: ImageReader? = null      // imagen en directo (YUV)
    private var lectorFoto: ImageReader? = null  // foto (JPEG)
    private var lenteAbierta: String? = null
    private var grados = 0
    private var frontal = false
    @Volatile private var ultimaVista: ByteArray? = null
    @Volatile private var fotoPendiente: CountDownLatch? = null
    @Volatile private var fotoBytes: ByteArray? = null
    @Volatile private var ultimoUso = 0L

    private fun lente() = ajustes.leer(ClavesAjustes.LENTE_TABLET) ?: "frontal"
    private fun idCamara(frontal: Boolean): String? = gestor.cameraIdList.firstOrNull {
        val l = gestor.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING)
        l == (if (frontal) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK)
    } ?: gestor.cameraIdList.firstOrNull()

    private fun permiso() = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun disponible() = permiso() && try { gestor.cameraIdList.isNotEmpty() } catch (e: Exception) { false }

    override fun estado() = buildJsonObject {
        val ok = disponible()
        put("connected", ok); put("model", if (ok) "Cámara de la tablet (${lente()})" else "")
        putJsonObject("perfil") { put("id", "tablet"); put("nombre", "Cámara de la tablet"); put("tipo", ""); put("mp", 0); put("jpeg", "L"); putJsonArray("consejos") {} }
        put("libgphoto2", ""); put("tarjeta", false); put("reserva", false)
    }

    // ———————————————— uso ————————————————

    override fun vista(): ByteArray {
        asegurarAbierta()
        val t0 = System.currentTimeMillis()
        while (ultimaVista == null && System.currentTimeMillis() - t0 < 4000) Thread.sleep(50)
        return ultimaVista ?: throw CamaraError("La cámara de la tablet no da imagen")
    }

    @Synchronized override fun capturar(destino: File) {
        asegurarAbierta()
        val s = sesion ?: throw CamaraError("La cámara de la tablet no está lista")
        val d = dispositivo!!
        val cerrojo = CountDownLatch(1); fotoPendiente = cerrojo; fotoBytes = null
        val req = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(lectorFoto!!.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.JPEG_ORIENTATION, grados)
            set(CaptureRequest.JPEG_QUALITY, 95.toByte())
        }.build()
        s.capture(req, null, h)
        if (!cerrojo.await(8, TimeUnit.SECONDS)) throw CamaraError("La cámara de la tablet no respondió")
        val jpg = fotoBytes ?: throw CamaraError("La cámara de la tablet no dio la foto")
        destino.parentFile?.mkdirs()
        destino.writeBytes(jpg)          // el JPEG ya lleva su orientación (EXIF)
        ultimoUso = System.currentTimeMillis()
    }

    override fun cerrar() { cerrarCamara(); hilo.quitSafely() }

    // ———————————————— apertura ————————————————

    @Synchronized private fun asegurarAbierta() {
        if (!permiso()) throw CamaraError("Falta el permiso de cámara de la tablet")
        ultimoUso = System.currentTimeMillis()
        val quiere = lente()
        if (sesion != null && lenteAbierta == quiere) return
        cerrarCamara()
        abrir(quiere)
        h.removeCallbacks(vigilante); h.postDelayed(vigilante, CIERRE_MS)
    }

    private val vigilante = object : Runnable {
        override fun run() {
            if (System.currentTimeMillis() - ultimoUso > CIERRE_MS) synchronized(this@CamaraTablet) { cerrarCamara() }
            else h.postDelayed(this, 5000)
        }
    }

    private fun abrir(lenteNombre: String) {
        frontal = lenteNombre == "frontal"
        val id = idCamara(frontal) ?: throw CamaraError("La tablet no tiene cámara")
        val car = gestor.getCameraCharacteristics(id)
        val mapa = car.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
        frontal = car.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        grados = girar(car)
        val pv = mapa.getOutputSizes(ImageFormat.YUV_420_888).filter { it.width <= 1280 && it.height <= 960 }.maxByOrNull { it.width * it.height }
            ?: mapa.getOutputSizes(ImageFormat.YUV_420_888).minByOrNull { it.width * it.height }!!
        val fo = mapa.getOutputSizes(ImageFormat.JPEG).filter { it.width * it.height <= 12_500_000 }.maxByOrNull { it.width * it.height }
            ?: mapa.getOutputSizes(ImageFormat.JPEG).first()

        lector = ImageReader.newInstance(pv.width, pv.height, ImageFormat.YUV_420_888, 2).also { it.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.use { im -> ultimaVista = aJpeg(im) } }, h) }
        lectorFoto = ImageReader.newInstance(fo.width, fo.height, ImageFormat.JPEG, 2).also {
            it.setOnImageAvailableListener({ r ->
                r.acquireLatestImage()?.use { im ->
                    val b = im.planes[0].buffer; fotoBytes = ByteArray(b.remaining()).also { a -> b.get(a) }
                    fotoPendiente?.countDown()
                }
            }, h)
        }

        val listo = CountDownLatch(1); var fallo: String? = null
        @Suppress("MissingPermission")
        gestor.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(c: CameraDevice) {
                dispositivo = c
                c.createCaptureSession(listOf(lector!!.surface, lectorFoto!!.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        sesion = s
                        val r = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(lector!!.surface); set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }.build()
                        s.setRepeatingRequest(r, null, h); listo.countDown()
                    }
                    override fun onConfigureFailed(s: CameraCaptureSession) { fallo = "No se pudo configurar la cámara de la tablet"; listo.countDown() }
                }, h)
            }
            override fun onDisconnected(c: CameraDevice) { c.close(); dispositivo = null; sesion = null }
            override fun onError(c: CameraDevice, e: Int) { fallo = "Error de la cámara de la tablet ($e)"; c.close(); dispositivo = null; sesion = null; listo.countDown() }
        }, h)
        if (!listo.await(6, TimeUnit.SECONDS) || fallo != null) { val m = fallo ?: "La cámara de la tablet no abrió a tiempo"; cerrarCamara(); throw CamaraError(m) }
        lenteAbierta = lenteNombre
    }

    private fun cerrarCamara() {
        try { sesion?.close() } catch (_: Exception) {}
        try { dispositivo?.close() } catch (_: Exception) {}
        lector?.close(); lectorFoto?.close()
        sesion = null; dispositivo = null; lector = null; lectorFoto = null; lenteAbierta = null; ultimaVista = null
    }

    /** Grados que hay que girar la imagen del sensor para que salga derecha con la pantalla tal como está. */
    private fun girar(car: CameraCharacteristics): Int {
        val sensor = car.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val rot = (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        val pantalla = when (rot) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
        return if (frontal) (sensor + pantalla) % 360 else (sensor - pantalla + 360) % 360
    }

    /** YUV de la imagen en directo → JPEG, girado y (en la frontal) en espejo. */
    private fun aJpeg(im: Image): ByteArray {
        val w = im.width; val h2 = im.height
        val y = im.planes[0]; val u = im.planes[1]; val v = im.planes[2]
        val nv21 = ByteArray(w * h2 * 3 / 2)
        var pos = 0
        for (fila in 0 until h2) { for (col in 0 until w) nv21[pos++] = y.buffer.get(fila * y.rowStride + col * y.pixelStride) }
        for (fila in 0 until h2 / 2) for (col in 0 until w / 2) {
            nv21[pos++] = v.buffer.get(fila * v.rowStride + col * v.pixelStride)
            nv21[pos++] = u.buffer.get(fila * u.rowStride + col * u.pixelStride)
        }
        val crudo = ByteArrayOutputStream().also { YuvImage(nv21, ImageFormat.NV21, w, h2, null).compressToJpeg(Rect(0, 0, w, h2), 80, it) }.toByteArray()
        val m = Matrix().apply { if (grados != 0) postRotate(grados.toFloat()); if (frontal) postScale(-1f, 1f) }
        if (m.isIdentity) return crudo
        val bmp = BitmapFactory.decodeByteArray(crudo, 0, crudo.size)
        val g = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        return ByteArrayOutputStream().also { g.compress(Bitmap.CompressFormat.JPEG, 80, it); bmp.recycle(); g.recycle() }.toByteArray()
    }

    companion object { const val CIERRE_MS = 20_000L }
}
