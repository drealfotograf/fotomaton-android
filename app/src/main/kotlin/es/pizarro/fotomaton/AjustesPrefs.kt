package es.pizarro.fotomaton

import android.content.Context

class AjustesPrefs(ctx: Context) : Ajustes {
    private val p = ctx.getSharedPreferences("fotomaton", Context.MODE_PRIVATE)
    override fun leer(clave: String): String? = p.getString(clave, null)
    override fun guardar(clave: String, valor: String) { p.edit().putString(clave, valor).apply() }
}
