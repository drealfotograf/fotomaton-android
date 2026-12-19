package es.pizarro.fotomaton

/** Página que ve el móvil del invitado al escanear el QR (Fase 1: sencilla; después se traduce y añade formatos de Instagram). */
object Invitados {
    fun pagina(evento: String, pid: String): String = """<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(evento)}</title>
<style>body{margin:0;font-family:system-ui,sans-serif;background:#16233a;color:#fff;text-align:center}
img{max-width:100%;max-height:70vh;margin-top:16px;border-radius:8px}h1{font-size:20px;margin:16px}
a.b{display:inline-block;margin:20px;padding:14px 28px;border-radius:30px;background:#e8c58f;color:#16233a;font-weight:700;text-decoration:none}</style></head>
<body><h1>${esc(evento)}</h1><img src="/media/finales/$pid.jpg" alt="Tu foto"><br>
<a class="b" href="/descargar/$pid">Guardar la foto</a></body></html>"""

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
