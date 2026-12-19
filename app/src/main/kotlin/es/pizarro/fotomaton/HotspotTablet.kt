package es.pizarro.fotomaton

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Wi-Fi propia de la tablet (LocalOnlyHotspot de Android): nombre y clave los pone el sistema (al azar) y son
 * los que se enseñan en el QR de Wi-Fi. No da internet a los móviles y no tiene portal cautivo.
 * Hace falta el permiso de ubicación y tener la ubicación del sistema encendida (lo exige Android).
 */
class HotspotTablet(private val ctx: Context) : RedInvitados {
    private val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val hilo = Handler(Looper.getMainLooper())
    @Volatile private var reserva: WifiManager.LocalOnlyHotspotReservation? = null
    @Volatile private var ssid = ""; @Volatile private var clave = ""
    @Volatile private var error: String? = "Todavía no se ha encendido la Wi-Fi de la tablet."
    @Volatile private var pidiendo = false

    fun tienePermisos(): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED)

    /** Intenta encender la Wi-Fi propia y lo reintenta cada 15 s mientras no lo consiga. */
    fun iniciar() { intentar(); hilo.postDelayed(object : Runnable { override fun run() { intentar(); hilo.postDelayed(this, 15_000) } }, 15_000) }

    @Synchronized private fun intentar() {
        if (reserva != null || pidiendo) return
        if (!tienePermisos()) { error = "Falta el permiso de ubicación (Android lo exige para crear la Wi-Fi de la tablet)."; return }
        pidiendo = true
        try {
            wifi.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: WifiManager.LocalOnlyHotspotReservation) {
                    pidiendo = false; reserva = r
                    if (Build.VERSION.SDK_INT >= 30) { val c = r.softApConfiguration; ssid = c.ssid ?: ""; clave = c.passphrase ?: "" }
                    else @Suppress("DEPRECATION") { val c = r.wifiConfiguration; ssid = c?.SSID?.trim('"') ?: ""; clave = c?.preSharedKey?.trim('"') ?: "" }
                    error = null; Log.i("Fotomaton/Wifi", "Wi-Fi propia encendida: $ssid")
                }
                override fun onStopped() { reserva = null; pidiendo = false; error = "La Wi-Fi de la tablet se apagó."; Log.i("Fotomaton/Wifi", "apagada") }
                override fun onFailed(motivo: Int) {
                    pidiendo = false; reserva = null
                    error = when (motivo) {
                        ERROR_NO_CHANNEL -> "No hay canal libre para la Wi-Fi de la tablet."
                        ERROR_TETHERING_DISALLOWED -> "Este equipo no permite crear la Wi-Fi propia."
                        ERROR_INCOMPATIBLE_MODE -> "Apaga el punto de acceso o el modo avión y vuelve a intentarlo."
                        else -> "No se pudo encender la Wi-Fi de la tablet. Enciende la ubicación del sistema."
                    }
                    Log.w("Fotomaton/Wifi", "fallo $motivo: $error")
                }
            }, hilo)
        } catch (e: Exception) { pidiendo = false; error = "No se pudo encender la Wi-Fi de la tablet: ${e.message}"; Log.w("Fotomaton/Wifi", e) }
    }

    fun parar() { hilo.removeCallbacksAndMessages(null); runCatching { reserva?.close() }; reserva = null }

    override fun estado(): RedEstado = if (reserva != null && ssid.isNotEmpty()) RedEstado(true, ssid, clave, ipPunto()) else RedEstado(false, error = error)

    /** IP de la tablet dentro de su propia Wi-Fi (la interfaz del punto de acceso). */
    fun ipPunto(): String? {
        val todas = try { NetworkInterface.getNetworkInterfaces().toList() } catch (e: Exception) { return null }
        val v4 = todas.filter { it.isUp && !it.isLoopback }.flatMap { i -> i.inetAddresses.toList().filterIsInstance<Inet4Address>().map { i.name to it.hostAddress!! } }
        return (v4.firstOrNull { (n, _) -> Regex("^(ap|swlan|softap|wlan[1-9])").containsMatchIn(n) } ?: v4.firstOrNull { (n, ip) -> ip.endsWith(".1") && !n.startsWith("rmnet") })?.second
    }

    /** Dirección que se pone en el QR de la foto: la del punto de acceso; si no hay, la de cualquier red local. */
    fun base(puerto: Int): String {
        val ip = ipPunto() ?: try {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") }
                .flatMap { it.inetAddresses.toList().filterIsInstance<Inet4Address>() }.firstOrNull { it.isSiteLocalAddress }?.hostAddress
        } catch (e: Exception) { null }
        return "http://${ip ?: "127.0.0.1"}:$puerto"
    }
}

/** Batería de la tablet. */
class SistemaAndroid(private val ctx: Context) : Sistema {
    private fun estado() = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    override fun bateria(): Int? { val i = estado() ?: return null; val n = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val m = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100); return if (n < 0) null else n * 100 / m }
    override fun cargando(): Boolean = (estado()?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
}
