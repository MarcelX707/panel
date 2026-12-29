package casa.panel

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import casa.panel.pantalla.Controles
import casa.panel.pantalla.ES
import casa.panel.pantalla.Inicio
import casa.panel.pantalla.Panel
import casa.panel.pantalla.ver
import casa.panel.red.AgenteCliente
import casa.panel.red.NasCliente
import casa.panel.red.TeleCliente
import casa.panel.tema.Paleta
import casa.panel.tema.Tema
import casa.panel.vista.Campo
import casa.panel.vista.Etiqueta
import casa.panel.vista.HojaRegistro
import casa.panel.vista.Placa
import casa.panel.vista.dp
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** La única actividad: arma las dos pantallas y reparte lo que llega de la laptop, el NAS y la tele. */
class MainActivity : Activity(), Panel, AgenteCliente.Oyente, TeleCliente.Oyente {
    private lateinit var aj: Ajustes
    override val ajustes get() = aj
    override lateinit var agente: AgenteCliente
    override lateinit var tele: TeleCliente
    override lateinit var nas: NasCliente
    private lateinit var inicio: Inicio
    private lateinit var controles: Controles
    private lateinit var raiz: HojaRegistro
    private val ui = Handler(Looper.getMainLooper())
    private var via: String? = null; private var hayNas = false; private var teleLista: Boolean? = null
    private var ajustesAbiertos: Dialog? = null
    private var codigoRecibido = ""

    /** Botón de navegación, pantalla que abre y título. La tablet tiene dos; el teléfono, tres. */
    private class Pagina(val boton: Int, val pantalla: Int, val titulo: String)
    private var telefono = false
    private var pagina = 0
    private val paginas by lazy {
        if (telefono) listOf(Pagina(R.id.ir_inicio, R.id.pantalla_inicio, "Inicio"), Pagina(R.id.ir_laptop, R.id.pantalla_laptop, "Laptop"), Pagina(R.id.ir_tele, R.id.pantalla_tele, "Tele"))
        else listOf(Pagina(R.id.ir_inicio, R.id.pantalla_inicio, ""), Pagina(R.id.ir_controles, R.id.pantalla_controles, "Controles"))
    }

    /** Los planos tienen un tamaño fijo en dp (1334 x 834 la tablet, 412 de ancho el teléfono): se ajusta la densidad para que calcen justo. */
    override fun attachBaseContext(base: Context) {
        telefono = base.resources.configuration.smallestScreenWidthDp < 600
        val m = base.getSystemService(WindowManager::class.java).let {
            if (android.os.Build.VERSION.SDK_INT >= 30) it.maximumWindowMetrics.bounds.let { b -> b.width() to b.height() }
            else android.util.DisplayMetrics().also { d -> @Suppress("DEPRECATION") it.defaultDisplay.getRealMetrics(d) }.let { d -> d.widthPixels to d.heightPixels }
        }
        val c = Configuration(base.resources.configuration)
        c.densityDpi = if (telefono) (minOf(m.first, m.second) / ANCHO_TELEFONO * 160).toInt() else (minOf(maxOf(m.first, m.second) / ANCHO, minOf(m.first, m.second) / ALTO) * 160).toInt()
        c.fontScale = 1f
        super.attachBaseContext(base.createConfigurationContext(c))
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        aj = Ajustes(this)
        requestedOrientation = if (telefono) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        setContentView(if (telefono) R.layout.telefono else R.layout.panel)
        raiz = findViewById(R.id.raiz)
        if (telefono) margenes()
        aj.tema?.let { t -> runCatching { Tema.aplicar(Paleta.desde(JSONObject(t)), raiz) } }
        if (!telefono) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        agente = AgenteCliente(aj, this); tele = TeleCliente(aj, this)
        nas = NasCliente(aj) { hayNas = it != null; inicio.alNas(it); conexion() }
        inicio = Inicio(this, this); controles = Controles(this, this)
        inicio.alEstado(null); controles.alEstado(null); inicio.alNas(null); alEstadoTele(null); alCasa()

        paginas.forEachIndexed { i, p -> placa(p.boton).setOnClickListener { ir(i) } }
        if (!telefono) {
            placa(R.id.lado_izquierda).setOnClickListener { lado(false) }
            placa(R.id.lado_derecha).setOnClickListener { lado(true) }
            lado(aj.teleALaDerecha)
        }
        placa(R.id.ajustes).setOnClickListener { abrirAjustes() }
        ir(estado?.getInt("pagina") ?: intent.getIntExtra("pagina", 0))
        recibirCodigo(intent)
        if (!aj.vinculada) raiz.post { abrirAjustes() }
    }

    override fun onSaveInstanceState(s: Bundle) { super.onSaveInstanceState(s); s.putInt("pagina", pagina) }
    override fun onStart() { super.onStart(); agente.iniciar(); tele.iniciar(); nas.iniciar(); hora.run() }
    override fun onStop() { super.onStop(); agente.detener(); tele.detener(); nas.detener(); ui.removeCallbacks(hora) }
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i); recibirCodigo(i)
        if (i.hasExtra("pagina")) ir(i.getIntExtra("pagina", 0))  // lo usa revisar.sh
    }
    override fun onWindowFocusChanged(si: Boolean) { super.onWindowFocusChanged(si); if (si) pantallaCompleta() }

    private fun placa(id: Int) = findViewById<Placa>(id)

    /** El teléfono conserva la barra de estado: el contenido se aparta de ella, de la cámara y del gesto de inicio. */
    private fun margenes() {
        raiz.regla = 60f
        if (android.os.Build.VERSION.SDK_INT < 30) return
        window.setDecorFitsSystemWindows(false)
        raiz.setOnApplyWindowInsetsListener { v, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); v.setPadding(b.left, b.top, b.right, b.bottom); i
        }
        barras()
    }

    /** Íconos de la barra de estado oscuros sobre papel claro, y al revés. */
    private fun barras() {
        if (!telefono || android.os.Build.VERSION.SDK_INT < 30) return
        val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (Tema.paleta.oscura) 0 else claras, claras)
    }

    private fun pantallaCompleta() {
        if (telefono) return barras()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.apply {
                hide(WindowInsets.Type.systemBars()); systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else @Suppress("DEPRECATION") {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    // ---------------------------------------------------------------- barra superior
    private val hora = object : Runnable {
        override fun run() {
            val n = LocalDateTime.now()
            findViewById<Etiqueta>(R.id.reloj).poner(paginas[pagina].titulo.ifEmpty { n.format(DateTimeFormatter.ofPattern("HH:mm")) })
            findViewById<Etiqueta>(R.id.fecha)?.poner(n.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)).replaceFirstChar { it.uppercase() })
            ui.removeCallbacks(this); ui.postDelayed(this, 1000)
        }
    }

    private fun ir(a: Int) {
        pagina = a.coerceIn(paginas.indices)
        paginas.forEachIndexed { i, p ->
            placa(p.boton).run { isSelected = i == pagina; invalidate() }
            findViewById<View>(p.pantalla).ver(i == pagina)
        }
        findViewById<View>(R.id.lado_tele)?.ver(pagina == 1); findViewById<View>(R.id.fecha)?.ver(pagina == 0)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(raiz.windowToken, 0)
        hora.run(); conexion()
    }

    private fun lado(derecha: Boolean) {
        aj.teleALaDerecha = derecha
        placa(R.id.lado_izquierda).run { isSelected = !derecha; invalidate() }
        placa(R.id.lado_derecha).run { isSelected = derecha; invalidate() }
        val f = findViewById<LinearLayout>(R.id.pantalla_controles); val t = findViewById<View>(R.id.tarjeta_control_tele)
        val primero = f.indexOfChild(t) == 0
        if (primero != derecha) return
        val hijos = List(f.childCount) { f.getChildAt(it) }.reversed()
        f.removeAllViews(); hijos.forEach(f::addView)
    }

    private fun conexion() {
        val l = when { via != null -> "laptop por $via"; aj.vinculada -> "laptop desconectada"; else -> "laptop sin vincular" }
        val t = when (teleLista) { true -> "tele encendida"; false -> "tele apagada"; null -> "tele sin control" }
        val corto = telefono || pagina == 1  // ahí la barra tiene menos espacio
        findViewById<Etiqueta>(R.id.conexion).poner(if (corto) l else "$l · ${if (hayNas) "NAS en línea" else "sin NAS"} · $t")
    }

    // ---------------------------------------------------------------- lo que llega
    override fun alEstado(e: JSONObject) { inicio.alEstado(e); controles.alEstado(e) }
    override fun alAjustes(a: JSONObject) {
        val antes = Triple(aj.nas, aj.tele, aj.casa.puertoGlances to aj.casa.puertoTele)
        if (!aj.recibirCasa(a)) return
        alCasa()
        if (antes != Triple(aj.nas, aj.tele, aj.casa.puertoGlances to aj.casa.puertoTele)) reconectar()
    }

    private fun alCasa() { inicio.alCasa(); controles.alCasa() }
    private fun reconectar() { tele.detener(); nas.detener(); inicio.alNas(null); alEstadoTele(null); tele.iniciar(); nas.iniciar() }

    override fun alConectar(via: String?) { this.via = via; if (via == null) { inicio.alEstado(null); controles.alEstado(null) }; conexion() }
    override fun alFallar(motivo: String) = avisar(motivo)
    override fun alFallarTele(motivo: String) = avisar(motivo)
    override fun alTema(t: JSONObject) { aj.tema = t.toString(); Tema.aplicar(Paleta.desde(t), raiz); barras() }

    override fun alEstadoTele(e: JSONObject?) {
        teleLista = e?.optBoolean("on"); inicio.alTele(e); controles.alTele(e); conexion()
    }

    // ---------------------------------------------------------------- avisos y diálogos
    private val esconder = Runnable { findViewById<View>(R.id.aviso).ver(false) }

    override fun avisar(t: String) {
        findViewById<Etiqueta>(R.id.aviso_texto).poner(t)
        findViewById<View>(R.id.aviso).run {
            if (visibility != View.VISIBLE) { translationY = 8 * dp; alpha = 0f; ver(true); animate().translationY(0f).alpha(1f).setDuration(180).start() }
        }
        ui.removeCallbacks(esconder); ui.postDelayed(esconder, 3500)
    }

    private fun dialogo(plantilla: Int): Dialog = Dialog(this, R.style.Dialogo).apply {
        setContentView(plantilla); if (telefono) findViewById<ViewGroup>(android.R.id.content).getChildAt(0).run { layoutParams.width = (380 * raiz.dp).toInt(); requestLayout() }
        window!!.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnDismissListener { pantallaCompleta() }
    }

    override fun preguntar(titulo: String, texto: String, codigo: String?, si: String, no: String, peligro: Boolean, alElegir: (Boolean) -> Unit) {
        val d = dialogo(R.layout.dialogo_pregunta)
        d.findViewById<Etiqueta>(R.id.pr_titulo).poner(titulo); d.findViewById<Etiqueta>(R.id.pr_texto).poner(texto)
        d.findViewById<View>(R.id.pr_caja).ver(codigo != null)
        d.findViewById<Etiqueta>(R.id.pr_codigo).poner(codigo.orEmpty())
        d.findViewById<ScrollView>(R.id.pr_rollo).run { post { val alto = (380 * dp).toInt(); if (height > alto) { layoutParams.height = alto; requestLayout() } } }
        d.findViewById<Placa>(R.id.pr_si).apply { rotulo = si; nivel = if (peligro) "peligro" else "oro"; setOnClickListener { d.dismiss(); alElegir(true) } }
        d.findViewById<Placa>(R.id.pr_no).apply { rotulo = no; setOnClickListener { d.dismiss(); alElegir(false) } }
        d.show()  // tocar afuera cierra sin decidir nada
    }

    /** instalar.sh abre la app con el código ya escrito; vincular sigue siendo tu toque. */
    private fun recibirCodigo(i: Intent?) {
        codigoRecibido = i?.getStringExtra("codigo")?.takeIf { c -> c.length == 6 && c.all(Char::isDigit) } ?: return
        ajustesAbiertos?.findViewById<Campo>(R.id.aj_codigo)?.setText(codigoRecibido) ?: raiz.post { abrirAjustes() }
    }

    private fun abrirAjustes() {
        if (ajustesAbiertos != null || isFinishing) return
        val d = dialogo(R.layout.dialogo_ajustes); ajustesAbiertos = d
        val estado = d.findViewById<Etiqueta>(R.id.aj_laptop); val codigo = d.findViewById<Campo>(R.id.aj_codigo)
        val vincular = d.findViewById<Placa>(R.id.aj_vincular); val dir = d.findViewById<Campo>(R.id.aj_nas)
        fun pintar() = estado.poner(if (!aj.vinculada) "Sin vincular" else "Vinculada con ${aj.nombreLaptop}" + (via?.let { ", conectada por $it" } ?: ", sin conexión ahora"))
        pintar(); codigo.setText(codigoRecibido); dir.setText(aj.nasManual); dir.hint = aj.casa.nas.ifEmpty { "192.168.1.50" }
        d.findViewById<Etiqueta>(R.id.aj_nas_estado).poner(if (hayNas) "Conectado a ${aj.nas}" else if (aj.nas.isEmpty()) "Se configura en la laptop, o escribe aquí su dirección" else "${aj.nas} no responde")
        vincular.setOnClickListener {
            if (codigo.length() != 6) return@setOnClickListener estado.poner("El código tiene 6 números")
            vincular.isEnabled = false; estado.poner("Vinculando…"); agente.detener()
            agente.vincular(codigo.text.toString()) { error ->
                vincular.isEnabled = true; codigoRecibido = ""
                if (error != null) estado.poner(error) else { pintar(); d.dismiss(); avisar("Vinculada con ${aj.nombreLaptop}") }
                if (!isDestroyed) agente.iniciar()
            }
        }
        codigo.setOnEditorActionListener { _, x, _ -> if (x == EditorInfo.IME_ACTION_DONE) { vincular.performClick(); true } else false }
        d.findViewById<Placa>(R.id.aj_guardar).setOnClickListener {
            val n = dir.text.toString().trim()
            if (n.isNotEmpty() && !n.matches(Regex("[0-9A-Za-z.-]{3,80}"))) return@setOnClickListener avisar("Esa dirección no parece válida")
            aj.nasManual = n; reconectar(); d.dismiss(); avisar(if (aj.nas.isEmpty()) "Sin dirección de NAS" else "Buscando el NAS en ${aj.nas}")
        }
        d.findViewById<Placa>(R.id.aj_cerrar).setOnClickListener { d.dismiss() }
        d.setOnDismissListener { ajustesAbiertos = null; pantallaCompleta() }
        d.show()
    }

    private companion object { const val ANCHO_TELEFONO = 412f; const val ANCHO = 1334f; const val ALTO = 834f }
}
