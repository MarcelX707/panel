package casa.panel.pantalla

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import casa.panel.R
import casa.panel.red.Disco
import casa.panel.red.EstadoNas
import casa.panel.vista.Cabecera
import casa.panel.vista.Caratula
import casa.panel.vista.Cruceta
import casa.panel.vista.Deslizador
import casa.panel.vista.Etiqueta
import casa.panel.vista.Ficha
import casa.panel.vista.Hoja
import casa.panel.vista.Placa
import casa.panel.vista.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Pantalla Inicio: laptop, NAS, Claude, fichas y control corto de la tele. */
class Inicio(private val a: Activity, private val panel: Panel) {
    private fun <T : View> v(id: Int): T = a.findViewById(id)
    private val inflar = LayoutInflater.from(a)

    fun alEstado(e: JSONObject?) {
        musica.poner(e); apps.poner(e); claude.poner(e?.optJSONObject("claude")); nas.deLaptop(e?.optJSONObject("nas"))
        Micro.poner(v(R.id.mic_ficha), e); Luz.poner(v(R.id.luz_ficha), e)
    }

    fun alNas(n: EstadoNas?) = nas.poner(n)
    fun alTele(t: JSONObject?) { tele?.poner(t) }

    /** Pinta lo que depende de los ajustes de la casa. */
    fun alCasa() {
        if (tele != null) repartirBotones(listOf(R.id.corta_1, R.id.corta_2, R.id.corta_3, R.id.corta_4).map { v<Placa>(it) }, panel.ajustes.casa.cortas) { panel.tele.app(it.id) }
        nas.pintarDiscos()
    }

    // ---------------------------------------------------------------- música
    private val musica = object {
        val fila = v<LinearLayout>(R.id.reproductores)
        val caratula = v<Caratula>(R.id.caratula); val cancion = v<Etiqueta>(R.id.cancion); val artista = v<Etiqueta>(R.id.artista)
        val avance = v<Deslizador>(R.id.avance); val pasado = v<Etiqueta>(R.id.pasado); val duracion = v<Etiqueta>(R.id.duracion)
        val volumen = v<Deslizador>(R.id.volumen); val volumenN = v<Etiqueta>(R.id.volumen_n)
        val anterior = v<Placa>(R.id.anterior); val pausar = v<Placa>(R.id.pausar); val siguiente = v<Placa>(R.id.siguiente)
        var elegido: String? = null; var arte = ""; var largo = 0L; var ultimoVolumen = 0L

        init {
            fun orden(op: String) = elegido?.let { panel.agente.accion("media", "id" to it, "op" to op) }
            anterior.setOnClickListener { orden("prev") }
            pausar.setOnClickListener { orden("play_pause") }
            siguiente.setOnClickListener { orden("next") }
            avance.alMover = { f, solto ->
                pasado.poner(reloj((f * largo).toLong()))
                if (solto) elegido?.let { panel.agente.accion("media", "id" to it, "op" to "seek", "v" to (f * largo).toLong()) }
            }
            volumen.alMover = { f, solto ->
                volumenN.poner("${(f * 100).roundToInt()}")
                val t = System.currentTimeMillis()
                if (solto || t - ultimoVolumen > 90) { ultimoVolumen = t; panel.agente.accion("volumen", "v" to (f * 100).roundToInt()) }
            }
        }

        fun poner(e: JSONObject?) {
            val lista = e?.optJSONArray("medios")?.objetos().orEmpty()
            val vivos = lista.filter { it.getString("estado") != "cerrado" }
            if (vivos.none { it.getString("id") == elegido })
                elegido = (vivos.firstOrNull { it.getString("estado") == "suena" } ?: vivos.firstOrNull())?.getString("id")
            // Primero lo abierto, después lo que se puede abrir: caben tres.
            pestanas((vivos + lista.filter { it.getString("estado") == "cerrado" }).let { l ->
                val tres = l.take(3).toMutableList()
                l.firstOrNull { it.getString("id") == elegido }?.let { if (it !in tres) tres[2] = it }
                tres
            })

            val m = vivos.firstOrNull { it.getString("id") == elegido }
            cancion.poner(when { m != null -> m.optString("titulo").ifEmpty { m.getString("nombre") }; e == null -> "Laptop desconectada"; else -> "Nada sonando" })
            cancion.post { cancion.ajustarPalabras(14 * cancion.dp, 24 * cancion.dp) }
            artista.poner(when { m != null -> m.optString("artista"); e == null -> "Enciéndela o conecta el cable."; else -> "Toca un reproductor para abrirlo." })
            largo = m?.optLong("dur") ?: 0
            val pos = m?.optLong("pos") ?: 0
            avance.isEnabled = m?.optBoolean("salta") == true && largo > 0
            avance.recibir(if (largo > 0) pos.toFloat() / largo else 0f)
            pasado.poner(if (largo > 0) reloj(pos) else "–"); duracion.poner(if (largo > 0) reloj(largo) else "–")
            for (p in listOf(anterior, pausar, siguiente)) p.isEnabled = m != null
            val suena = m?.getString("estado") == "suena"
            if (pausar.tag != suena) { pausar.tag = suena; pausar.ponerIcono(if (suena) R.drawable.ic_pausa else R.drawable.ic_seguir); pausar.contentDescription = if (suena) "Pausa" else "Reproducir" }

            val clave = m?.optString("arte").orEmpty()
            if (clave != arte) {
                arte = clave; caratula.imagen = null
                if (clave.isNotEmpty()) panel.agente.caratula(clave) { if (arte == clave) caratula.imagen = it }
            }
            val au = e?.optJSONObject("audio")
            val hayVolumen = au != null && !au.isNull("vol")
            volumen.isEnabled = hayVolumen; volumen.alpha = if (hayVolumen) 1f else .45f
            if (hayVolumen) { volumen.recibir(au!!.getInt("vol") / 100f); volumenN.poner("${(volumen.valor * 100).roundToInt()}") } else volumenN.poner("–")
        }

        fun pestanas(l: List<JSONObject>) {
            while (fila.childCount > l.size) fila.removeViewAt(fila.childCount - 1)
            while (fila.childCount < l.size) fila.addView(Placa(a), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (fila.childCount > 0) marginStart = (8 * fila.dp).toInt()
            })
            l.forEachIndexed { i, m ->
                val id = m.getString("id"); val cerrado = m.getString("estado") == "cerrado"
                (fila.getChildAt(i) as Placa).apply {
                    rotulo = m.getString("nombre")
                    if (isSelected != (id == elegido)) { isSelected = id == elegido; invalidate() }
                    alpha = if (cerrado) .6f else 1f
                    setOnClickListener {
                        if (cerrado) { panel.agente.accion("abrir", "id" to id); panel.avisar("Abriendo ${m.getString("nombre")} en la laptop") }
                        else elegido = id
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- apps
    private val apps = object {
        val caja = v<LinearLayout>(R.id.apps); val vacio = v<Etiqueta>(R.id.apps_vacio); val titulo = v<Cabecera>(R.id.apps_titulo)

        fun poner(e: JSONObject?) {
            val l = e?.optJSONArray("apps")?.objetos().orEmpty()
            vacio.ver(l.isEmpty()); vacio.poner(if (e == null) "Aquí verás las apps de la laptop." else "No hay ventanas abiertas.")
            while (caja.childCount > l.size) caja.removeViewAt(caja.childCount - 1)
            while (caja.childCount < l.size) inflar.inflate(R.layout.fila_app, caja)
            l.forEachIndexed { i, x ->
                val f = caja.getChildAt(i); val estado = x.getString("estado"); val nombre = x.getString("nombre")
                val mala = estado == "congelada" || estado == "resiste"
                val cpu = x.getDouble("cpu").let { if (it in .05..9.95) String.format(ES, "%.1f%%", it) else "${it.roundToInt()}%" }
                val gasto = "$cpu y ${tamano(x.getLong("mem"))}"
                f.findViewById<Etiqueta>(R.id.app_nombre).poner(nombre + if (x.getInt("ventanas") > 1) " · ${x.getInt("ventanas")}" else "")
                f.findViewById<Etiqueta>(R.id.app_uso).apply {
                    tinta = if (mala) "jasper" else "fg2"
                    poner(when (estado) { "congelada" -> "No responde, $gasto"; "resiste" -> "No se cerró, $gasto"; "cerrando" -> "Cerrando…"; else -> gasto })
                }
                f.findViewById<Placa>(R.id.app_cerrar).apply {
                    rotulo = if (mala) "Forzar cierre" else "Cerrar"; nivel = if (mala) "peligro" else "quieta"
                    isEnabled = estado != "cerrando"
                    val ancho = ((if (mala) 128 else 90) * dp).toInt()
                    if (layoutParams.width != ancho) { layoutParams.width = ancho; requestLayout() }
                    contentDescription = "$rotulo $nombre"
                    val id = x.getString("id")
                    setOnClickListener {
                        if (!mala) panel.agente.accion("cerrar", "id" to id, siFalla = "No se pudo cerrar $nombre")
                        else panel.preguntar("¿Forzar el cierre de $nombre?", "Se pierde lo que no hayas guardado.", null, "Forzar cierre", "Cancelar", true) {
                            if (it) panel.agente.accion("forzar", "id" to id, siFalla = "No se pudo cerrar $nombre")
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- NAS
    private val nas = object {
        val titulo = v<Cabecera>(R.id.nas_titulo)
        var glances: EstadoNas? = null; var aviso = ""; var alDia = false
        var guardados = panel.ajustes.discos; var discos = leer(guardados)
        // Las filas que haya: en la tablet son una de números y dos de discos; en el teléfono, dos y cuatro.
        val metricas = listOf("CPU", "RAM", "Temp.", "Consumo").mapIndexed { i, n ->
            repartir(R.layout.metrica, i, 4, R.id.metricas, R.id.metricas_2).also { it.findViewById<Etiqueta>(R.id.m_nombre).poner(n) }
        }
        val celdas = List(4) { i -> repartir(R.layout.disco, i, 4, R.id.discos_1, R.id.discos_2, R.id.discos_3, R.id.discos_4) }

        fun repartir(plantilla: Int, i: Int, total: Int, vararg ids: Int): View {
            val filas = ids.toList().mapNotNull { a.findViewById<LinearLayout?>(it) }; val porFila = total / filas.size
            return celda(plantilla, filas[i / porFila], i % porFila)
        }

        fun leer(t: String?): List<Disco> = runCatching {
            JSONArray(t ?: "[]").objetos().map { Disco(it.getString("nombre"), it.getLong("total"), it.getLong("libre"), if (it.isNull("temp")) null else it.getInt("temp")) }
        }.getOrDefault(emptyList())

        /** Lo que la laptop leyó del panel de ZimaOS. */
        fun deLaptop(z: JSONObject?) {
            panel.nas.cpuMedida = z?.optDouble("cpu_w")?.takeIf { !it.isNaN() }
            aviso = if (z == null) "laptop" else z.optString("aviso")
            val l = z?.optJSONArray("discos"); alDia = l != null && l.length() > 0
            if (alDia && l.toString() != guardados) { guardados = l.toString(); panel.ajustes.discos = guardados; discos = leer(guardados) }
            pintarDiscos()
        }

        fun pintarDiscos() {
            val vistos = discos.ifEmpty { glances?.discos.orEmpty() }
            val nombres = panel.ajustes.casa.discos.ifEmpty { vistos.map { it.nombre } }.ifEmpty { listOf("Discos") }
            celdas.forEachIndexed { i, c ->
                val n = nombres.getOrNull(i)
                c.visibility = if (n == null) View.INVISIBLE else View.VISIBLE
                if (n != null) disco(c, n, vistos.firstOrNull { it.nombre == n })
            }
        }

        fun celda(plantilla: Int, padre: LinearLayout, i: Int): View {
            val c = inflar.inflate(plantilla, padre, false)
            if (i > 0) (c.layoutParams as LinearLayout.LayoutParams).marginStart = (25 * padre.dp).toInt()
            padre.addView(c); return c
        }

        fun metrica(i: Int, texto: String, valor: Double, alerta: Boolean = false) = metricas[i].run {
            findViewById<Etiqueta>(R.id.m_valor).apply { poner(texto); tinta = if (alerta) "jasper" else "fg" }
            findViewById<Hoja>(R.id.m_barra).apply { this.valor = valor.toFloat(); tinta = if (alerta) "jasper" else "fg" }
        }

        fun poner(n: EstadoNas?) {
            titulo.nota = n?.let { String.format(ES, "Hoy: ≈%.2f kWh", it.kwhHoy) } ?: if (panel.ajustes.nas.isEmpty()) "Sin configurar" else "Sin conexión"
            metrica(0, n?.let { "${it.cpu.roundToInt()}%" } ?: "–", (n?.cpu ?: .0) / 100, (n?.cpu ?: .0) > 92)
            metrica(1, n?.let { "${it.ram.roundToInt()}%" } ?: "–", (n?.ram ?: .0) / 100, (n?.ram ?: .0) > 92)
            metrica(2, n?.temp?.let { "$it°" } ?: "–", (n?.temp ?: 0) / 100.0, (n?.temp ?: 0) >= 85)
            metrica(3, n?.let { "≈${it.vatios.roundToInt()} W" } ?: "–", (n?.vatios ?: .0) / 100)
            glances = n
            pintarDiscos()
        }

        fun disco(c: View, nombre: String, d: Disco?) {
            val tono = when { d == null -> "fg3"; d.uso >= .95f -> "jasper"; d.uso >= .85f -> "amber"; else -> "sel" }
            c.findViewById<Etiqueta>(R.id.d_nombre).poner(nombre)
            c.findViewById<Etiqueta>(R.id.d_temp).poner(d?.temp?.let { "$it°" }.orEmpty())
            c.findViewById<Etiqueta>(R.id.d_libre).apply {
                poner(when { d != null -> "${tamano(d.libre)} libres de ${tamano(d.total)}"; panel.ajustes.nas.isEmpty() -> "Sin configurar"; alDia -> "No está montado"; aviso == "entrar" -> "Falta entrar a ZimaOS"; aviso == "laptop" -> "Sin laptop"; aviso.isNotEmpty() -> "ZimaOS no responde"; else -> "Leyendo…" })
                tinta = if (tono == "sel") "fg2" else tono
            }
            c.findViewById<Hoja>(R.id.d_barra).apply { valor = d?.uso ?: 0f; tinta = tono }
        }
    }

    // ---------------------------------------------------------------- Claude
    private val claude = object {
        val titulo = v<Cabecera>(R.id.claude_titulo); val caja = v<View>(R.id.permiso); val nada = v<View>(R.id.permiso_nada)
        val si = v<Placa>(R.id.permiso_si); val no = v<Placa>(R.id.permiso_no)
        var actual: JSONObject? = null; var visto = ""; var desde = 0L

        init {
            no.setOnClickListener { responder(false) }
            si.setOnClickListener { if (cabeEntero()) responder(true) else mostrar() }
            caja.setOnClickListener { mostrar() }
            for (id in listOf(R.id.cinco, R.id.semana)) v<View>(id).setOnClickListener { panel.agente.accion("uso"); panel.avisar("Consultando tu uso de Claude…") }
        }

        /** Solo se permite de un toque lo que se alcanza a leer completo en la tarjeta. */
        fun cabeEntero(): Boolean {
            val p = actual ?: return false
            val t = v<Etiqueta>(R.id.permiso_detalle); val l = t.layout ?: return false
            return p.getString("completo") == p.getString("detalle") && '\n' !in p.getString("detalle") && l.lineCount == 1 && l.getEllipsisCount(0) == 0
        }

        fun responder(ok: Boolean, p: JSONObject? = actual) {
            p ?: return
            if (System.currentTimeMillis() - desde < 500) return  // evita aprobar otro que apareció bajo el dedo
            panel.agente.accion("permiso", "id" to p.getString("id"), "v" to ok, siFalla = "Ese permiso ya no esperaba respuesta")
        }

        fun mostrar() {
            val p = actual ?: return
            val aviso = if (p.optBoolean("recortado")) " Es muy largo y no se muestra completo: revísalo en la laptop." else ""
            panel.preguntar(p.getString("titulo"), "En la laptop, proyecto ${p.getString("proyecto")}.$aviso", p.getString("completo"), "Permitir", "Rechazar", false) { responder(it, p) }
        }

        fun ventana(c: JSONObject?, clave: String, n: Int, barra: Int, cuando: Int) {
            val x = c?.optJSONObject(clave); val q = x?.getInt("queda")
            v<Etiqueta>(n).poner(q?.let { "$it%" } ?: "–")
            v<Hoja>(barra).apply { valor = (q ?: 0) / 100f; tinta = if (q != null && q <= 10) "jasper" else "sel" }
            v<Etiqueta>(cuando).poner(x?.let { usado(it.getInt("usado"), it.getLong("renueva")) } ?: when {
                c == null -> "Sin laptop"
                c.optBoolean("buscando") -> "Consultando…"
                c.optString("aviso").isNotEmpty() -> c.getString("aviso")
                c.optLong("leido") > 0 -> "Tu plan no informa este límite"
                else -> "Toca para consultar"
            })
        }

        fun poner(c: JSONObject?) {
            ventana(c, "cinco", R.id.cinco_queda, R.id.cinco_barra, R.id.cinco_renueva)
            ventana(c, "semana", R.id.semana_queda, R.id.semana_barra, R.id.semana_renueva)
            val l = c?.optJSONArray("permisos")?.objetos().orEmpty()
            val p = l.firstOrNull(); actual = p
            titulo.nota = if (l.isEmpty()) "" else "Permiso 1 de ${l.size}"
            caja.ver(p != null); nada.ver(p == null)
            v<Etiqueta>(R.id.permiso_nada_texto).poner(if (c == null) "Los permisos de Claude Code llegarán aquí." else "Nada por aprobar.")
            if (p != null && p.getString("id") != visto) { visto = p.getString("id"); desde = System.currentTimeMillis() }
            p ?: return
            v<Etiqueta>(R.id.permiso_titulo).poner(p.getString("titulo"))
            v<Etiqueta>(R.id.permiso_detalle).poner(p.getString("detalle"))
            v<Etiqueta>(R.id.permiso_lugar).poner("En la laptop, proyecto ${p.getString("proyecto")}")
            caja.post { si.rotulo = if (cabeEntero()) "Permitir" else "Ver todo" }
        }
    }

    // ---------------------------------------------------------------- tele
    /** Solo en la tablet: en el teléfono la tele tiene su propia página. */
    private val tele = a.findViewById<Cabecera>(R.id.corta_titulo)?.let { EncabezadoTele(panel, it, v(R.id.corta_energia), v(R.id.corta_cuerpo)) }

    init {
        Micro.preparar(v(R.id.mic_ficha), panel); Luz.preparar(v(R.id.luz_ficha), panel)
        if (tele != null) controlCorto()
    }

    private fun controlCorto() {
        fun tecla(id: Int, k: String) = v<Placa>(id).setOnClickListener { panel.tele.tecla(k) }
        tecla(R.id.corta_atras, "BACK"); tecla(R.id.corta_inicio, "HOME")
        v<Placa>(R.id.corta_pausa).apply {
            setOnClickListener { val pausa = rotulo == "Pausa"; panel.tele.tecla(if (pausa) "PAUSE" else "PLAY"); rotulo = if (pausa) "Seguir" else "Pausa" }
        }
        v<Cruceta>(R.id.corta_flechas).alTocar = panel.tele::tecla
    }
}

/** El micrófono, compartido por la ficha de Inicio y la grande de Controles. */
object Micro {
    private var activo: Boolean? = null

    fun preparar(f: Ficha, p: Panel) = f.setOnClickListener { activo?.let { p.agente.accion("mic", "v" to !it) } }

    fun poner(f: Ficha, e: JSONObject?) {
        val au = e?.optJSONObject("audio")
        activo = if (au == null || au.isNull("mic")) null else au.getBoolean("mic")
        f.isEnabled = activo != null
        when (activo) {
            true -> f.poner("Activo", R.drawable.ic_mic, "field", "fg", "jade", "Toca para silenciar")
            false -> f.poner("Silenciado", R.drawable.ic_mic_no, "stone1", "jasper", "jasper", "Toca para activar")
            null -> f.poner(if (e == null) "Sin laptop" else "No hay", R.drawable.ic_mic_no, "field", "fg3", "fg3")
        }
    }
}

/** La luz de la habitación, compartida por la ficha y el interruptor de pared. */
object Luz {
    var on = false; private set
    var lista = false; private set
    var vinculada = false; private set
    var texto = ""; private set

    fun preparar(f: View, p: Panel) = f.setOnClickListener {
        if (lista) p.agente.accion("habitacion", "v" to !on, siFalla = "El interruptor no respondió") else p.avisar(texto)
    }

    fun leer(e: JSONObject?) {
        val h = e?.optJSONObject("habitacion")
        on = h?.optBoolean("on") == true; lista = h?.optBoolean("ok") == true; vinculada = h?.optBoolean("lista") == true
        texto = when {
            e == null -> "La luz se maneja a través de la laptop."
            !vinculada -> "Falta vincularla: en la laptop corre panel-agente entrar smartlife"
            !lista -> "El interruptor no responde en la red."
            else -> "Interruptor por wifi"
        }
    }

    fun poner(f: Ficha, e: JSONObject?) {
        leer(e)
        if (!lista) f.poner(if (e == null) "Sin laptop" else if (!vinculada) "Sin vincular" else "Sin conexión", R.drawable.ic_encender, "field", "fg3", "fg3")
        else if (on) f.poner("Encendida", R.drawable.ic_encender, "sel", "onSel", "onSel")
        else f.poner("Apagada", R.drawable.ic_encender, "field", "fg", "fg2")
    }
}
