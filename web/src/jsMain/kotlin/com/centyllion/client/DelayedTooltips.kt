package com.centyllion.client

import kotlinx.browser.document
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.MutationObserver
import org.w3c.dom.MutationObserverInit
import org.w3c.dom.Node
import org.w3c.dom.get

/**
 * Donne à toutes les infobulles du document le délai commun de deux secondes.
 *
 * Le navigateur affiche l'infobulle native d'un attribut `title` presque aussitôt ; le délai
 * demandé n'est donc pas réglable par cet attribut. On transporte le texte dans `data-tooltip`,
 * on pose la classe `centy-tooltip` — dont la règle CSS n'affiche le texte qu'après deux secondes
 * de survol — et on retire `title`, sinon les deux infobulles se superposeraient.
 *
 * L'installation porte sur tout le document puis sur les nœuds ajoutés ensuite (observateur de
 * mutations) : les boutons, curseurs, interrupteurs et menus déjà présents comme ceux construits
 * plus tard en bénéficient sans qu'aucun composant n'ait à s'en occuper.
 */
fun installDelayedTooltips() {
    fun convert(element: Element) {
        val title = element.getAttribute("title")
        if (title.isNullOrEmpty()) return
        element.removeAttribute("title")
        if (element.getAttribute("data-tooltip").isNullOrEmpty()) {
            element.setAttribute("data-tooltip", title)
        }
        element.classList.add("centy-tooltip")
    }

    fun convertTree(node: Node) {
        if (node is HTMLElement) convert(node)
        val children = node.childNodes
        for (i in 0 until children.length) {
            children[i]?.let { child -> convertTree(child) }
        }
    }

    val body = document.body ?: return
    convertTree(body)
    MutationObserver { records, _ ->
        for (record in records) {
            if (record.type == "attributes") {
                // un composant a réécrit `title` après coup (libellé qui suit l'état)
                (record.target as? HTMLElement)?.let { convert(it) }
                continue
            }
            val added = record.addedNodes
            for (i in 0 until added.length) {
                added[i]?.let { child -> convertTree(child) }
            }
        }
    }.observe(
        body,
        MutationObserverInit(
            childList = true, subtree = true,
            attributes = true, attributeFilter = arrayOf("title")
        )
    )
}
