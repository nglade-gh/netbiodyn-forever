package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.BoundaryConditions
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * Les quatre parois de la grille, **dessinées et cliquables** : un carré dont chaque côté
 * s'ouvre ou se ferme d'un clic, au lieu de quatre interrupteurs dont le sens était obscur.
 *
 * Une **flèche verte** qui sort de la grille dit que la paroi est *torique* : un agent qui la
 * franchit réapparaît du côté opposé. Une **croix rouge** dit que la paroi est fermée : on ne la
 * traverse pas, et elle masque les voisins (voir [BoundaryConditions]).
 *
 * Le même contrôle sert aux agents et aux comportements : une seule représentation, donc une
 * seule lecture possible.
 */
class BoundaryConditionsController(
    initialData: BoundaryConditions,
    val page: BulmaPage,
    var onUpdate: (old: BoundaryConditions, new: BoundaryConditions) -> Unit = { _, _ -> }
) {

    var data: BoundaryConditions by observable(initialData) { _, old, new ->
        if (old != new) {
            draw()
            onUpdate(old, new)
        }
    }

    var readOnly: Boolean = false
        set(value) {
            field = value
            draw()
        }

    private val drawing = Div().apply { root.classList.add("cent-boundaries") }

    val container = Column(
        Label(page.i18n("Boundary conditions")),
        drawing,
        size = ColumnSize.Full
    )

    private val toricColor = "#2f9e44"
    private val closedColor = "#c92a2a"

    init {
        draw()
        drawing.root.addEventListener("click", { event ->
            if (!readOnly) {
                // le clic tombe sur un <rect> SVG : ce n'est pas un HTMLElement
                val target = (event as? Event)?.target as? org.w3c.dom.Element
                when (target?.closest("[data-wall]")?.getAttribute("data-wall")) {
                    "left" -> data = data.copy(left = !data.left)
                    "right" -> data = data.copy(right = !data.right)
                    "top" -> data = data.copy(top = !data.top)
                    "bottom" -> data = data.copy(bottom = !data.bottom)
                }
            }
        })
    }

    /** Trait de paroi : gris, plus épais quand la paroi est fermée. */
    private fun wall(wall: String, x: Int, y: Int, w: Int, h: Int, toric: Boolean): String {
        val stroke = if (toric) "#8a8f9a" else "#6d7180"
        return """<rect data-wall="$wall" x="$x" y="$y" width="$w" height="$h" rx="2" fill="${if (toric) "#eef3ef" else "#f7eeee"}" stroke="$stroke" stroke-width="1.5" style="cursor:pointer"/>"""
    }

    /** Flèche sortante (torique) ou croix (fermée), centrée sur la bande de la paroi. */
    private fun symbol(wall: String, toric: Boolean): String = when (wall) {
        "left" -> if (toric)
            """<g stroke="$toricColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M18 60 H9"/><path d="M13 55 L9 60 L13 65"/></g>"""
        else
            """<g stroke="$closedColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M11 55 L17 65"/><path d="M11 65 L17 55"/></g>"""
        "right" -> if (toric)
            """<g stroke="$toricColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M102 60 H111"/><path d="M107 55 L111 60 L107 65"/></g>"""
        else
            """<g stroke="$closedColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M103 55 L109 65"/><path d="M103 65 L109 55"/></g>"""
        "top" -> if (toric)
            """<g stroke="$toricColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M60 18 V9"/><path d="M55 13 L60 9 L65 13"/></g>"""
        else
            """<g stroke="$closedColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M55 11 L65 17"/><path d="M55 17 L65 11"/></g>"""
        else -> if (toric)
            """<g stroke="$toricColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M60 102 V111"/><path d="M55 107 L60 111 L65 107"/></g>"""
        else
            """<g stroke="$closedColor" stroke-width="2" fill="none" style="pointer-events:none"><path d="M55 103 L65 109"/><path d="M55 109 L65 103"/></g>"""
    }

    private fun draw() {
        val opacity = if (readOnly) "0.55" else "1"
        drawing.root.innerHTML = """
            <svg viewBox="0 0 120 120" width="128" height="128" style="opacity:$opacity; display:block; margin:auto">
                <rect x="20" y="20" width="80" height="80" fill="#f6f6f9" stroke="#b5b5b5" stroke-width="1"/>
                ${wall("left", 8, 20, 12, 80, data.left)}
                ${wall("right", 100, 20, 12, 80, data.right)}
                ${wall("top", 20, 8, 80, 12, data.top)}
                ${wall("bottom", 20, 100, 80, 12, data.bottom)}
                ${symbol("left", data.left)}
                ${symbol("right", data.right)}
                ${symbol("top", data.top)}
                ${symbol("bottom", data.bottom)}
            </svg>
        """
    }
}
