package com.centyllion.client.controller.utils

import bulma.*
import com.centyllion.model.ModelElement
import kotlinx.browser.document
import kotlinx.html.dom.create
import kotlinx.html.js.hr
import kotlin.properties.Delegates
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

fun <T> Array<T>.push(e: T): Int = asDynamic().push(e) as Int
fun <T> Array<T>.pop(): T = asDynamic().pop() as T

class DeleteCallbackProperty<T>(
    var callback: ((T) -> Unit)? = null,
    val controller: Controller<T, *, *>,
    val deleteSetter: (old: Delete?, new: Delete?) -> Unit
): ReadWriteProperty<Any, ((T) -> Unit)?> {

    private var delete: Delete? = null

    var readOnly by Delegates.observable(false) { _, old, new ->
        if (old != new) delete?.hidden = new
    }

    override fun getValue(thisRef: Any, property: KProperty<*>) = callback

    override fun setValue(thisRef: Any, property: KProperty<*>, value: ((T) -> Unit)?) {
        if (callback != value) {
            val oldDelete = delete
            if (value != null) {
                delete = Delete { value(controller.data) }
                delete?.hidden = controller.readOnly
            } else {
                delete = null
            }
            callback = value
            if (oldDelete != delete) deleteSetter(oldDelete, delete)
        }
    }
}

fun editorBox(title: String, icon: String?, vararg body: BulmaElement) = Div(
    Tabs(TabItem(title, icon).apply { active = true }, boxed = true).apply { root.classList.add("editor")},
    Box(*body).apply { root.classList.add("editor") }
).apply { root.style.display = "contents"}

/**
 * A static block title: centered, dark red, bold and underlined
 * (styled by the .centy-block-title CSS class, applied to the label
 * itself so it overrides Bulma's .label color).
 */
fun blockTitle(text: String): BulmaElement = Label(text).apply {
    root.classList.add("centy-block-title")
}


fun <T: ModelElement> List<T>.filtered(filter: String) =
    if (filter.isBlank()) this
    else this.filter { it.name.contains(filter, true) || it.description.contains(filter, true) }

fun createHr() = document.create.hr()

/**
 * Blue rule between the blocks of an editor, with some air above it, so that the
 * information block, the mask and the boundary conditions of an editor read as separate.
 */
fun blockSeparator(): BulmaElement = HtmlWrapper(createHr().also {
    it.classList.add("centy-block-separator")
    it.style.marginTop = "1.5rem"
    it.style.marginBottom = "0.5rem"
})

/** Nombre de paliers de saturation précalculés par type d'agent. */
const val SATURATION_BINS = 32

/**
 * Même couleur, avec une autre saturation : la teinte et la valeur (luminosité) sont conservées.
 *
 * [color] est encodé comme le tampon de l'image (octet rouge en poids faible, puis vert, puis
 * bleu : 0xBBGGRR), et la valeur de retour suit le même encodage.
 */
fun saturateColor(color: Int, saturation: Double): Int {
    val r = (color and 0xff) / 255.0
    val g = ((color ushr 8) and 0xff) / 255.0
    val b = ((color ushr 16) and 0xff) / 255.0
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta == 0.0 -> 0.0
        max == r -> 60.0 * (((g - b) / delta) % 6.0)
        max == g -> 60.0 * (((b - r) / delta) + 2.0)
        else -> 60.0 * (((r - g) / delta) + 4.0)
    }
    val hex = hsvToHex(hue, saturation.coerceIn(0.0, 1.0), max)
    val red = hex.substring(1, 3).toInt(16)
    val green = hex.substring(3, 5).toInt(16)
    val blue = hex.substring(5, 7).toInt(16)
    return red or (green shl 8) or (blue shl 16)
}

/**
 * Couleur CSS `#rrggbb` d'une teinte (0 à 360°), d'une saturation et d'une valeur (0 à 1).
 * Utilisée par le bandeau HSV de l'éditeur de couleur.
 */
fun hsvToHex(hue: Double, saturation: Double, value: Double): String {
    val h = ((hue % 360.0) + 360.0) % 360.0
    val s = saturation.coerceIn(0.0, 1.0)
    val v = value.coerceIn(0.0, 1.0)
    val sector = h / 60.0
    val index = sector.toInt() % 6
    val fraction = sector - sector.toInt()
    val p = v * (1 - s)
    val q = v * (1 - s * fraction)
    val t = v * (1 - s * (1 - fraction))
    val (r, g, b) = when (index) {
        0 -> Triple(v, t, p)
        1 -> Triple(q, v, p)
        2 -> Triple(p, v, t)
        3 -> Triple(p, q, v)
        4 -> Triple(t, p, v)
        else -> Triple(v, p, q)
    }
    fun channel(x: Double) = (x * 255).toInt().coerceIn(0, 255).toString(16).padStart(2, '0')
    return "#" + channel(r) + channel(g) + channel(b)
}

/**
 * Infobulle d'un bouton : le texte s'affiche après deux secondes de survol (règle CSS
 * `.centy-tooltip`), et disparaît dès que la souris quitte l'élément.
 */
fun <T : BulmaElement> T.withTooltip(text: String): T {
    root.classList.add("centy-tooltip")
    root.setAttribute("data-tooltip", text)
    return this
}
