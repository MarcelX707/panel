package casa.panel.vista

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import casa.panel.R
import casa.panel.tema.Paleta
import casa.panel.tema.Tema
import casa.panel.tema.Tematizable
import kotlin.math.max

val View.dp: Float get() = resources.displayMetrics.density

/** Lee un atributo de texto de [R.styleable.Panel], el único juego de atributos de la app. */
internal fun View.atributo(a: AttributeSet?, cual: Int, porDefecto: String): String {
    val t = context.obtainStyledAttributes(a, R.styleable.Panel)
    return try { t.getString(cual) ?: porDefecto } finally { t.recycle() }
}

/** Un plano de Lithic: tarjeta, pozo o aviso. Atributos: app:fondo y app:borde (roles). */
class Plano @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : LinearLayout(c, a), Tematizable {
    private val papel = CorteDrawable(dp)
    var fondo = atributo(a, R.styleable.Panel_fondo, "slab"); set(v) { field = v; pintar(Tema.paleta) }
    var borde = atributo(a, R.styleable.Panel_borde, "linea"); set(v) { field = v; pintar(Tema.paleta) }

    init { background = papel; pintar(Tema.paleta) }

    override fun pintar(p: Paleta) { papel.fondo = p.de(fondo); papel.borde = p.de(borde) }
}

/** Texto con rol de tinta y letra de Lithic. Atributos: app:tinta y app:letra. */
class Etiqueta @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : TextView(c, a), Tematizable {
    var tinta = atributo(a, R.styleable.Panel_tinta, "fg"); set(v) { if (field != v) { field = v; pintar(Tema.paleta) } }

    init {
        typeface = Tema.letra(c, atributo(a, R.styleable.Panel_letra, "sans"))
        fontFeatureSettings = "tnum"
        includeFontPadding = false
        pintar(Tema.paleta)
    }

    override fun pintar(p: Paleta) = setTextColor(p.de(tinta))

    /** Cambia el texto solo si es otro: evita rehacer el diseño cada segundo. */
    fun poner(t: String) { if (text.toString() != t) text = t }

    /** Achica la letra hasta que todo el texto quepa en una línea. */
    fun ajustarLinea(min: Float, max: Float) {
        val hueco = width - paddingLeft - paddingRight
        if (hueco <= 0) return
        val largo = android.text.TextPaint(paint).apply { textSize = max }.measureText(text.toString())
        val t = if (largo > hueco) (max * hueco / largo * .98f).coerceAtLeast(min) else max
        if (kotlin.math.abs(textSize - t) > .5f) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t)
    }

    /** Achica la letra, entre [min] y [max], hasta que la palabra más larga entre sin partirse. */
    fun ajustarPalabras(min: Float, max: Float) {
        val hueco = width - paddingLeft - paddingRight
        if (hueco <= 0) return
        val p = android.text.TextPaint(paint).apply { textSize = max }
        val larga = text.split(' ').maxOf { p.measureText(it) }
        val t = if (larga > hueco) (max * hueco / larga * .98f).coerceAtLeast(min) else max
        if (kotlin.math.abs(textSize - t) > .5f) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t)
    }
}

/** Línea fina entre filas. */
class Linea @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    init { pintar(Tema.paleta) }
    override fun pintar(p: Paleta) = setBackgroundColor(p.de("guia"))
}

/** Campo de texto sobre una tarjeta. */
class Campo @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : EditText(c, a), Tematizable {
    private val papel = CorteDrawable(dp)

    init {
        background = papel
        typeface = Tema.letra(c, "sans")
        val h = (20 * dp).toInt(); setPadding(h, 0, h, 0)
        pintar(Tema.paleta)
    }

    override fun pintar(p: Paleta) {
        papel.fondo = p.de("field"); papel.borde = p.de("edge")
        setTextColor(p.de("fg")); setHintTextColor(p.de("fg3"))
        highlightColor = p.de("container")
    }
}

/** El título de una tarjeta: nombre, glosa japonesa, línea grabada y dato al final. */
class Cabecera @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    private val titulo = atributo(a, R.styleable.Panel_titulo, "")
    private val glosa = atributo(a, R.styleable.Panel_glosa, "")
    var nota = atributo(a, R.styleable.Panel_nota, ""); set(v) { if (field != v) { field = v; invalidate() } }
    private val grande = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 21 * dp; typeface = Tema.letra(c, "negrita") }
    private val chica = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * dp; letterSpacing = .08f }
    private val dato = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12 * dp; typeface = Tema.letra(c, "mono") }
    private val linea = Paint()

    init { contentDescription = titulo; pintar(Tema.paleta) }

    override fun pintar(p: Paleta) {
        grande.color = p.de("fg"); chica.color = p.de("sel"); dato.color = p.de("fg3"); linea.color = p.de("guia")
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val base = height / 2f + 7.5f * dp
        c.drawText(titulo, 0f, base, grande)
        var x = grande.measureText(titulo) + 12 * dp
        if (Tema.paleta.glosa && glosa.isNotEmpty()) {
            c.drawText(glosa, x, base - dp, chica); x += chica.measureText(glosa) + 12 * dp
        }
        val ancho = dato.measureText(nota)
        c.drawText(nota, width - ancho, base - 2 * dp, dato)
        val fin = width - if (ancho > 0) ancho + 12 * dp else 0f
        if (fin > x) c.drawRect(x, height / 2f, fin, height / 2f + max(1f, dp), linea)
    }
}

/** La hoja de registro que va bajo todo: puntos cada 24, cruces cada 96 y la regla de la cabecera. */
class HojaRegistro @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : FrameLayout(c, a), Tematizable {
    private val punto = Paint(); private val cruz = Paint(); private val marca = Paint(); private val acento = Paint()

    /** Altura de la regla, en dp desde el borde útil: el pie de la barra superior. */
    var regla = 74f; set(v) { field = v; invalidate() }

    init { setWillNotDraw(false); pintar(Tema.paleta) }

    override fun pintar(p: Paleta) {
        setBackgroundColor(p.de("stone2"))
        punto.color = Paleta.conAlfa(p.de("fg"), .05f); cruz.color = Paleta.conAlfa(p.de("fg"), .13f)
        marca.color = p.de("guia"); acento.color = p.de("sel")
        invalidate()
    }

    private fun mas(c: Canvas, x: Float, y: Float, r: Float, p: Paint) {
        c.drawRect(x - r, y - dp / 2, x + r, y + dp / 2, p); c.drawRect(x - dp / 2, y - r, x + dp / 2, y + r, p)
    }

    override fun onDraw(c: Canvas) {
        val paso = 24 * dp
        var j = 1
        while (j * paso < height) {
            var i = 1
            while (i * paso < width) {
                if (i % 4 == 0 && j % 4 == 0) mas(c, i * paso, j * paso, 3.5f * dp, cruz)
                else c.drawRect(i * paso - dp / 2, j * paso - dp / 2, i * paso + dp / 2, j * paso + dp / 2, punto)
                i++
            }
            j++
        }
        // Regla: una marca cada 8, la quinta más alta.
        val y = paddingTop + regla * dp; val x0 = (if (regla < 70) 14 else 21) * dp
        c.drawRect(x0, y, width - x0, y + max(1f, dp), marca)
        var n = 0
        while (x0 + n * 8 * dp <= width - x0) {
            val x = x0 + n * 8 * dp
            c.drawRect(x, y - (if (n % 5 == 0) 7 else 4) * dp, x + max(1f, dp), y, marca)
            n++
        }
        c.drawRect(x0, y - dp, x0 + 40 * dp, y + 2 * dp, acento)
    }
}
