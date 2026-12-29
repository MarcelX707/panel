package casa.panel.vista

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import casa.panel.R
import casa.panel.tema.Paleta
import casa.panel.tema.Tema
import casa.panel.tema.Tematizable
import kotlin.math.abs

/** Barra con filo cortado («blade»). app:tinta es el rol de lo lleno. */
class Hoja @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG); private val camino = Path()
    var tinta = atributo(a, R.styleable.Panel_tinta, "sel"); set(v) { if (field != v) { field = v; invalidate() } }
    var valor = if (isInEditMode) .6f else 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (abs(field - n) > .0005f) { field = n; invalidate() } }

    override fun pintar(p: Paleta) = invalidate()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val p = Tema.paleta
        pincel.color = p.de("field"); c.drawRect(0f, 0f, w, h, pincel)
        val x = w * valor
        if (x < 1) return
        pincel.color = p.de(tinta)
        camino.rewind(); camino.moveTo(0f, 0f); camino.lineTo(x, 0f)
        camino.lineTo((x - h * .8f).coerceAtLeast(0f), h); camino.lineTo(0f, h); camino.close()
        c.drawPath(camino, pincel)
    }
}

/** Deslizador (volumen y avance de la canción). Mientras lo arrastras manda tu dedo, no la laptop. */
class Deslizador @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG); private val camino = Path(); private val caja = RectF()
    private var arrastra = false; private var sueltaEn = 0L
    private var v = if (isInEditMode) .45f else 0f
    /** (valor, soltó) */
    var alMover: ((Float, Boolean) -> Unit)? = null

    val valor get() = v
    override fun pintar(p: Paleta) = invalidate()

    /** Valor que llega de la laptop; se ignora durante el gesto y un segundo después. */
    fun recibir(n: Float) {
        if (arrastra || System.currentTimeMillis() - sueltaEn < 1200) return
        if (abs(n - v) > .0005f) { v = n.coerceIn(0f, 1f); invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta; val r = 9 * dp; val cy = height / 2f
        val x = r + (width - 2 * r) * v
        pincel.color = p.de("field"); c.drawRect(0f, cy - 4 * dp, width.toFloat(), cy + 4 * dp, pincel)
        pincel.color = p.de("sel"); c.drawRect(0f, cy - 4 * dp, x, cy + 4 * dp, pincel)
        if (!isEnabled) return
        val alto = (if (arrastra) 15 else 12) * dp
        caja.set(x - r, cy - alto, x + r, cy + alto)
        pincel.color = p.de("fg"); c.drawPath(Corte.camino(caja, 4 * dp, camino), pincel)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        val r = 9 * dp
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { arrastra = true; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { arrastra = false; sueltaEn = System.currentTimeMillis() }
        }
        v = ((e.x - r) / (width - 2 * r)).coerceIn(0f, 1f); invalidate()
        if (e.actionMasked != MotionEvent.ACTION_CANCEL) alMover?.invoke(v, !arrastra)
        return true
    }
}

/** Carátula con esquinas cortadas; sin imagen muestra el sello 力 sobre un grabado. */
class Caratula @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val camino = Path(); private val caja = RectF(); private val recorte = Rect()
    var imagen: Bitmap? = null; set(v) { field = v; invalidate() }

    override fun pintar(p: Paleta) = invalidate()

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta
        caja.set(0f, 0f, width.toFloat(), height.toFloat())
        c.save(); c.clipPath(Corte.camino(caja, 8 * dp, camino))
        pincel.color = p.de("field"); c.drawRect(caja, pincel)
        val b = imagen
        if (b != null) {
            val l = minOf(b.width, b.height)
            recorte.set((b.width - l) / 2, (b.height - l) / 2, (b.width + l) / 2, (b.height + l) / 2)
            pincel.color = -1; c.drawBitmap(b, recorte, caja, pincel)
        } else {
            pincel.color = p.de("linea"); pincel.strokeWidth = dp
            var x = -height.toFloat()
            while (x < width) { c.drawLine(x, height.toFloat(), x + height, 0f, pincel); x += 6 * dp }
            pincel.color = p.de("sel"); pincel.textSize = height * .46f
            c.drawText("力", (width - pincel.measureText("力")) / 2, height / 2f - (pincel.ascent() + pincel.descent()) / 2, pincel)
        }
        c.restore()
    }
}
