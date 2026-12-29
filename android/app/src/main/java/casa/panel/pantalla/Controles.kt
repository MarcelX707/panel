package casa.panel.pantalla

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import casa.panel.R
import casa.panel.vista.Campo
import casa.panel.vista.Cruceta
import casa.panel.vista.Etiqueta
import casa.panel.vista.Ficha
import casa.panel.vista.InterruptorPared
import casa.panel.vista.Placa
import casa.panel.vista.Tactil
import casa.panel.vista.dp
import org.json.JSONObject

/** Pantalla Controles: audio de la laptop, luz, teclado y control completo de la tele. */
class Controles(private val a: Activity, private val panel: Panel) {
    private fun <T : View> v(id: Int): T = a.findViewById(id)
    private val tele = EncabezadoTele(panel, v(R.id.tele_titulo), v(R.id.tele_energia), v(R.id.tele_cuerpo))
    // El teléfono no tiene estas dos: usa las fichas de Inicio.
    private val pared = a.findViewById<InterruptorPared>(R.id.luz_pared)
    private val mic = a.findViewById<Ficha>(R.id.mic_grande)
    private val escribir = v<Campo>(R.id.escribir)

    fun alEstado(e: JSONObject?) {
        mic?.let { Micro.poner(it, e) }
        val au = e?.optJSONObject("audio")
        opciones(v(R.id.entradas), "entrada", au); opciones(v(R.id.salidas), "salida", au)
        if (pared != null) luz(pared, e)
    }

    private fun luz(pared: InterruptorPared, e: JSONObject?) {
        Luz.leer(e)
        pared.isEnabled = Luz.lista
        if (pared.encendido != Luz.on) pared.encendido = Luz.on
        v<Etiqueta>(R.id.luz_estado).poner(if (!Luz.lista) (if (e != null && !Luz.vinculada) "Sin vincular" else "Sin conexión") else if (Luz.on) "Encendida" else "Apagada")
        v<Etiqueta>(R.id.luz_estado).run { post { ajustarLinea(20 * dp, 34 * dp) } }
        v<Etiqueta>(R.id.luz_detalle).poner(Luz.texto)
    }

    private fun opciones(caja: LinearLayout, tipo: String, au: JSONObject?) {
        val l = au?.optJSONArray(if (tipo == "entrada") "entradas" else "salidas")?.objetos().orEmpty()
        while (caja.childCount > l.size) caja.removeViewAt(caja.childCount - 1)
        while (caja.childCount < l.size) caja.addView(Placa(a).apply { nivel = "fila" },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (72 * caja.dp).toInt()).apply { if (caja.childCount > 0) topMargin = (8 * caja.dp).toInt() })
        l.forEachIndexed { i, x ->
            (caja.getChildAt(i) as Placa).apply {
                rotulo = x.getString("nombre")
                if (isSelected != x.getBoolean("actual")) { isSelected = !isSelected; invalidate() }
                setOnClickListener { panel.agente.accion(tipo, "id" to x.getString("id")) }
            }
        }
    }

    fun alTele(t: JSONObject?) {
        tele.poner(t)
        val salida = t?.optString("output").orEmpty(); val on = t?.optBoolean("on") == true; val app = t?.optString("app").orEmpty()
        fun marcar(p: Placa, si: Boolean) { if (p.isSelected != si) { p.isSelected = si; p.invalidate() } }
        placasSonido.zip(panel.ajustes.casa.sonido).forEach { (p, b) -> marcar(p, salida == b.id) }
        placasApps.zip(panel.ajustes.casa.apps).forEach { (p, b) -> marcar(p, on && app == b.id) }
        placasHdmi.forEachIndexed { i, p -> marcar(p, on && app == hdmi(i)) }
        marcar(v(R.id.t_silenciar), t?.optBoolean("muted") == true)
        v<Etiqueta>(R.id.vol_mas_n).poner(if (on && t?.isNull("volume") == false) "Vol. ${t.getInt("volume")}" else "Vol.")
        for (id in listOf(R.id.escribir, R.id.borrar, R.id.intro, R.id.sonido_1, R.id.sonido_2)) v<View>(id).run { if (isEnabled != on) isEnabled = on }
        escribir.alpha = if (on) 1f else .45f
    }

    private val placasApps = listOf(R.id.app_1, R.id.app_2, R.id.app_3, R.id.app_4, R.id.app_5, R.id.app_6, R.id.app_7, R.id.app_8).map { v<Placa>(it) }
    private val placasSonido = listOf(R.id.sonido_1, R.id.sonido_2).map { v<Placa>(it) }
    private val placasHdmi = listOf(R.id.app_hdmi1, R.id.app_hdmi2, R.id.app_hdmi3).map { v<Placa>(it) }
    private fun hdmi(i: Int) = "com.webos.app.hdmi${i + 1}"

    /** Pinta lo que depende de los ajustes de la casa. */
    fun alCasa() {
        repartirBotones(placasApps, panel.ajustes.casa.apps) { panel.tele.app(it.id) }
        repartirBotones(placasSonido, panel.ajustes.casa.sonido) { panel.tele.enviar("output", "v" to it.id) }
    }

    init {
        val t = panel.tele
        mic?.let { Micro.preparar(it, panel) }; pared?.let { Luz.preparar(it, panel) }
        placasHdmi.forEachIndexed { i, p -> p.setOnClickListener { t.app(hdmi(i)) } }
        for ((id, k) in listOf(
            R.id.t_atras_rapido to "REWIND", R.id.t_seguir to "PLAY", R.id.t_pausa to "PAUSE", R.id.t_adelante to "FASTFORWARD",
            R.id.t_atras to "BACK", R.id.t_inicio to "HOME", R.id.t_salir to "EXIT", R.id.t_guia to "GUIDE",
            R.id.vol_mas to "VOLUMEUP", R.id.vol_menos to "VOLUMEDOWN", R.id.canal_mas to "CHANNELUP", R.id.canal_menos to "CHANNELDOWN",
        )) v<Placa>(id).setOnClickListener { t.tecla(k) }
        v<Placa>(R.id.t_ajustes).setOnClickListener { t.app(AJUSTES_TELE) }
        v<Placa>(R.id.t_silenciar).setOnClickListener { t.enviar("mute") }

        v<Cruceta>(R.id.flechas).alTocar = t::tecla
        v<Tactil>(R.id.puntero).apply {
            alMover = { x, y -> t.enviar("move", "x" to x, "y" to y) }
            alDesplazar = { t.enviar("scroll", "y" to it) }
            alTocar = { t.enviar("click") }
        }
        val numeros = v<ViewGroup>(R.id.numeros)
        for (i in 0 until numeros.childCount) (numeros.getChildAt(i) as ViewGroup).let { f ->
            for (j in 0 until f.childCount) f.getChildAt(j).apply { val k = when (tag) { "-" -> "DASH"; "OK" -> "ENTER"; else -> tag as String }; setOnClickListener { t.tecla(k) } }
        }
        val modos = listOf(R.id.modo_flechas to R.id.flechas, R.id.modo_puntero to R.id.puntero, R.id.modo_numeros to R.id.numeros, R.id.modo_teclado to R.id.teclado)
            .filter { (b, _) -> a.findViewById<View>(b) != null }
        fun modo(m: Int) = modos.forEach { (b, z) -> v<Placa>(b).isSelected = b == m; v<View>(b).invalidate(); v<View>(z).ver(b == m) }
        for ((b, _) in modos) v<Placa>(b).setOnClickListener { modo(b) }
        modo(R.id.modo_flechas)

        teclado()
    }

    /** Lo que se escribe aquí aparece al mismo tiempo en la tele. */
    private fun teclado() {
        val t = panel.tele; var antes = ""; var callado = false
        fun vaciar() { callado = true; escribir.setText(""); antes = ""; callado = false }
        escribir.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable) {
                if (callado) return
                val ahora = s.toString(); val igual = antes.commonPrefixWith(ahora)
                repeat(antes.length - igual.length) { t.enviar("del") }
                if (ahora.length > igual.length) t.enviar("text", "s" to ahora.substring(igual.length))
                antes = ahora
            }
        })
        fun intro() { t.enviar("enter"); vaciar() }
        escribir.setOnEditorActionListener { _, accion, _ -> if (accion == EditorInfo.IME_ACTION_GO) { intro(); true } else false }
        v<Placa>(R.id.intro).setOnClickListener { intro() }
        v<Placa>(R.id.borrar).setOnClickListener {
            val n = escribir.length()
            if (n > 0) { escribir.text.delete(n - 1, n) } else t.enviar("del")
        }
    }
}
