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
 * Infobulle d'un bouton : le texte s'affiche après deux secondes de survol (règle CSS
 * `.centy-tooltip`), et disparaît dès que la souris quitte l'élément.
 */
fun <T : BulmaElement> T.withTooltip(text: String): T {
    root.classList.add("centy-tooltip")
    root.setAttribute("data-tooltip", text)
    return this
}
