package casa.panel.tema

import android.graphics.Color
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Los roles de color de Lithic, el diseño de Ryoku.
 *
 * Sigue la receta de docs/lithic/palette.md: Lithic pone la luminosidad de cada plano y el fondo
 * de pantalla solo tiñe. Por eso el contraste se mantiene con cualquier fondo.
 */
class Paleta private constructor(val oscura: Boolean, val glosa: Boolean, private val roles: Map<String, Int>) {

    fun de(rol: String): Int = roles[rol] ?: if (rol == "nada") Color.TRANSPARENT else roles.getValue("fg")

    companion object {
        private val FIRMA_OSCURA = tabla(
            "edge" to "#6d6357", "fg" to "#ece2d7", "fg2" to "#cac1b6", "fg3" to "#a69d93", "field" to "#3d352c",
            "gold" to "#ce5e32", "goldInk" to "#e7774d", "ground" to "#0e0a07", "jasper" to "#f16b7d",
            "onGold" to "#000000", "onSel" to "#000000", "sel" to "#ce5e32", "slab" to "#2e2820",
            "stone1" to "#17130e", "stone2" to "#211c16", "stone3" to "#39322a", "stone4" to "#352e26", "vein" to "#4a4138",
        )
        private val FIRMA_CLARA = tabla(
            "edge" to "#a59d94", "fg" to "#1f1810", "fg2" to "#4e463d", "fg3" to "#645c53", "field" to "#e5e0da",
            "gold" to "#ce5e32", "goldInk" to "#a33e0e", "ground" to "#ece7e2", "jasper" to "#ab2944",
            "onGold" to "#000000", "onSel" to "#000000", "sel" to "#ce5e32", "slab" to "#fffdfc",
            "stone1" to "#f1ede8", "stone2" to "#f6f2ef", "stone3" to "#efeae5", "stone4" to "#fffffe", "vein" to "#d3ccc5",
        )

        /** Escaleras de luminosidad (OKLCH) de tokens.json: clave = oscuro/claro + contraste. */
        private val ESCALERAS = mapOf(
            "dark" to escalera(.505, .918, .815, .7, .335, .82, .82, .15, .74, .28, .28, .82, .28, .189, .23, .322, .306, .383),
            "darkHigh" to escalera(.62, .96, .89, .79, .33, .88, .88, .11, .78, .16, .16, .88, .262, .16, .205, .312, .292, .5),
            "light" to escalera(.7, .215, .4, .48, .888, .78, .488, .93, .486, .12, .985, .48, .996, .947, .964, .94, 1.0, .85),
            "lightHigh" to escalera(.6, .15, .34, .42, .885, .78, .47, .93, .468, .1, .99, .41, .996, .948, .964, .938, 1.0, .74),
        )

        val firma: Paleta get() = terminar(FIRMA_OSCURA, true, true)

        /** Paleta a partir de lo que manda el agente (colors.json, shell.json y matugen.json de Ryoku). */
        fun desde(tema: JSONObject): Paleta {
            val c = tema.optJSONObject("colores") ?: JSONObject()
            fun color(k: String) = runCatching { Color.parseColor(c.getString(k)) }.getOrNull()
            val glosa = tema.optBoolean("glosa", true)
            val superficie = color("surface")
            val fondoOscuro = superficie == null || luma(superficie) <= .5
            if (tema.optString("origen") != "wallpaper" || superficie == null) {
                val oscura = when (tema.optString("modo")) { "light" -> false; "dark" -> true; else -> fondoOscuro }
                return terminar(if (oscura) FIRMA_OSCURA else FIRMA_CLARA, oscura, glosa)
            }
            val alto = tema.optString("contraste") == "high"
            val e = ESCALERAS.getValue((if (fondoOscuro) "dark" else "light") + if (alto) "High" else "")
            val factor = when (tema.optString("tinte")) { "low" -> 1.8; "medium" -> 2.6; else -> 1.0 }

            val s = tinteDe(color("surfaceVariant") ?: superficie)
            val piedra = Tinte(min(.019, s.c) * factor, s.h)
            val suelo = Tinte(min(.012, s.c) * factor, s.h)
            val vena = Tinte(piedra.c * 1.2, s.h)
            val tinta = tinteDe(color("onSurface") ?: Color.WHITE).let { Tinte(min(.022, it.c), it.h) }
            val acento = color("primary")?.let(::tinteDe)?.let { Tinte(min(.15, it.c), it.h) } ?: Tinte(.15, 41.0)
            val sobre = Tinte(.06, acento.h)
            val jaspe = Tinte(.17, color("error")?.let(::tinteDe)?.h ?: 16.0)

            return terminar(e.mapValues { (rol, luz) ->
                pintar(luz, when (rol) {
                    "ground" -> suelo
                    "vein", "edge" -> vena
                    "fg", "fg2", "fg3" -> tinta
                    "sel", "gold", "goldInk" -> acento
                    "onSel", "onGold" -> sobre
                    "jasper" -> jaspe
                    else -> piedra
                })
            }, fondoOscuro, glosa)
        }

        private fun terminar(base: Map<String, Int>, oscura: Boolean, glosa: Boolean): Paleta {
            val m = HashMap(base)
            m["jade"] = Color.parseColor(if (oscura) "#7ab8a0" else "#25715c")
            m["amber"] = Color.parseColor(if (oscura) "#d8ad52" else "#855d00")
            m["container"] = conAlfa(m.getValue("sel"), if (oscura) .21f else .16f)
            m["linea"] = conAlfa(m.getValue("fg"), if (oscura) .10f else .12f)
            m["guia"] = conAlfa(m.getValue("fg"), if (oscura) .20f else .24f)
            m["onJasper"] = if (luma(m.getValue("jasper")) > .5) Color.BLACK else Color.WHITE
            return Paleta(oscura, glosa, m)
        }

        fun conAlfa(c: Int, a: Float) = Color.argb((Color.alpha(c) * a).toInt(), Color.red(c), Color.green(c), Color.blue(c))

        private fun tabla(vararg p: Pair<String, String>) = p.associate { it.first to Color.parseColor(it.second) }

        private fun escalera(vararg v: Double) = listOf(
            "edge", "fg", "fg2", "fg3", "field", "gold", "goldInk", "ground", "jasper", "onGold", "onSel", "sel",
            "slab", "stone1", "stone2", "stone3", "stone4", "vein",
        ).zip(v.toList()).toMap()

        private fun luma(c: Int) = (.299 * Color.red(c) + .587 * Color.green(c) + .114 * Color.blue(c)) / 255

        // --- OKLCH ---------------------------------------------------------------------------
        private class Tinte(val c: Double, val h: Double)

        private fun lineal(v: Int): Double { val x = v / 255.0; return if (x <= .04045) x / 12.92 else ((x + .055) / 1.055).pow(2.4) }

        private fun tinteDe(color: Int): Tinte {
            val r = lineal(Color.red(color)); val g = lineal(Color.green(color)); val b = lineal(Color.blue(color))
            val l = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
            val m = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
            val s = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
            val a = 1.9779984951 * l - 2.4285922050 * m + .4505937099 * s
            val bb = .0259040371 * l + .7827717662 * m - .8086757660 * s
            return Tinte(hypot(a, bb), (Math.toDegrees(atan2(bb, a)) + 360) % 360)
        }

        private fun aLineal(luz: Double, c: Double, h: Double): DoubleArray {
            val a = c * cos(Math.toRadians(h)); val b = c * sin(Math.toRadians(h))
            val l = (luz + .3963377774 * a + .2158037573 * b).pow(3)
            val m = (luz - .1055613458 * a - .0638541728 * b).pow(3)
            val s = (luz - .0894841775 * a - 1.2914855480 * b).pow(3)
            return doubleArrayOf(
                4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
                -.0041960863 * l - .7034186147 * m + 1.7076147010 * s,
            )
        }

        /** Un color con esa luminosidad y todo el croma del tinte que quepa en sRGB. */
        private fun pintar(luz: Double, t: Tinte): Int {
            fun cabe(c: Double) = aLineal(luz, c, t.h).all { it >= -1e-7 && it <= 1 + 1e-7 }
            var c = t.c
            if (!cabe(c)) {
                var bajo = 0.0; var alto = c
                repeat(24) { val medio = (bajo + alto) / 2; if (cabe(medio)) bajo = medio else alto = medio }
                c = bajo
            }
            val (r, g, b) = aLineal(luz, c, t.h).map {
                val x = it.coerceIn(0.0, 1.0)
                floor((if (x <= .0031308) x * 12.92 else 1.055 * x.pow(1 / 2.4) - .055) * 255 + .5).toInt()
            }
            return Color.rgb(r, g, b)
        }
    }
}
