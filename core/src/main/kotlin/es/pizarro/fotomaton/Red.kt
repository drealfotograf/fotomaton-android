package es.pizarro.fotomaton

/** Estado de la Wi-Fi que la tablet ofrece a los invitados. */
data class RedEstado(val activa: Boolean, val ssid: String = "", val clave: String = "", val ip: String? = null, val error: String? = null)

interface RedInvitados { fun estado(): RedEstado }

/** Sin Wi-Fi propia (pruebas en el ordenador, o la tablet sin hotspot): los invitados usan la Wi-Fi que ya tenga la tablet. */
object SinRed : RedInvitados { override fun estado() = RedEstado(false) }

object QrWifi {
    private fun esc(s: String) = buildString { s.forEach { if (it in "\\;,:\"") append('\\'); append(it) } }
    /** Texto estándar que entienden las cámaras de iPhone y Android para unirse a una Wi-Fi. */
    fun texto(ssid: String, clave: String) = if (clave.isEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;" else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(clave)};;"
}

/**
 * Script que se añade a la pantalla (sin tocar los archivos copiados de la Raspberry): cuando sale el QR de la foto
 * en la pantalla final, pone a su lado el QR de la Wi-Fi de la tablet con los dos pasos numerados.
 */
object ScriptAndroid {
    const val js = """
(function () {
  let wifi = null, hecho = '';
  const css = document.createElement('style');
  css.textContent = '#qr-wifi{display:flex;flex-direction:column;align-items:center;gap:6px}#qr-wifi b,.qr-paso{font:700 15px/1.2 sans-serif;text-align:center}.qr-one.dos{flex-wrap:wrap;justify-content:center;gap:14px 16px}.qr-one.dos .qr svg{width:140px;height:140px}.qr-one.dos .qr-text{flex-basis:100%;text-align:center}';
  document.head.appendChild(css);
  async function carga() { try { const r = await fetch('/api/android/wifi'); wifi = r.ok ? await r.json() : null; } catch (e) { wifi = null; } }
  function pinta() {
    const uno = document.querySelector('.qr-one'); const foto = document.getElementById('qr-photo');
    if (!uno || !foto || !foto.querySelector('svg')) return;
    const previo = document.getElementById('qr-wifi');
    if (!wifi || !wifi.activa) { if (previo) previo.remove(); uno.classList.remove('dos'); return; }
    if (previo && hecho === wifi.ssid) return;
    if (previo) previo.remove();
    const d = document.createElement('div'); d.id = 'qr-wifi';
    d.innerHTML = '<span class="qr-paso">1 · Conecta a la Wi-Fi</span><div class="qr">' + wifi.qr + '</div><b></b>';
    d.querySelector('b').textContent = wifi.ssid;
    uno.classList.add('dos'); uno.insertBefore(d, uno.firstChild); hecho = wifi.ssid;
    const t = document.getElementById('qr-title'); if (t && !t.dataset.a) { t.dataset.a = 1; t.textContent = '2 · ' + t.textContent; }
  }
  carga(); setInterval(carga, 20000);
  new MutationObserver(pinta).observe(document.body, { childList: true, subtree: true });
})();
"""
}
