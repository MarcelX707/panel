package casa.panel.vista

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import casa.panel.tema.Paleta
import casa.panel.tema.Tema
import casa.panel.tema.Tematizable
import kotlin.math.abs
import kotlin.math.min

/** Flechas y OK en una pieza tallada. Mantener una flecha la repite. */
class Cruceta @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    var alTocar: ((String) -> Unit)? = null
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG); private val camino = Path(); private val caja = RectF()
    private var tecla: String? = null
    private val repetir = object : Runnable {
        override fun run() { tecla?.takeIf { it != "ENTER" }?.let { alTocar?.invoke(it); postDelayed(this, 150) } }
    }

    init { contentDescription = "Flechas y OK de la tele" }

    override fun pintar(p: Paleta) = invalidate()
    override fun setEnabled(si: Boolean) { super.setEnabled(si); alpha = if (si) 1f else .45f }

    private val lado get() = min(width, height).toFloat()
    private val radio get() = lado * .17f

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta; val l = lado; val cx = width / 2f; val cy = height / 2f
        caja.set(cx - l / 2 + dp, cy - l / 2 + dp, cx + l / 2 - dp, cy + l / 2 - dp)
        Corte.camino(caja, l * .27f, camino, 14 * dp)
        pincel.style = Paint.Style.FILL; pincel.color = p.de("field"); c.drawPath(camino, pincel)
        pincel.style = Paint.Style.STROKE; pincel.strokeWidth = dp; pincel.color = p.de("vein"); c.drawPath(camino, pincel)
        // Las costuras entre las cuatro caras.
        val i = radio * 1.25f; val f = l * .345f
        for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) c.drawLine(cx + sx * i, cy + sy * i, cx + sx * f, cy + sy * f, pincel)
        pincel.strokeCap = Paint.Cap.SQUARE; pincel.strokeWidth = 3 * dp
        for ((t, x, y) in listOf(Triple("UP", 0, -1), Triple("DOWN", 0, 1), Triple("LEFT", -1, 0), Triple("RIGHT", 1, 0))) {
            pincel.color = p.de(if (tecla == t) "sel" else "fg")
            val px = cx + x * l * .34f; val py = cy + y * l * .34f; val s = 9 * dp
            camino.rewind()
            if (x == 0) { camino.moveTo(px - s, py - y * s / 2); camino.lineTo(px, py + y * s / 2); camino.lineTo(px + s, py - y * s / 2) }
            else { camino.moveTo(px - x * s / 2, py - s); camino.lineTo(px + x * s / 2, py); camino.lineTo(px - x * s / 2, py + s) }
            c.drawPath(camino, pincel)
        }
        pincel.strokeCap = Paint.Cap.BUTT; pincel.style = Paint.Style.FILL
        val hundido = if (tecla == "ENTER") 3 * dp else 0f
        caja.set(cx - radio, cy - radio, cx + radio, cy + radio)
        pincel.color = p.de("sel"); c.drawPath(Corte.camino(caja, radio * .5f + hundido, camino, 8 * dp), pincel)
        pincel.color = p.de("onSel"); pincel.typeface = Tema.letra(context, "negrita"); pincel.textSize = 19 * dp
        c.drawText("OK", cx - pincel.measureText("OK") / 2, cy - (pincel.ascent() + pincel.descent()) / 2, pincel)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = e.x - width / 2f; val y = e.y - height / 2f
                if (maxOf(abs(x), abs(y)) > lado / 2) return false
                val t = when {
                    maxOf(abs(x), abs(y)) < radio * 1.12f -> "ENTER"
                    abs(x) > abs(y) -> if (x > 0) "RIGHT" else "LEFT"
                    else -> if (y > 0) "DOWN" else "UP"
                }
                tecla = t
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                alTocar?.invoke(t); postDelayed(repetir, 420)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { tecla = null; removeCallbacks(repetir) }
        }
        invalidate(); return true
    }
}

/** Superficie para mover el puntero: un dedo mueve, un toque hace clic, dos dedos desplazan. */
class Tactil @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a), Tematizable {
    var alMover: ((Int, Int) -> Unit)? = null
    var alDesplazar: ((Int) -> Unit)? = null
    var alTocar: (() -> Unit)? = null
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG); private val camino = Path(); private val caja = RectF()
    private var x0 = 0f; private var y0 = 0f; private var recorrido = 0f; private var inicio = 0L; private var dedos = 0
    private var ultimo = 0L

    init { contentDescription = "Superficie del puntero de la tele" }
    override fun pintar(p: Paleta) = invalidate()

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta
        caja.set(dp, dp, width - dp, height - dp); Corte.camino(caja, 14 * dp, camino)
        pincel.style = Paint.Style.FILL; pincel.color = p.de("field"); c.drawPath(camino, pincel)
        pincel.style = Paint.Style.STROKE; pincel.strokeWidth = dp; pincel.color = p.de("vein"); c.drawPath(camino, pincel)
        pincel.style = Paint.Style.FILL; pincel.typeface = Tema.letra(context, "sans"); pincel.textSize = 15 * dp; pincel.color = p.de("fg2")
        listOf("Desliza para mover", "Toca para hacer clic", "Dos dedos para bajar").forEachIndexed { i, t ->
            c.drawText(t, (width - pincel.measureText(t)) / 2, height / 2f + (i - 1) * 26 * dp + 5 * dp, pincel)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; recorrido = 0f; inicio = e.eventTime; dedos = 1 }
            MotionEvent.ACTION_POINTER_DOWN -> { dedos = 2; x0 = e.x; y0 = e.y }
            MotionEvent.ACTION_MOVE -> if (e.eventTime - ultimo >= 16) {
                val dx = e.x - x0; val dy = e.y - y0; recorrido += abs(dx) + abs(dy)
                if (dedos == 2) { val n = (dy / dp / 6).toInt(); if (n != 0) { alDesplazar?.invoke(-n * 6); y0 = e.y; x0 = e.x } }
                else {
                    val mx = (dx / dp * 1.6f).toInt(); val my = (dy / dp * 1.6f).toInt()
                    if (mx != 0 || my != 0) { alMover?.invoke(mx, my); x0 = e.x; y0 = e.y }
                }
                ultimo = e.eventTime
            }
            MotionEvent.ACTION_UP -> if (dedos == 1 && recorrido < 12 * dp && e.eventTime - inicio < 300) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); alTocar?.invoke()
            }
        }
        return true
    }
}

/** Interruptor de pared: la cara apretada se hunde. */
class InterruptorPared @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : Tocable(c, a) {
    var encendido = isInEditMode; set(v) { field = v; contentDescription = "Luz de la habitación, " + if (v) "encendida" else "apagada"; invalidate() }
    private val camino = Path()

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta
        plano(c, p.de("stone3"), p.de("edge"))
        caja.set(24 * dp, 24 * dp, width - 24 * dp, height - 24 * dp)
        pincel.style = Paint.Style.FILL; pincel.color = p.de("ground")
        c.drawPath(Corte.camino(caja, 9 * dp, camino), pincel)
        caja.inset(4 * dp, 4 * dp)
        val medio = caja.centerY(); val arriba = caja.top; val abajo = caja.bottom
        c.save(); c.clipPath(Corte.camino(caja, 7 * dp, camino))
        pincel.color = p.de(if (encendido) "sel" else "field"); c.drawRect(caja.left, arriba, caja.right, medio, pincel)
        pincel.color = p.de(if (encendido) "field" else "edge"); c.drawRect(caja.left, medio, caja.right, abajo, pincel)
        pincel.color = p.de("ground"); c.drawRect(caja.left, medio - dp, caja.right, medio + dp, pincel)
        c.restore()
        // I arriba, O abajo, como en un interruptor de verdad.
        val cx = width / 2f; val y1 = (arriba + medio) / 2; val y2 = (medio + abajo) / 2
        pincel.color = p.de(if (encendido) "onSel" else "fg3"); c.drawRect(cx - 3 * dp, y1 - 18 * dp, cx + 3 * dp, y1 + 18 * dp, pincel)
        pincel.style = Paint.Style.STROKE; pincel.strokeWidth = 5 * dp; pincel.color = p.de(if (encendido) "fg3" else "fg")
        caja.set(cx - 12 * dp, y2 - 15 * dp, cx + 12 * dp, y2 + 15 * dp); c.drawPath(Corte.camino(caja, 6 * dp, camino), pincel)
    }
}
