package es.pizarro.fotomaton

/** Página de ajustes de la tablet (de momento solo la cámara). Solo se abre desde la propia tablet. */
object PaginaAndroid {
    val html = """<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Ajustes de la tablet</title>
<style>body{font-family:system-ui,sans-serif;background:#16233a;color:#fff;margin:0;padding:24px;max-width:560px}
h1{font-size:22px}label{display:block;margin:18px 0 6px;font-weight:600}select,button{font-size:18px;padding:12px;border-radius:10px;border:0;width:100%}
button{background:#e8c58f;color:#16233a;font-weight:700;margin-top:22px}.e{margin-top:18px;padding:12px;background:#243656;border-radius:10px}a{color:#e8c58f}</style></head>
<body><h1>Cámara</h1>
<label>Cámara a usar</label>
<select id="modo"><option value="auto">Automática (USB si está; si no, la de la tablet)</option>
<option value="usb">Solo la cámara USB</option><option value="tablet">Solo la cámara de la tablet</option></select>
<label>Cámara de la tablet</label>
<select id="lente"><option value="frontal">Frontal (el invitado se ve)</option><option value="trasera">Trasera</option></select>
<button id="g">Guardar</button>
<div class="e" id="e">…</div><p><a href="/">← Volver al fotomatón</a></p>
<script>
const e=document.getElementById('e');
async function carga(){const r=await fetch('/api/android/camara').then(x=>x.json());
 document.getElementById('modo').value=r.modo;document.getElementById('lente').value=r.lente;
 const c=r.camera;e.textContent=(c.connected?'En uso: '+c.model:'Sin cámara')+(c.reserva?' (reserva)':'');}
document.getElementById('g').onclick=async()=>{const f=new FormData();f.append('modo',document.getElementById('modo').value);f.append('lente',document.getElementById('lente').value);
 await fetch('/api/android/camara',{method:'POST',body:f});await carga();};
carga();
</script></body></html>"""
}
