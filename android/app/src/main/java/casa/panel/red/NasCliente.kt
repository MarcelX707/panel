package casa.panel.red

import android.os.Handler
import android.os.Looper
import casa.panel.Ajustes
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Disco(val nombre: String, val total: Long, val libre: Long, val temp: Int?) {
    val uso get() = if (total > 0) 1f - libre.toFloat() / total else 0f
}

data class EstadoNas(
    val cpu: Double, val ram: Double, val temp: Int?, val discos: List<Disco>,
    val vatios: Double, val kwhHoy: Double,
)

/** Lee Glances: CPU, memoria, temperatura y los discos que alcance a ver. Con ZimaOS, los discos llegan completos por el agente. */
class NasCliente(private val aj: Ajustes, private val alLeer: (EstadoNas?) -> Unit) {
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var hilo: Thread? = null
    /** Vatios medidos de la CPU, si la laptop los trae de ZimaOS. */
    @Volatile var cpuMedida: Double? = null

    fun iniciar() {
        if (hilo != null || aj.nas.isEmpty()) return
        hilo = Thread({
            val yo = Thread.currentThread()
            var discos = emptyList<Disco>(); var n = 0; var fallos = 0; var antes = 0L
            var (wh, horas) = aj.consumoDeHoy()
            while (hilo === yo) {
                try {
                    val cpu = JSONObject(pedir(aj.casa.puertoGlances, "/api/4/cpu")).getDouble("total")
                    val ram = JSONObject(pedir(aj.casa.puertoGlances, "/api/4/mem")).getDouble("percent")
                    val temp = temperatura(JSONArray(pedir(aj.casa.puertoGlances, "/api/4/sensors")))
                    if (n++ % 10 == 0) discos = deGlances()
                    // Sin enchufe medidor, el total se estima: una base fija (placa y discos) + CPU, medida o calculada.
                    val w = aj.casa.consumoBase + (cpuMedida?.div(.8) ?: (aj.casa.consumoCpu * cpu / 100))
                    val ahora = System.currentTimeMillis()
                    if (aj.consumoDeHoy().second == 0.0 && horas > .01) { wh = 0.0; horas = 0.0 }  // cambió el día
                    val paso = if (antes == 0L) 1 / 1200.0 else ((ahora - antes) / 3_600_000.0).coerceAtMost(.01)
                    antes = ahora; wh += w * paso; horas += paso
                    if (n % 10 == 1) aj.guardarConsumo(wh, horas)
                    // El NAS no se apaga con la tablet: el promedio visto se extiende a todo el día.
                    val hora = java.time.LocalTime.now().toSecondOfDay() / 3600.0
                    val e = EstadoNas(cpu, ram, temp, discos, w, wh / horas * hora / 1000)
                    fallos = 0
                    ui.post { if (hilo === yo) alLeer(e) }
                } catch (_: Exception) {
                    if (++fallos == 2) ui.post { if (hilo === yo) alLeer(null) }
                }
                try { Thread.sleep(3000) } catch (_: InterruptedException) { return@Thread }
            }
        }, "nas").apply { isDaemon = true; start() }
    }

    fun detener() { hilo?.interrupt(); hilo = null }

    private fun pedir(puerto: Int, ruta: String): String {
        val c = URL("http://${aj.nas}:$puerto$ruta").openConnection() as HttpURLConnection
        c.connectTimeout = 2500; c.readTimeout = 5000
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun objetos(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }

    private fun temperatura(a: JSONArray): Int? {
        val t = objetos(a).filter { it.optString("unit") == "C" && it.optDouble("value", -1.0) in 1.0..120.0 }
        val cpu = t.firstOrNull { it.optString("label").startsWith("Package") }
            ?: t.filter { it.optString("label").startsWith("Core") }.maxByOrNull { it.getDouble("value") } ?: t.firstOrNull()
        return cpu?.getDouble("value")?.toInt()
    }

    /** Dentro de un contenedor Glances suele ver solo el disco del sistema, montado en /etc. */
    private fun deGlances() = objetos(JSONArray(pedir(aj.casa.puertoGlances, "/api/4/fs"))).distinctBy { it.getString("device_name") }.map {
        val m = it.getString("mnt_point")
        Disco(if (m == "/" || m.startsWith("/etc/")) "Sistema" else m.substringAfterLast('/'), it.getLong("size"), it.getLong("free"), null)
    }
}
