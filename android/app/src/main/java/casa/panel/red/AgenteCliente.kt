package casa.panel.red

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import casa.panel.Ajustes
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors

/** Conexión con la laptop: primero por el cable y, si no está, por la red de la casa. */
class AgenteCliente(private val aj: Ajustes, private val oyente: Oyente) {
    interface Oyente {
        fun alEstado(e: JSONObject)
        fun alTema(t: JSONObject)
        fun alAjustes(a: JSONObject)
        /** [via] es "USB", "wifi" o null si no hay conexión. */
        fun alConectar(via: String?)
        fun alFallar(motivo: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    private val envios = Executors.newSingleThreadExecutor()
    @Volatile private var hilo: Thread? = null
    @Volatile private var actual: String? = null
    @Volatile private var abierta: javax.net.ssl.HttpsURLConnection? = null

    fun iniciar() {
        if (hilo != null || !aj.vinculada) return
        hilo = Thread({ escuchar() }, "agente").apply { isDaemon = true; start() }
    }

    fun detener() {
        hilo?.interrupt(); hilo = null; actual = null
        abierta?.let { c -> Thread { runCatching { c.disconnect() } }.start() }
    }

    private fun escuchar() {
        val yo = Thread.currentThread()
        val tls = TlsFijado(aj.huella)
        var vuelta = 0
        while (hilo === yo) {
            for (ip in listOf(CABLE) + aj.ipsLaptop) if (hilo === yo && leer(tls, ip, yo)) vuelta = 0
            if (hilo === yo && ++vuelta % 4 == 1) buscar()?.let { if (it !in aj.ipsLaptop) aj.ipsLaptop = listOf(it) + aj.ipsLaptop.take(3) }
            try { Thread.sleep(1500) } catch (_: InterruptedException) { return }
        }
    }

    private fun leer(tls: TlsFijado, ip: String, yo: Thread): Boolean {
        var conecto = false
        try {
            val c = tls.abrir("https://$ip:${aj.puertoAgente}/eventos")
            abierta = c
            c.setRequestProperty("Authorization", "Bearer ${aj.token}")
            if (c.responseCode == 401) { ui.post { oyente.alFallar("La laptop ya no reconoce esta tablet. Vincúlala otra vez.") }; Thread.sleep(8000); return false }
            if (c.responseCode != 200) return false
            conecto = true; actual = ip
            ui.post { oyente.alConectar(if (ip == CABLE) "USB" else "wifi") }
            c.inputStream.bufferedReader().use { r ->
                while (hilo === yo) {
                    val m = JSONObject(r.readLine() ?: break)
                    when (m.optString("t")) {
                        "estado" -> {
                            m.optJSONArray("lan")?.let { a -> if (a.length() > 0) aj.ipsLaptop = List(a.length()) { a.getString(it) } }
                            ui.post { if (hilo === yo) oyente.alEstado(m) }
                        }
                        "tema" -> ui.post { oyente.alTema(m) }
                        "ajustes" -> ui.post { oyente.alAjustes(m) }
                    }
                }
            }
        } catch (_: InterruptedException) { yo.interrupt()
        } catch (_: Exception) { // sin conexión: se prueba el camino siguiente
        } finally {
            abierta?.disconnect(); abierta = null
            if (conecto) { actual = null; ui.post { if (hilo === yo || hilo == null) oyente.alConectar(null) } }
        }
        return conecto
    }

    /** Pregunta en la red dónde está la laptop, por si el router le cambió la IP. */
    private fun buscar(): String? = runCatching {
        DatagramSocket().use { s ->
            s.broadcast = true; s.soTimeout = 1200
            val m = "panel?".toByteArray()
            s.send(DatagramPacket(m, m.size, InetAddress.getByName("255.255.255.255"), aj.puertoBusqueda))
            val r = DatagramPacket(ByteArray(64), 64); s.receive(r); r.address.hostAddress
        }
    }.getOrNull()

    /** Manda una orden: accion("cerrar", "id" to id). */
    fun accion(a: String, vararg datos: Pair<String, Any?>, siFalla: String? = "La laptop no pudo hacerlo", listo: ((Boolean) -> Unit)? = null) {
        val ip = actual ?: return oyente.alFallar("La laptop no está conectada").also { listo?.invoke(false) }
        val cuerpo = JSONObject().put("a", a).apply { datos.forEach { (k, v) -> put(k, v) } }
        envios.execute {
            val ok = runCatching { publicar(TlsFijado(aj.huella), "https://$ip:${aj.puertoAgente}/accion", cuerpo, aj.token).optBoolean("ok") }.getOrDefault(false)
            ui.post { if (!ok && siFalla != null) oyente.alFallar(siFalla); listo?.invoke(ok) }
        }
    }

    fun caratula(clave: String, listo: (Bitmap?) -> Unit) {
        val ip = actual ?: return
        Thread {
            val b = runCatching {
                val c = TlsFijado(aj.huella).abrir("https://$ip:${aj.puertoAgente}/caratula/$clave")
                c.setRequestProperty("Authorization", "Bearer ${aj.token}")
                val d = c.inputStream.use { it.readBytes() }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(d, 0, d.size, o)
                o.inJustDecodeBounds = false; o.inSampleSize = (minOf(o.outWidth, o.outHeight) / 320).coerceAtLeast(1)
                BitmapFactory.decodeByteArray(d, 0, d.size, o)
            }.getOrNull()
            ui.post { listo(b) }
        }.start()
    }

    /** Vincula por el cable. Solo ahí: nadie en el wifi puede meterse en medio. */
    fun vincular(codigo: String, listo: (String?) -> Unit) = Thread {
        val error = try {
            val tls = TlsFijado(null)
            val r = publicar(tls, "https://$CABLE:8770/emparejar", JSONObject().put("codigo", codigo).put("tablet", Build.MODEL), null)
            if (r.getString("huella") == tls.vista) { aj.vincular(r, tls.vista!!); null } else "El certificado de la laptop no coincide"
        } catch (_: java.io.FileNotFoundException) { "Ese código no sirve o ya venció"
        } catch (_: Exception) { "No encuentro la laptop por el cable. ¿Está corriendo el agente?" }
        ui.post { listo(error) }
    }.start()

    private fun publicar(tls: TlsFijado, url: String, cuerpo: JSONObject, token: String?): JSONObject {
        val c = tls.abrir(url)
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
        if (c.responseCode == 403 || c.responseCode == 401) { c.disconnect(); throw java.io.FileNotFoundException() }
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    }

    private companion object { const val CABLE = "127.0.0.1" }
}
