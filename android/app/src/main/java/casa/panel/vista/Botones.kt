package casa.panel.vista

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import casa.panel.R
import casa.panel.tema.Paleta
import casa.panel.tema.Tema
import casa.panel.tema.Tematizable

/** Base de lo que se toca: papel cortado que al apretar profundiza su corte. */
abstract class Tocable(c: Context, a: AttributeSet?) : View(c, a), Tematizable {
    protected val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val texto = TextPaint(Paint.ANTI_ALIAS_FLAG)
    protected val caja = RectF()
    private val camino = Path()

    /** Si repite, mantener apretado vuelve a disparar (flechas, volumen, canal). */
    var repite = false
    private val otraVez = object : Runnable {
        override fun run() { if (isPressed) { performClick(); postDelayed(this, 130) } }
    }

    init { isClickable = true; isFocusable = true }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (repite) { isPressed = true; invalidate(); performClick(); postDelayed(otraVez, 420); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                if (repite) { isPressed = false; removeCallbacks(otraVez); invalidate(); return true }
        }
        if (repite) return true
        return super.onTouchEvent(e)
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }
    override fun setEnabled(si: Boolean) { super.setEnabled(si); alpha = if (si) 1f else .45f }
    override fun pintar(p: Paleta) = invalidate()

    override fun onInitializeAccessibilityNodeInfo(i: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(i); i.className = Button::class.java.name; i.isSelected = isSelected
    }

    protected fun plano(c: Canvas, fondo: Int, borde: Int = 0) {
        caja.set(0f, 0f, width.toFloat(), height.toFloat()); caja.inset(dp / 2, dp / 2)
        val corte = Corte.para(caja.width(), caja.height(), dp) + if (isPressed) 3 * dp else 0f
        Corte.camino(caja, corte, camino)
        pincel.style = Paint.Style.FILL; pincel.color = fondo; c.drawPath(camino, pincel)
        if (isPressed) { pincel.color = Tema.paleta.de("linea"); c.drawPath(camino, pincel) }
        if (borde != 0) {
            pincel.style = Paint.Style.STROKE; pincel.strokeWidth = dp; pincel.color = borde; c.drawPath(camino, pincel)
        }
    }

    protected fun icono(c: Canvas, d: Drawable, x: Float, y: Float, lado: Float, color: Int) {
        d.setBounds((x - lado / 2).toInt(), (y - lado / 2).toInt(), (x + lado / 2).toInt(), (y + lado / 2).toInt())
        d.setTint(color); d.draw(c)
    }
}

/**
 * Botón de Lithic («plaque»). app:nivel elige su receta:
 * quieta (normal) · oro (la acción importante) · peligro · fila (opción de una lista) · segmento (pestaña).
 */
class Placa @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : Tocable(c, a) {
    var rotulo = atributo(a, R.styleable.Panel_rotulo, ""); set(v) { if (field != v) { field = v; contentDescription = v; invalidate() } }
    var nivel = atributo(a, R.styleable.Panel_nivel, "quieta"); set(v) { if (field != v) { field = v; invalidate() } }
    private var dibujo: Drawable? = null
    private val tamano: Float

    init {
        val t = c.obtainStyledAttributes(a, R.styleable.Panel)
        dibujo = t.getDrawable(R.styleable.Panel_icono)?.mutate()
        tamano = t.getDimension(R.styleable.Panel_cuerpo, 16 * dp)
        repite = t.getBoolean(R.styleable.Panel_repite, false)
        t.recycle()
        if (rotulo.isNotEmpty()) contentDescription = rotulo
    }

    fun ponerIcono(id: Int) { dibujo = context.getDrawable(id)?.mutate(); invalidate() }

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta
        val elegida = isSelected
        val (fondo, tinta, borde) = when {
            nivel == "oro" -> Triple("gold", "onGold", "nada")
            nivel == "peligro" -> Triple("jasper", "onJasper", "nada")
            nivel == "segmento" -> if (elegida) Triple("sel", "onSel", "nada") else Triple("nada", "fg2", "nada")
            nivel == "fila" -> if (elegida) Triple("container", "fg", "sel") else Triple("field", "fg2", "nada")
            elegida -> Triple("sel", "onSel", "nada")
            else -> Triple("field", "fg", "vein")
        }
        plano(c, p.de(fondo), p.de(borde))
        val cx = width / 2f; val cy = height / 2f
        val d = dibujo
        if (d != null) { icono(c, d, cx, cy, (height * .5f).coerceIn(18 * dp, 28 * dp), p.de(tinta)); return }
        texto.typeface = Tema.letra(context, "media"); texto.color = p.de(tinta); texto.textSize = tamano
        val margen = if (nivel == "fila") 19 * dp else 6 * dp
        // Un rótulo largo primero se achica un poco y después se corta con puntos.
        val hueco = width - 2 * margen
        val ancho = texto.measureText(rotulo)
        if (ancho > hueco) texto.textSize = tamano * (hueco / ancho).coerceAtLeast(.84f)
        val r = TextUtils.ellipsize(rotulo, texto, hueco, TextUtils.TruncateAt.END).toString()
        val x = if (nivel == "fila") margen else cx - texto.measureText(r) / 2
        c.drawText(r, x, cy - (texto.ascent() + texto.descent()) / 2, texto)
    }
}

/** Ficha grande con ícono, nombre y estado (micrófono, habitación). app:vertical la apila. */
class Ficha @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : Tocable(c, a) {
    private val nombre = atributo(a, R.styleable.Panel_titulo, "")
    private val vertical: Boolean
    private var dibujo: Drawable? = null
    private var estado = atributo(a, R.styleable.Panel_nota, "")
    private var detalle = ""; private var fondo = "field"; private var tinta = "fg"; private var tono = "fg2"

    init {
        val t = c.obtainStyledAttributes(a, R.styleable.Panel)
        dibujo = t.getDrawable(R.styleable.Panel_icono)?.mutate(); vertical = t.getBoolean(R.styleable.Panel_vertical, false)
        t.recycle()
    }

    fun poner(estado: String, icono: Int, fondo: String, tinta: String, tono: String, detalle: String = "") {
        this.estado = estado; this.fondo = fondo; this.tinta = tinta; this.tono = tono; this.detalle = detalle
        dibujo = context.getDrawable(icono)?.mutate(); contentDescription = "$nombre: $estado. $detalle"; invalidate()
    }

    private fun linea(c: Canvas, t: String, x: Float, y: Float, tam: Float, letra: String, color: Int, centro: Boolean) {
        texto.textSize = tam * dp; texto.typeface = Tema.letra(context, letra); texto.color = color
        // En una ficha angosta (teléfono) la letra se achica antes de cortarse con puntos.
        val hueco = width - (if (centro) 20 * dp else x + 12 * dp); val ancho = texto.measureText(t)
        if (ancho > hueco) texto.textSize = tam * dp * (hueco / ancho * .99f).coerceAtLeast(.72f)
        val r = TextUtils.ellipsize(t, texto, hueco, TextUtils.TruncateAt.END).toString()
        c.drawText(r, if (centro) x - texto.measureText(r) / 2 else x, y, texto)
    }

    override fun onDraw(c: Canvas) {
        val p = Tema.paleta
        plano(c, p.de(fondo), if (fondo == "sel") 0 else p.de("vein"))
        val cy = height / 2f
        val segunda = if (tinta == "onSel") p.de("onSel") else p.de("fg2")
        if (vertical) {
            val cx = width / 2f
            dibujo?.let { icono(c, it, cx, cy - 38 * dp, 72 * dp, p.de(tono)) }
            linea(c, estado, cx, cy + 36 * dp, 25f, "negrita", p.de(tinta), true)
            linea(c, detalle, cx, cy + 68 * dp, 15f, "sans", segunda, true)
        } else {
            val angosta = width < 215 * dp; val x = (if (angosta) 58 else 73) * dp
            dibujo?.let { icono(c, it, (if (angosta) 32 else 40) * dp, cy, (if (angosta) 32 else 36) * dp, p.de(tono)) }
            linea(c, nombre, x, cy - 8 * dp, 15f, "sans", segunda, false)
            linea(c, estado, x, cy + 18 * dp, 21f, "negrita", p.de(tinta), false)
        }
    }
}
