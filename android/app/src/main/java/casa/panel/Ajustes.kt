package casa.panel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** Lo que la app recuerda: vínculo con la laptop, NAS, lado del control, última paleta y consumo del día. */
class Ajustes(c: Context) {
    private val p = c.getSharedPreferences("panel", Context.MODE_PRIVATE)

    // --- laptop ---
    val vinculada get() = p.getString("token", null) != null
    val token get() = p.getString("token", "")!!
    val huella get() = p.getString("huella", "")!!
    val puertoAgente get() = p.getInt("puerto", 8770)
    val puertoBusqueda get() = p.getInt("busqueda", 8771)
    val nombreLaptop get() = p.getString("nombre", "laptop")!!
    var ipsLaptop: List<String>
        get() = p.getString("lan", "")!!.split(',').filter { it.isNotEmpty() }
        set(v) { val t = v.joinToString(","); if (t != p.getString("lan", "")) p.edit().putString("lan", t).apply() }

    fun vincular(r: JSONObject, huella: String) = p.edit()
        .putString("token", r.getString("token")).putString("huella", huella).putString("nombre", r.optString("nombre", "laptop"))
        .putInt("puerto", r.optInt("puerto", 8770)).putInt("busqueda", r.optInt("busqueda", 8771))
        .putString("lan", (r.optJSONArray("lan") ?: JSONArray()).let { a -> (0 until a.length()).joinToString(",") { a.getString(it) } })
        .apply()

    // --- tu casa: llega de ajustes.toml de la laptop y queda guardada para cuando esté apagada ---
    var casa = Casa(p.getString("casa", null))
        private set

    /** Guarda lo recibido; true si cambió algo. */
    fun recibirCasa(j: JSONObject): Boolean {
        val t = j.toString(); if (t == p.getString("casa", null)) return false
        p.edit().putString("casa", t).apply(); casa = Casa(t); return true
    }

    /** Dirección escrita a mano en este aparato; vacía usa la de la laptop. */
    var nasManual: String
        get() = p.getString("nas", "")!!
        set(v) = p.edit().putString("nas", v).apply()
    val nas get() = nasManual.ifEmpty { casa.nas }
    val tele get() = if (nasManual.isNotEmpty() && casa.tele == casa.nas) nasManual else casa.tele

    // --- aspecto ---
    var teleALaDerecha: Boolean
        get() = p.getBoolean("tele_derecha", true)
        set(v) = p.edit().putBoolean("tele_derecha", v).apply()
    var tema: String?
        get() = p.getString("tema", null)
        set(v) = p.edit().putString("tema", v).apply()

    /** Última lectura de los discos: el espacio cambia lento y sirve aunque la laptop esté apagada. */
    var discos: String?
        get() = p.getString("discos", null)
        set(v) = p.edit().putString("discos", v).apply()

    // --- consumo estimado de hoy ---
    fun consumoDeHoy(): Pair<Double, Double> =
        if (p.getString("dia", "") == LocalDate.now().toString()) p.getFloat("wh", 0f).toDouble() to p.getFloat("horas", 0f).toDouble() else 0.0 to 0.0

    fun guardarConsumo(wh: Double, horas: Double) =
        p.edit().putString("dia", LocalDate.now().toString()).putFloat("wh", wh.toFloat()).putFloat("horas", horas.toFloat()).apply()
}

/** Una app o salida de sonido de la tele. */
class Boton(val nombre: String, val id: String)

/** Lo propio de cada casa: direcciones, discos y apps de la tele. Se edita en la laptop, en ajustes.toml. */
class Casa(texto: String?) {
    private val j = runCatching { JSONObject(texto!!) }.getOrDefault(JSONObject())
    val nas: String = j.optString("nas")
    val puertoGlances = j.optInt("glances", 61208)
    val discos = j.optJSONArray("discos").let { a -> List(a?.length() ?: 0) { a!!.getString(it) } }
    val consumoBase = j.optDouble("consumo_base", 30.0)
    val consumoCpu = j.optDouble("consumo_cpu", 50.0)
    val tele: String = j.optString("tele")
    val puertoTele = j.optInt("puerto_tele", 8765)
    val apps = botones("apps")
    val cortas = botones("cortas")
    val sonido = botones("sonido")

    private fun botones(k: String) = j.optJSONArray(k).let { a -> List(a?.length() ?: 0) { a!!.getJSONObject(it).run { Boton(getString("nombre"), getString("id")) } } }
}
