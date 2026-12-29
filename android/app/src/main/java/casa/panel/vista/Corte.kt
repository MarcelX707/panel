package casa.panel.vista

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.min

/** Esquinas a 45° con un hombro suave, como papel cortado: la forma de Lithic. */
object Corte {
    /** El corte crece con la pieza: 4 en un botón chico, hasta 14 en un panel. */
    fun para(ancho: Float, alto: Float, dp: Float) = (min(ancho, alto) / 8f).coerceIn(4 * dp, 14 * dp)

    fun camino(r: RectF, corte: Float, salida: Path = Path(), hombro: Float = corte): Path {
        val c = min(corte, min(r.width(), r.height()) / 2)
        val h = min(c, hombro)                                    // un corte grande no agranda su hombro
        val b = min(c + h * .27f, min(r.width(), r.height()) / 2)  // hombro sobre el borde
        val d = h * .19f                                          // hombro hacia la cara
        salida.rewind()
        salida.moveTo(r.left + b, r.top)
        salida.lineTo(r.right - b, r.top)
        salida.quadTo(r.right - c, r.top, r.right - c + d, r.top + d)
        salida.lineTo(r.right - d, r.top + c - d)
        salida.quadTo(r.right, r.top + c, r.right, r.top + b)
        salida.lineTo(r.right, r.bottom - b)
        salida.quadTo(r.right, r.bottom - c, r.right - d, r.bottom - c + d)
        salida.lineTo(r.right - c + d, r.bottom - d)
        salida.quadTo(r.right - c, r.bottom, r.right - b, r.bottom)
        salida.lineTo(r.left + b, r.bottom)
        salida.quadTo(r.left + c, r.bottom, r.left + c - d, r.bottom - d)
        salida.lineTo(r.left + d, r.bottom - c + d)
        salida.quadTo(r.left, r.bottom - c, r.left, r.bottom - b)
        salida.lineTo(r.left, r.top + b)
        salida.quadTo(r.left, r.top + c, r.left + d, r.top + c - d)
        salida.lineTo(r.left + c - d, r.top + d)
        salida.quadTo(r.left + c, r.top, r.left + b, r.top)
        salida.close()
        return salida
    }
}

/** Fondo con esquinas cortadas y una línea fina opcional. */
class CorteDrawable(private val dp: Float) : Drawable() {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val camino = Path()
    private val caja = RectF()
    var fondo = 0; set(v) { field = v; invalidateSelf() }
    var borde = 0; set(v) { field = v; invalidateSelf() }

    override fun draw(c: Canvas) {
        caja.set(bounds); caja.inset(dp / 2, dp / 2)
        Corte.camino(caja, Corte.para(caja.width(), caja.height(), dp), camino)
        pincel.style = Paint.Style.FILL; pincel.color = fondo
        c.drawPath(camino, pincel)
        if (borde != 0) {
            pincel.style = Paint.Style.STROKE; pincel.strokeWidth = dp; pincel.color = borde
            c.drawPath(camino, pincel)
        }
    }

    override fun setAlpha(a: Int) { pincel.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { pincel.colorFilter = f }
    @Deprecated("Lo pide Drawable") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
