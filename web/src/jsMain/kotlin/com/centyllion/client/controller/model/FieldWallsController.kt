package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.FieldWallState
import com.centyllion.model.FieldWalls
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Parois d'un **champ**, dessinées et cliquables.
 *
 * Un clic sur une paroi la fait passer à l'état suivant : **Neumann** (imperméable, croix rouge),
 * **Torique** (flèche verte, on ressort du côté opposé), **Dirichlet** (paroi bleue, valeur
 * imposée — le champ de saisie apparaît *en dehors* du carré, bien au-dessus, bien au-dessous,
 * bien à gauche ou bien à droite, comme la valeur d'un bord sur un schéma).
 *
 * Les quatre parois sont indépendantes : un champ peut être imperméable à gauche, torique en haut
 * et imposé à 0,6 en bas.
 */
class FieldWallsController(
    initialWalls: FieldWalls,
    val page: BulmaPage,
    var onUpdate: (old: FieldWalls, new: FieldWalls) -> Unit = { _, _ -> }
) {

    var data: FieldWalls by observable(initialWalls) { _, old, new ->
        if (old != new) {
            draw()
            refreshValues()
            onUpdate(old, new)
        }
    }

    var readOnly: Boolean = false
        set(value) {
            field = value
            draw()
            refreshValues()
        }

    private val toricColor = "#2f9e44"
    private val closedColor = "#c92a2a"
    private val dirichletColor = "#3273dc"

    /** Cadre commun au dessin et aux quatre champs de valeur, en pixels. */
    private val frameWidth = 320
    private val frameHeight = 282

    private val box = Div().apply {
        root.style.setProperty("position", "relative")
        root.style.setProperty("width", "${frameWidth}px")
        root.style.setProperty("height", "${frameHeight}px")
        root.style.setProperty("margin", "0 auto")
    }

    private val legend = Div().apply {
        root.style.setProperty("font-size", "0.7rem")
        root.style.setProperty("color", "#7a7a7a")
        root.style.setProperty("text-align", "center")
        root.style.setProperty("margin-top", "0.3rem")
        root.innerHTML =
            """<span style="color:$toricColor">&#8594;</span> ${page.i18n("Toric")}""" +
                    """ &nbsp;·&nbsp; <span style="color:$closedColor">&#10005;</span> ${page.i18n("Impermeable")}""" +
                    """ &nbsp;·&nbsp; <span style="color:$dirichletColor">&#9632;</span> ${page.i18n("Dirichlet")}"""
    }

    val container = Column(
        Label(page.i18n("Boundary conditions")),
        box,
        legend,
        size = ColumnSize.Full
    )

    /** Champs de valeur des parois de Dirichlet, indexés par côté (0 gauche … 3 bas). */
    private val valueInputs: List<HTMLInputElement> = (0..3).map { side -> createValueInput(side) }

    init {
        valueInputs.forEach { box.root.appendChild(it) }
        draw()
        refreshValues()

        box.root.addEventListener("click", { event ->
            if (!readOnly) {
                val target = (event as? Event)?.target as? org.w3c.dom.Element
                val wall = target?.closest("[data-wall]")?.getAttribute("data-wall")?.toIntOrNull()
                if (wall != null) {
                    // cycle demandé : imperméable -> torique -> Dirichlet -> imperméable
                    val next = when (data.state(wall)) {
                        FieldWallState.NEUMANN -> FieldWallState.TORIC
                        FieldWallState.TORIC -> FieldWallState.DIRICHLET
                        FieldWallState.DIRICHLET -> FieldWallState.NEUMANN
                    }
                    data = data.withState(wall, next)
                }
            }
        })
    }

    /**
     * Champ de valeur d'une paroi, posé **en dehors** du carré : bien à gauche, bien à droite,
     * bien au-dessus ou bien au-dessous du dessin, jamais sur la paroi.
     */
    private fun createValueInput(side: Int): HTMLInputElement {
        val input = kotlinx.browser.document.createElement("input") as HTMLInputElement
        input.type = "number"
        input.step = "0.05"
        input.min = "0"
        input.max = "1"
        input.className = "input is-small"
        input.style.setProperty("position", "absolute")
        input.style.setProperty("width", "4rem")
        input.style.setProperty("height", "1.9rem")
        input.style.setProperty("font-size", "0.8rem")
        input.style.setProperty("text-align", "center")
        input.style.setProperty("padding", "0 0.25rem")
        when (side) {
            0 -> {
                input.style.setProperty("left", "0")
                input.style.setProperty("top", "50%")
                input.style.setProperty("transform", "translateY(-50%)")
            }
            1 -> {
                input.style.setProperty("right", "0")
                input.style.setProperty("top", "50%")
                input.style.setProperty("transform", "translateY(-50%)")
            }
            2 -> {
                input.style.setProperty("top", "0")
                input.style.setProperty("left", "50%")
                input.style.setProperty("transform", "translateX(-50%)")
            }
            else -> {
                input.style.setProperty("bottom", "0")
                input.style.setProperty("left", "50%")
                input.style.setProperty("transform", "translateX(-50%)")
            }
        }
        input.addEventListener("input", {
            val typed = input.value.replace(',', '.').toFloatOrNull()
            if (typed != null) {
                data = data.withValue(side, typed.coerceIn(0f, 1f))
            }
        })
        return input
    }

    /** Affiche le champ de valeur seulement pour les parois de Dirichlet. */
    private fun refreshValues() {
        valueInputs.forEachIndexed { side, input ->
            val visible = data.state(side) == FieldWallState.DIRICHLET
            input.style.setProperty("display", if (visible) "block" else "none")
            input.disabled = readOnly
            if (visible && input != kotlinx.browser.document.activeElement) {
                input.value = ((data.value(side) * 100).toInt() / 100.0).toString()
            }
        }
    }

    private fun fillOf(state: FieldWallState): String = when (state) {
        FieldWallState.DIRICHLET -> dirichletColor
        FieldWallState.TORIC -> "#eef3ef"
        FieldWallState.NEUMANN -> "#f7eeee"
    }

    private fun strokeOf(state: FieldWallState): String = when (state) {
        FieldWallState.DIRICHLET -> dirichletColor
        FieldWallState.TORIC -> "#8a8f9a"
        FieldWallState.NEUMANN -> "#6d7180"
    }

    /** L'infobulle dit l'état courant et l'état suivant : le cycle n'est pas devinable sinon. */
    private fun tipOf(state: FieldWallState): String = when (state) {
        FieldWallState.NEUMANN -> page.i18n("Impermeable") + " \u2192 " + page.i18n("Toric")
        FieldWallState.TORIC -> page.i18n("Toric") + " \u2192 " + page.i18n("Dirichlet")
        FieldWallState.DIRICHLET -> page.i18n("Dirichlet") + " \u2192 " + page.i18n("Impermeable")
    }

    /**
     * Flèche sortante (torique) ou croix (imperméable), centrée sur la bande de la paroi.
     * Le carré va de (95, 85) à (225, 215) ; les parois font 12 px d'épaisseur.
     */
    private fun symbol(side: Int, state: FieldWallState): String = when (state) {
        // la paroi elle-même est bleue, la valeur est à côté : pas de symbole
        FieldWallState.DIRICHLET -> ""
        FieldWallState.TORIC -> when (side) {
            0 -> """<path d="M93 150 H85" stroke="$toricColor" stroke-width="2" fill="none"/><path d="M89 145 L85 150 L89 155" stroke="$toricColor" stroke-width="2" fill="none"/>"""
            1 -> """<path d="M227 150 H235" stroke="$toricColor" stroke-width="2" fill="none"/><path d="M231 145 L235 150 L231 155" stroke="$toricColor" stroke-width="2" fill="none"/>"""
            2 -> """<path d="M160 83 V75" stroke="$toricColor" stroke-width="2" fill="none"/><path d="M155 79 L160 75 L165 79" stroke="$toricColor" stroke-width="2" fill="none"/>"""
            else -> """<path d="M160 217 V225" stroke="$toricColor" stroke-width="2" fill="none"/><path d="M155 221 L160 225 L165 221" stroke="$toricColor" stroke-width="2" fill="none"/>"""
        }
        FieldWallState.NEUMANN -> when (side) {
            0 -> """<path d="M86 144 L92 156" stroke="$closedColor" stroke-width="2" fill="none"/><path d="M86 156 L92 144" stroke="$closedColor" stroke-width="2" fill="none"/>"""
            1 -> """<path d="M228 144 L234 156" stroke="$closedColor" stroke-width="2" fill="none"/><path d="M228 156 L234 144" stroke="$closedColor" stroke-width="2" fill="none"/>"""
            2 -> """<path d="M154 76 L166 82" stroke="$closedColor" stroke-width="2" fill="none"/><path d="M154 82 L166 76" stroke="$closedColor" stroke-width="2" fill="none"/>"""
            else -> """<path d="M154 218 L166 224" stroke="$closedColor" stroke-width="2" fill="none"/><path d="M154 224 L166 218" stroke="$closedColor" stroke-width="2" fill="none"/>"""
        }
    }

    /** Géométrie d'une paroi : x, y, largeur, hauteur. */
    private fun rectOf(side: Int): List<Int> = when (side) {
        0 -> listOf(83, 85, 12, 130)
        1 -> listOf(225, 85, 12, 130)
        2 -> listOf(95, 73, 130, 12)
        else -> listOf(95, 215, 130, 12)
    }

    /**
     * Dessine l'état courant **en place** : le SVG n'est créé qu'une fois, puis les parois
     * changent d'attributs. Reconstruire le dessin à chaque clic perdait le clic suivant quand
     * deux clics se suivaient de près (le second tombait sur un élément déjà remplacé).
     */
    private fun draw() {
        val host = box.root
        if (host.querySelector("svg") == null) {
            val skeleton = """
                <svg viewBox="0 0 $frameWidth $frameHeight" width="$frameWidth" height="$frameHeight" style="display:block">
                    <rect x="95" y="85" width="130" height="130" fill="#f6f6f9" stroke="#b5b5b5" stroke-width="1"/>
                    ${(0..3).joinToString("") { side ->
                        val (x, y, w, h) = rectOf(side)
                        """<rect data-wall="$side" x="$x" y="$y" width="$w" height="$h" rx="2" style="cursor:pointer"><title></title></rect>"""
                    }}
                    ${(0..3).joinToString("") { """<g data-symbol="$it" style="pointer-events:none"></g>""" }}
                </svg>
            """
            host.insertBefore(
                kotlinx.browser.document.createRange().createContextualFragment(skeleton).firstElementChild!!,
                host.firstChild
            )
        }

        val svg = host.querySelector("svg") ?: return
        svg.setAttribute("style", "opacity:${if (readOnly) "0.6" else "1"}; display:block")
        for (side in 0..3) {
            val state = data.state(side)
            val rect = svg.querySelector("[data-wall=\"$side\"]")
            rect?.setAttribute("fill", fillOf(state))
            rect?.setAttribute("stroke", strokeOf(state))
            rect?.querySelector("title")?.textContent = tipOf(state)
            svg.querySelector("[data-symbol=\"$side\"]")?.innerHTML = symbol(side, state)
        }
    }

}
