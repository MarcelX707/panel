package casa.panel.red

import android.util.Base64
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/** Cliente WebSocket mínimo (RFC 6455) para mensajes de texto en la red local. */
class WebSocket(ip: String, puerto: Int, ruta: String) {
    private val s = Socket()
    private val entrada: DataInputStream
    private val azar = SecureRandom()

    init {
        try {
            s.connect(InetSocketAddress(ip, puerto), 2500); s.soTimeout = 45_000; s.tcpNoDelay = true
            entrada = DataInputStream(BufferedInputStream(s.getInputStream()))
            val clave = Base64.encodeToString(ByteArray(16).also(azar::nextBytes), Base64.NO_WRAP)
            s.getOutputStream().write(("GET $ruta HTTP/1.1\r\nHost: $ip:$puerto\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $clave\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray())
            if (!linea().contains(" 101 ")) throw IOException("sin WebSocket")
            while (linea().isNotEmpty()) Unit
        } catch (e: Exception) { s.close(); throw e }
    }

    private fun linea(): String {
        val b = StringBuilder()
        while (b.length < 4096) { val c = entrada.readUnsignedByte(); if (c == 10) break; if (c != 13) b.append(c.toChar()) }
        return b.toString()
    }

    /** Espera el siguiente mensaje de texto; null cuando el otro lado cierra. */
    fun recibir(): String? {
        val todo = java.io.ByteArrayOutputStream()
        while (true) {
            val a = entrada.readUnsignedByte(); val b = entrada.readUnsignedByte()
            val n = when (val x = b and 127) { 126 -> entrada.readUnsignedShort().toLong(); 127 -> entrada.readLong(); else -> x.toLong() }
            if (n !in 0..1_000_000) throw IOException("mensaje demasiado grande")
            val d = ByteArray(n.toInt()).also(entrada::readFully)
            when (a and 15) {
                8 -> return null
                9 -> mandar(10, d)
                0, 1 -> { todo.write(d); if (a and 128 != 0) return todo.toString("UTF-8") }
            }
        }
    }

    fun enviar(t: String) = mandar(1, t.toByteArray())

    @Synchronized private fun mandar(tipo: Int, d: ByteArray) {
        val m = ByteArray(4).also(azar::nextBytes)
        val o = java.io.ByteArrayOutputStream(d.size + 14)
        o.write(128 or tipo)
        when { d.size < 126 -> o.write(128 or d.size)
            d.size < 65536 -> { o.write(128 or 126); o.write(d.size shr 8); o.write(d.size and 255) }
            else -> throw IOException("mensaje demasiado grande") }
        o.write(m)
        d.forEachIndexed { i, x -> o.write(x.toInt() xor m[i and 3].toInt()) }
        s.getOutputStream().apply { write(o.toByteArray()); flush() }
    }

    fun cerrar() { runCatching { s.close() } }
}
