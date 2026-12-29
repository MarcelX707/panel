package casa.panel.red

import android.annotation.SuppressLint
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * TLS que acepta un solo certificado: el que la laptop mostró al vincularla por el cable.
 * No depende de nombres ni autoridades, así que funciona igual por USB, por wifi y si cambia la IP.
 */
@SuppressLint("CustomX509TrustManager")
class TlsFijado(private val huella: String?) : X509TrustManager {
    /** Huella vista en la última conexión. Solo se usa al vincular, cuando aún no hay una fijada. */
    @Volatile var vista: String? = null
        private set

    private val fabrica = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@TlsFijado), null) }.socketFactory

    override fun checkServerTrusted(cadena: Array<X509Certificate>, tipo: String) {
        val h = MessageDigest.getInstance("SHA-256").digest(cadena[0].encoded).joinToString("") { "%02x".format(it) }
        vista = h
        if (huella != null && h != huella) throw CertificateException("Este equipo no es la laptop vinculada")
    }

    override fun checkClientTrusted(cadena: Array<X509Certificate>, tipo: String) = throw CertificateException()
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    fun abrir(url: String): HttpsURLConnection = (URL(url).openConnection() as HttpsURLConnection).apply {
        sslSocketFactory = fabrica
        setHostnameVerifier { _, _ -> true }  // la identidad la da la huella, no el nombre
        connectTimeout = 1800; readTimeout = 10_000; useCaches = false
    }
}
