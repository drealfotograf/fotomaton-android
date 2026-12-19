package es.pizarro.fotomaton

/** Ajustes del operador en la tablet: PIN, evento, cámara, estado y prueba general. Solo se abre desde la propia tablet. */
object PaginaAndroid {
    val html = """<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Ajustes del fotomatón</title>
<style>body{font-family:system-ui,sans-serif;background:#16233a;color:#fff;margin:0;padding:24px;max-width:620px;font-size:17px}
h1{font-size:24px;margin:0 0 4px}h2{font-size:18px;margin:28px 0 4px;color:#e8c58f}label{display:block;margin:14px 0 6px;font-weight:600}
input,select,button{font-size:18px;padding:12px;border-radius:10px;border:0;width:100%;box-sizing:border-box}
button{background:#e8c58f;color:#16233a;font-weight:700;margin-top:14px}button.sec{background:#33486d;color:#fff}
.e{margin-top:10px;padding:12px;background:#243656;border-radius:10px;white-space:pre-line}a{color:#e8c58f}
.ok{color:#8fe3a0}.mal{color:#ff9b9b}#app{display:none}.msg{margin-top:10px;min-height:1.2em}</style></head><body>
<div id="login"><h1>Ajustes del fotomatón</h1><p id="lt"></p>
<input id="pin" type="password" inputmode="numeric" autocomplete="off" placeholder="PIN"><button id="entrar">Entrar</button><div class="msg mal" id="lm"></div>
<p><a href="/">← Volver al fotomatón</a></p></div>
<div id="app"><h1>Ajustes del fotomatón</h1><div class="e" id="estado">…</div>
<h2>Evento</h2><label>Nombre del evento (da nombre a la carpeta de fotos)</label><input id="nombre"><label>Subtítulo o fecha (sale en la pantalla de inicio)</label><input id="subt">
<button id="gev">Guardar evento</button><div class="msg" id="mev"></div>
<h2>Cámara</h2><label>Cámara a usar</label>
<select id="modo"><option value="auto">Automática (USB si está; si no, la de la tablet)</option><option value="usb">Solo la cámara USB</option><option value="tablet">Solo la cámara de la tablet</option></select>
<label>Cámara de la tablet</label><select id="lente"><option value="frontal">Frontal (el invitado se ve)</option><option value="trasera">Trasera</option></select>
<button id="gc">Guardar cámara</button><div class="msg" id="mc"></div>
<h2>Impresión</h2><p>La foto se manda a la ventana de impresión de Android: elige la impresora, el papel y las copias y pulsa «Imprimir». La impresora necesita su servicio de impresión instalado en la tablet (Ajustes de Android → Impresión).</p>
<label>Botón «Imprimir» en la pantalla final</label><select id="imp"><option value="1">Sí</option><option value="0">No</option></select><button id="gi">Guardar</button><div class="msg" id="mi"></div>
<h2>Prueba general</h2><button class="sec" id="prueba">Hacer la prueba (foto real, guardado, Wi-Fi, espacio, batería)</button><div class="e" id="rp" style="display:none"></div>
<h2>PIN</h2><label>PIN actual</label><input id="pa" type="password" inputmode="numeric"><label>PIN nuevo (6 a 12 cifras)</label><input id="pn" type="password" inputmode="numeric">
<button class="sec" id="gp">Cambiar PIN</button><div class="msg" id="mp"></div>
<p><a href="/">← Volver al fotomatón</a></p></div>
<script>
let T='';const ${'$'}=i=>document.getElementById(i);
async function api(r,f){const o={headers:{'X-Token':T}};if(f){o.method='POST';o.headers['Content-Type']='application/x-www-form-urlencoded; charset=utf-8';o.body=new URLSearchParams(f).toString()}
 const x=await fetch(r,o);const j=await x.json().catch(()=>({}));if(!x.ok)throw new Error(j.detail||'Error');return j}
async function inicio(){const s=await fetch('/api/android/sesion').then(x=>x.json());
 ${'$'}('lt').textContent=s.pin_definido?'Escribe el PIN del operador.':'Primera vez: elige un PIN de 6 a 12 cifras. Lo pedirá siempre que se abran estos ajustes.';
 ${'$'}('entrar').textContent=s.pin_definido?'Entrar':'Crear PIN y entrar'}
${'$'}('entrar').onclick=async()=>{try{const x=await fetch('/api/android/login',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({pin:${'$'}('pin').value}).toString()});const j=await x.json();
 if(!x.ok)throw new Error(j.detail);T=j.token;${'$'}('login').style.display='none';${'$'}('app').style.display='block';await carga()}catch(e){${'$'}('lm').textContent=e.message}};
async function carga(){const e=await api('/api/android/estado');const c=await api('/api/android/camara');
 ${'$'}('imp').value=e.impresion.activa?'1':'0';${'$'}('nombre').value=e.evento||'';${'$'}('subt').value=e.subtitulo||'';${'$'}('modo').value=c.modo;${'$'}('lente').value=c.lente;
 const cam=e.camera;const w=e.wifi;
 ${'$'}('estado').textContent='Versión '+e.version+' · encendida hace '+e.minutos_encendida+' min\nFotos hechas: '+e.fotos+' (originales: '+e.originales+')\nEspacio libre: '+e.libre_mb+' MB'
 +(e.bateria!=null?'\nBatería: '+e.bateria+' %'+(e.cargando?' (cargando)':''):'')+'\nCámara: '+(cam.connected?cam.model+(cam.reserva?' (reserva)':''):'sin cámara')
 +'\nWi-Fi propia: '+(w.activa?w.ssid:'apagada — '+w.error)+'\nCarpeta: '+e.carpeta+(e.alertas.length?'\n⚠ '+e.alertas.map(a=>a.titulo).join(' · '):'')}
function msg(id,t,ok){${'$'}(id).textContent=t;${'$'}(id).className='msg '+(ok?'ok':'mal')}
${'$'}('gev').onclick=async()=>{try{const j=await api('/api/android/evento',{nombre:${'$'}('nombre').value,subtitulo:${'$'}('subt').value});msg('mev','Guardado. Carpeta: '+j.carpeta+'. Vuelve al inicio para ver el cambio.',1);carga()}catch(e){msg('mev',e.message,0)}};
${'$'}('gc').onclick=async()=>{try{await api('/api/android/camara',{modo:${'$'}('modo').value,lente:${'$'}('lente').value});msg('mc','Guardado',1);carga()}catch(e){msg('mc',e.message,0)}};
${'$'}('gi').onclick=async()=>{try{await api('/api/android/impresion',{on:${'$'}('imp').value});msg('mi','Guardado',1);carga()}catch(e){msg('mi',e.message,0)}};
${'$'}('gp').onclick=async()=>{try{await api('/api/android/pin',{actual:${'$'}('pa').value,nuevo:${'$'}('pn').value});msg('mp','PIN cambiado. Vuelve a entrar.',1);T=''}catch(e){msg('mp',e.message,0)}};
${'$'}('prueba').onclick=async()=>{const r=${'$'}('rp');r.style.display='block';r.textContent='Haciendo la prueba…';try{const j=await api('/api/android/prueba',{x:1});
 r.innerHTML='';j.pasos.forEach(p=>{const d=document.createElement('div');d.className=p.ok?'ok':'mal';d.textContent=(p.ok?'✓ ':'✗ ')+p.paso+': '+p.detalle;r.appendChild(d)});
 const t=document.createElement('b');t.textContent=j.ok?'Todo listo para el evento':'Hay algo que revisar';r.appendChild(t)}catch(e){r.textContent=e.message}};
inicio();
</script></body></html>"""
}
