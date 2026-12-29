package casa.panel.tema

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import casa.panel.R

/** Vista que sabe pintarse con los roles de la paleta. */
interface Tematizable { fun pintar(p: Paleta) }

/** La paleta en uso y las letras de Lithic. */
object Tema {
    var paleta: Paleta = Paleta.firma
        private set

    /** Cambia la paleta y repinta todo el árbol: así la tablet sigue al fondo de la laptop en vivo. */
    fun aplicar(nueva: Paleta, raiz: View) { paleta = nueva; repintar(raiz) }

    fun repintar(v: View) {
        if (v is Tematizable) v.pintar(paleta)
        if (v is ViewGroup) for (i in 0 until v.childCount) repintar(v.getChildAt(i))
    }

    private val letras = HashMap<String, Typeface>()

    fun letra(c: Context, nombre: String): Typeface = letras.getOrPut(nombre) {
        c.resources.getFont(when (nombre) {
            "negrita" -> R.font.geologica_bold
            "media" -> R.font.geologica_medium
            "mono" -> R.font.martian_mono
            else -> R.font.geologica_regular
        })
    }
}
