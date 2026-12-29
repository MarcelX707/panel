package casa.panel.pantalla

import android.view.View
import casa.panel.Ajustes
import casa.panel.Boton
import casa.panel.red.AgenteCliente
import casa.panel.red.NasCliente
import casa.panel.red.TeleCliente
import casa.panel.vista.Cabecera
import casa.panel.vista.Placa
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Lo que las tarjetas necesitan de la actividad. */
interface Panel {
    val agente: AgenteCliente
    val tele: TeleCliente
    val nas: NasCliente
    val ajustes: Ajustes
    fun avisar(t: String)
    fun preguntar(titulo: String, texto: String, codigo: String?, si: String, no: String, peligro: Boolean, alElegir: (Boolean) -> Unit)
}

val ES: Locale = Locale.forLanguageTag("es")

fun JSONArray.objetos(): List<JSONObject> = List(length()) { getJSONObject(it) }
fun View.ver(si: Boolean) { val v = if (si) View.VISIBLE else View.GONE; if (visibility != v) visibility = v }

/** 1,8 GB · 940 MB · 2 TB, en unidades decimales como el explorador de archivos. */
fun tamano(b: Long): String {
    fun n(v: Double, d: Int) = String.format(ES, "%.${d}f", v).let { if (d > 0) it.removeSuffix(",0") else it }
    return when {
        b >= 995_000_000_000 -> n(b / 1e12, 1) + " TB"
        b >= 9_950_000_000 -> n(b / 1e9, 0) + " GB"
        b >= 995_000_000 -> n(b / 1e9, 1) + " GB"
        else -> n(b / 1e6, 0) + " MB"
    }
}

fun reloj(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** «Usado 38% · renueva 16:40»; el número grande de la tarjeta es lo que queda. */
fun usado(porcentaje: Int, seg: Long): String {
    if (seg < 0) return "Usado $porcentaje%"
    if (seg == 0L) return "Recién renovado"
    val z = Instant.ofEpochSecond(seg).atZone(ZoneId.systemDefault())
    val hora = z.format(DateTimeFormatter.ofPattern("HH:mm"))
    val dias = z.toLocalDate().toEpochDay() - LocalDate.now().toEpochDay()
    return "Usado $porcentaje% · " + when {
        dias <= 0L -> "renueva $hora"
        dias < 7 -> "${z.dayOfWeek.getDisplayName(TextStyle.SHORT, ES).trimEnd('.')} $hora"
        else -> "${z.dayOfMonth}/${z.monthValue}"
    }
}

/** App de ajustes de webOS, igual en todas las LG. */
const val AJUSTES_TELE = "com.palm.app.settings"

/** Reparte botones entre las placas que haya; las que sobran se esconden, y su fila si queda vacía. */
fun repartirBotones(placas: List<Placa>, botones: List<Boton>, alTocar: (Boton) -> Unit) {
    placas.forEachIndexed { i, p ->
        val b = botones.getOrNull(i)
        p.ver(b != null)
        if (b != null) { p.rotulo = b.nombre; p.setOnClickListener { alTocar(b) } }
    }
    placas.map { it.parent as android.view.ViewGroup }.distinct().forEach { f -> f.ver((0 until f.childCount).any { f.getChildAt(it).visibility == View.VISIBLE }) }
}

/** Estado común de los dos controles de la tele: conectada, apagada o sin NAS. */
class EncabezadoTele(private val panel: Panel, private val titulo: Cabecera, private val energia: Placa, private val cuerpo: View) {
    private var encendida = false

    init {
        energia.setOnClickListener {
            if (encendida) panel.tele.enviar("off") else { panel.tele.enviar("wake"); panel.avisar("Encendiendo la tele…") }
        }
    }

    fun poner(e: JSONObject?) {
        encendida = e?.optBoolean("on") == true
        titulo.nota = when {
            panel.ajustes.tele.isEmpty() -> "Sin configurar"
            e == null -> "Sin conexión"
            encendida -> "Conectada"
            !e.optBoolean("paired") -> "Sin emparejar"
            else -> "Apagada"
        }
        energia.isEnabled = e != null
        energia.nivel = if (encendida) "peligro" else "quieta"
        activar(cuerpo, encendida)
    }

    private fun activar(v: View, si: Boolean) {
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) activar(v.getChildAt(i), si)
        else if (v.isEnabled != si) v.isEnabled = si
    }
}
