package casa.panel.red

import android.os.Handler
import android.os.Looper
import casa.panel.Ajustes
import org.json.JSONObject
import java.util.concurrent.Executors

/** Habla con el servicio de la carpeta tele/, que maneja la LG. */
class TeleCliente(private val aj: Ajustes, private val oyente: Oyente) {
    interface Oyente {
        /** null = no hay conexión con el servicio de la tele. */
        fun alEstadoTele(e: JSONObject?)
        fun alFallarTele(motivo: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    private val envios = Executors.newSingleThreadExecutor()
    @Volatile private var hilo: Thread? = null
    @Volatile private var ws: WebSocket? = null

    fun iniciar() {
        if (hilo != null || aj.tele.isEmpty()) return
        hilo = Thread({
            val yo = Thread.currentThread()
            while (hilo === yo) {
                var w: WebSocket? = null
                try {
                    w = WebSocket(aj.tele, aj.casa.puertoTele, "/ws"); ws = w
                    while (hilo === yo) {
                        val m = JSONObject(w.recibir() ?: break)
                        ui.post { if (hilo === yo) { if (m.has("error")) oyente.alFallarTele(m.getString("error")) else oyente.alEstadoTele(m) } }
                    }
                } catch (_: Exception) { // el NAS no responde: se reintenta
                } finally { w?.cerrar(); if (ws === w) ws = null }
                if (hilo === yo) ui.post { if (hilo === yo) oyente.alEstadoTele(null) }
                try { Thread.sleep(3000) } catch (_: InterruptedException) { return@Thread }
            }
        }, "tele").apply { isDaemon = true; start() }
    }

    fun detener() { hilo?.interrupt(); hilo = null; ws?.let { w -> envios.execute { w.cerrar() } }; ws = null }

    fun enviar(t: String, vararg datos: Pair<String, Any>) {
        val w = ws ?: return oyente.alFallarTele("El control de la tele no responde")
        val m = JSONObject().put("t", t).apply { datos.forEach { (k, v) -> put(k, v) } }.toString()
        envios.execute { runCatching { w.enviar(m) }.onFailure { w.cerrar() } }
    }

    fun tecla(k: String) = enviar("key", "k" to k)
    fun app(id: String) = enviar("app", "id" to id)
}
