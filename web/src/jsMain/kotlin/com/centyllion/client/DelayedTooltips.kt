package com.centyllion.client

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.MutationObserver
import org.w3c.dom.MutationObserverInit
import org.w3c.dom.Node
import org.w3c.dom.get
import org.w3c.dom.events.FocusEvent
import org.w3c.dom.events.MouseEvent

private const val TOOLTIP_DELAY_MS = 2000

/**
 * Donne à toutes les infobulles du document le délai commun de deux secondes.
 *
 * Le navigateur affiche l'infobulle native d'un attribut `title` presque aussitôt ; le délai
 * demandé n'est donc pas réglable par cet attribut. On transporte le texte dans `data-tooltip`,
 * on pose la classe `centy-tooltip`, et on retire `title`, sinon les deux infobulles se
 * superposeraient.
 *
 * Les infobulles sont rendues dans un élément unique `position: fixed` ajouté au `body` : les
 * pseudo-éléments CSS étaient rognés par les conteneurs à défilement horizontal de la barre de
 * simulation (le cadre rose), ce qui laissait des bandes noires coincées dans la barre. Le
 * positionnement fixe échappe à tout ancêtre `overflow: auto/hidden` et l'infobulle peut
 * s'afficher au-dessus ou au-dessous de la grille sans être coupée.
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

    // un seul calque d'infobulle flottant, jamais rogné par un conteneur à défilement
    val existing = document.getElementById("centy-floating-tooltip")
    val tooltip = (existing as? HTMLElement) ?: (document.createElement("div") as HTMLElement).also {
        it.id = "centy-floating-tooltip"
        it.className = "centy-floating-tooltip"
        body.appendChild(it)
    }

    var active: HTMLElement? = null
    var timer: Int? = null

    fun clearTimer() {
        timer?.let { window.clearTimeout(it) }
        timer = null
    }

    fun hide() {
        clearTimer()
        active = null
        tooltip.classList.remove("is-visible")
    }

    fun tooltipElementOf(node: Node?): HTMLElement? {
        var current: Node? = node
        while (current != null) {
            if (current is HTMLElement) {
                val text = current.getAttribute("data-tooltip")
                if (!text.isNullOrBlank()) return current
            }
            current = current.parentNode
        }
        return null
    }

    fun place(target: HTMLElement) {
        val text = target.getAttribute("data-tooltip").orEmpty()
        if (text.isBlank()) {
            hide()
            return
        }
        tooltip.textContent = text
        tooltip.classList.add("is-visible")
        val rect = target.getBoundingClientRect()
        val tt = tooltip.getBoundingClientRect()
        val margin = 8.0
        val viewportWidth = window.innerWidth.toDouble()
        val viewportHeight = window.innerHeight.toDouble()
        var left = rect.left + rect.width / 2.0 - tt.width / 2.0
        val maxLeft = maxOf(margin, viewportWidth - tt.width - margin)
        left = left.coerceIn(margin, maxLeft)
        var top = rect.bottom + margin
        if (top + tt.height > viewportHeight - margin) {
            top = rect.top - tt.height - margin
        }
        if (top < margin) top = margin
        tooltip.style.left = "${left}px"
        tooltip.style.top = "${top}px"
    }

    fun schedule(target: HTMLElement) {
        if (target === active && (timer != null || tooltip.classList.contains("is-visible"))) return
        hide()
        active = target
        timer = window.setTimeout({
            if (active === target) place(target)
        }, TOOLTIP_DELAY_MS)
    }

    fun enter(event: org.w3c.dom.events.Event) {
        val target = tooltipElementOf(event.target as? Node)
        if (target == null) {
            hide()
            return
        }
        schedule(target)
    }

    fun leave(event: org.w3c.dom.events.Event) {
        val related = when (event) {
            is MouseEvent -> event.relatedTarget as? Node
            is FocusEvent -> event.relatedTarget as? Node
            else -> null
        }
        val next = tooltipElementOf(related)
        if (next != null && next === active) return
        hide()
    }

    body.addEventListener("mouseover", { enter(it) }, true)
    body.addEventListener("mouseout", { leave(it) }, true)
    body.addEventListener("focusin", { enter(it) }, true)
    body.addEventListener("focusout", { leave(it) }, true)
    body.addEventListener("mousedown", { hide() }, true)
    window.addEventListener("scroll", { hide() }, true)
    window.addEventListener("resize", { hide() })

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
