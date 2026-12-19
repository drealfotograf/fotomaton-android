package es.pizarro.fotomaton

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.widget.FrameLayout
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream

/**
 * Pantalla del fotomatón: un WebView a pantalla completa con la misma interfaz que la Raspberry,
 * hablando con el [Servidor] que corre dentro de la propia app (127.0.0.1:8000).
 */
class MainActivity : Activity() {
    private var servidor: Servidor? = null
    private lateinit var web: WebView
    private var camaraTablet: CamaraTablet? = null
    private var usbAndroid: UsbAndroid? = null
    private var hotspot: HotspotTablet? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pedir = buildList {
            add(Manifest.permission.CAMERA); add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (pedir.isNotEmpty()) requestPermissions(pedir.toTypedArray(), 1)

        val srv = try { arrancarServidor() } catch (e: Exception) {
            setContentView(TextView(this).apply { text = "No se pudo arrancar el fotomatón:\n${e.message}\n\n¿Falta la pantalla? Ejecuta scripts/sync-frontend.sh y vuelve a compilar."; setPadding(48, 48, 48, 48); textSize = 20f })
            return
        }
        servidor = srv

        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            setBackgroundColor(0xFF000000.toInt())
            overScrollMode = View.OVER_SCROLL_NEVER
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                // Solo se navega dentro de la propia app (nada de enlaces a internet)
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.host != "127.0.0.1"
            }
            loadUrl("http://127.0.0.1:$PUERTO/")
        }
        // Esquina oculta (arriba a la izquierda): 5 toques seguidos abren los ajustes de la tablet (cámara)
        val esquina = View(this).apply {
            var n = 0; var t0 = 0L
            setOnClickListener {
                val ahora = System.currentTimeMillis()
                n = if (ahora - t0 < 1500) n + 1 else 1; t0 = ahora
                if (n >= 5) { n = 0; web.loadUrl("http://127.0.0.1:$PUERTO/android") }
            }
        }
        val px = (80 * resources.displayMetrics.density).toInt()
        setContentView(FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(-1, -1))
            addView(esquina, FrameLayout.LayoutParams(px, px))
        })
    }

    private fun arrancarServidor(): Servidor {
        val recursos = object : Recursos { override fun abrir(ruta: String): InputStream? = try { assets.open(ruta) } catch (e: java.io.IOException) { null } }
        val leer = { n: String -> recursos.abrir("web/_datos/$n")?.bufferedReader()?.readText() ?: error("Falta web/_datos/$n") }
        val cfg = Json.parseToJsonElement(leer("config.json")) as JsonObject
        val est = Json.parseToJsonElement(leer("status.json")) as JsonObject
        val slug = cfg["event"]!!.jsonObject["slug"]!!.jsonPrimitive.content
        val raiz = getExternalFilesDir("Fotomaton") ?: filesDir      // sin permisos: carpeta propia de la app
        val img = AndroidImagenes()
        val ajustes = AjustesPrefs(this)
        val tablet = CamaraTablet(this, ajustes).also { camaraTablet = it }
        val u = UsbAndroid(this).also { it.iniciar(); usbAndroid = it }
        val usbCam = CamaraUsb(abrirTransporte = { u.abrir() }, hayCamara = { u.hayCamara() }, log = { android.util.Log.i("Fotomaton/Canon", it) })
        val camara = CamaraAuto(usb = usbCam, tablet = tablet, modo = { ModoCamara.de(ajustes.leer(ClavesAjustes.MODO_CAMARA)) })
        val hs = HotspotTablet(this).also { hotspot = it; it.iniciar() }
        return Servidor(PUERTO, recursos, Almacen(raiz, slug), camara, img, cfg, est, { hs.base(PUERTO) }, ajustes, red = hs, sistema = SistemaAndroid(this), impresion = ImpresionAndroid(this))
            .also { it.start(5000, false) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }

    @Deprecated("Los invitados no deben poder salir de la app")
    override fun onBackPressed() { /* bloqueado en modo fotomatón */ }

    override fun onDestroy() { servidor?.stop(); camaraTablet?.cerrar(); usbAndroid?.parar(); hotspot?.parar(); super.onDestroy() }

    companion object { const val PUERTO = 8000 }
}
