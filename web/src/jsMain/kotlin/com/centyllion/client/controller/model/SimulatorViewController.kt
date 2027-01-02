package com.centyllion.client.controller.model

import bulma.*
import bulma.Field
import bulma.extension.Slider
import bulma.extension.Switch
import com.centyllion.client.controller.utils.SATURATION_BINS
import com.centyllion.expression.NumericEncoding
import com.centyllion.expression.applyTo
import com.centyllion.client.controller.utils.saturateColor
import com.centyllion.model.Geometry
import com.centyllion.model.CellRect
import com.centyllion.model.GridClipboard
import com.centyllion.model.Measure
import com.centyllion.model.colorToRgb
import com.centyllion.client.controller.utils.withTooltip
import com.centyllion.client.page.BulmaPage
import com.centyllion.client.page.ShowPage
import com.centyllion.model.*
import kotlinx.browser.document
import kotlinx.browser.window
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.Path2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.HTMLSelectElement
import org.w3c.dom.ImageData
import org.w3c.dom.Node
import org.w3c.dom.events.Event
import org.w3c.dom.events.EventTarget
import org.w3c.dom.events.KeyboardEvent
import org.w3c.dom.events.MouseEvent
import org.w3c.dom.events.WheelEvent
import org.w3c.files.Blob
import kotlin.js.Promise
import kotlin.math.*
import kotlin.properties.Delegates.observable
import kotlin.random.Random

/**
 * Top-down 2D view of the simulation environment.
 *
 * The grid is rendered as pixels: one pixel per cell in an offscreen buffer
 * (agents + field overlay), scaled to the display canvas with nearest-neighbour
 * interpolation, then the grid and the tool preview are drawn on top. There is
 * no 3D scene, no lighting and no perspective: an agent always has exactly the
 * colour of its entity.
 *
 * Interactions are the same as before (pen, line, square, spray, eraser, move
 * to pan, zoom with the wheel, fullscreen, thumbnails), plus a rectangle
 * selection (shift + drag) that can be copied, cut, pasted, erased and transformed with the edit
 * toolbar or Ctrl+C / Ctrl+X / Ctrl+V / Ctrl+Delete / Ctrl+R / Ctrl+F / Ctrl+Shift+F. A copy
 * waits for its paste as a preview: it floats under the mouse until a left click anchors it on a
 * cell (a right click detaches it). The "Stencil" button of the edit bar fills the very same
 * clipboard from a pattern — RLE, `.cells`, character matrix or the environment of a `.nbd2`
 * project (see [StencilDialog] and [loadStencil]) — so a stencil is anchored, turned, mirrored
 * and pasted exactly like a copy.
 */
/** Pas de la loupe de la fenêtre de grille (facteur multiplicatif par clic). */
private const val WINDOW_SCALE_STEP = 1.2

/** Facteur minimal de la fenêtre de grille par rapport à la taille maximale. */
private const val WINDOW_SCALE_MIN = 0.2

/** Cible du dessin : les agents (première barre) ou les champs (seconde barre). */
private enum class DrawingMode { None, Agent, Field }

class SimulatorViewController(
    simulator: Simulator, val page: BulmaPage, readOnly: Boolean = true,
    initialSelectedEntity: Entity? = null,
    val onPointerMove: (x: Int, y: Int) -> Unit = { _, _ -> },
    var onUpdate: (ended: Boolean, new: Simulator, SimulatorViewController) -> Unit = { _, _, _ -> }
) : NoContextController<Simulator, BulmaElement>() {

    // simulation content edition
    private var selectedTool: EditTool = EditTool.Pen
    private var selectedSize: ToolSize = ToolSize.Fine

    // ------------------------------------------------------- field drawing line
    /** Mise à jour des contrôles de dessin : faux avant que la barre soit construite. */
    private var fieldControlsReady = false

    /** Mode de la barre de dessin, déduit de la sélection : Agent, Champ ou aucun. */
    private var drawingMode = DrawingMode.None

    /** Exclusion des agents : "" aucun, "*" tous les agents, ou identifiant d'un type. */
    private var fieldExcludeTarget: String = ""

    /** Mode poubelle des agents : "*" tous les agents, ou identifiant d'un type. */
    private var agentClearTarget: String = "*"

    /** Mode poubelle des champs : "*" tous les champs, ou identifiant d'un champ. */
    private var fieldClearTarget: String = "*"

    private var fieldBrushSize = 10
    private var fieldHardness = 0.5
    private var fieldForce = 1.0
    private var fieldPaintEffect = FieldPaintEffect.Replace
    private var agentCustomSizeSelected = false
    private var agentCustomSize = 10

    /**
     * True when the rectangle and circle tools draw a solid shape: the "Fill ?" switch of the
     * drawing bar. Off, both tools draw the border of the shape only, and the border is
     * computed from the solid shape of the core ([rectangleRows], [circleRows]), so the two
     * are the same shape by construction.
     */
    var fillShapes: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            render()
        }

    var selectedEntity: Entity? by observable(initialSelectedEntity) { _, old, new ->
        if (old != new) {
            refreshDrawingFieldSelection()
            render()
        }
    }

    override var data: Simulator by observable(simulator) { _, old, new ->
        if (old != new) {
            // a fresh simulator knows nothing of the widgets: hand it the edition state it
            // mirrors for the state tests (IsToricSelectionOn, IsVisible...)
            pushEditionState()
            onUpdate(true, new, this)
            if (old.model.entities != new.model.entities || old.model.fields != new.model.fields) {
                invalidateColors()
            }
            // the drawing area depends on the grid: a new simulation (other project, other
            // tutorial, other grid size) must recompute it, otherwise the canvas keeps the
            // size of the previous one and the cells are drawn inside a wrong area
            if (old.simulation.width != new.simulation.width || old.simulation.height != new.simulation.height) {
                zoom = 1.0
                invalidateColors()
                layout()
                // the container has not been reflowed yet when the data arrives: measure again
                // once the browser has applied the new sizes
                window.setTimeout({ layout() }, 0)
                window.setTimeout({ layout() }, 120)
            }
            if (fieldControlsReady) refreshFieldSelectors()
            render()
        }
    }

    /** Simulation playback state: only used to keep the cursor style consistent. */
    var running: Boolean = false
        set(value) {
            field = value
            display.style.cursor = when {
                value -> "default"
                selectedTool == EditTool.Move -> "grab"
                else -> "crosshair"
            }
        }

    override var readOnly: Boolean by observable(readOnly) { _, old, new ->
        if (old != new) {
            toolbar.hidden = new
            editToolbar.hidden = new
            if (new) {
                drawStep = -1
                if (selecting) finishSelection(null)
            }
        }
    }

    // ---------------------------------------------------------------- canvases

    /** Display canvas: CSS-sized, painted from the pixel buffer. */
    val simulationCanvas: HtmlWrapper<HTMLCanvasElement> = canvas("cent-simulation").also { wrapper ->
        wrapper.root.style.setProperty("image-rendering", "pixelated")
        wrapper.root.style.cursor = "crosshair"
        wrapper.root.style.setProperty("touch-action", "none")
        wrapper.root.style.setProperty("max-width", "100%")
        wrapper.root.style.display = "block"
        wrapper.root.style.margin = "0 auto"
    }

    private val display: HTMLCanvasElement get() = simulationCanvas.root

    /** Hauteur effective de la grille, en pixels : la zone des courbes s'y aligne. */
    val gridPixelHeight: Int get() = display.clientHeight
    private val displayCtx: CanvasRenderingContext2D?
        get() = display.getContext("2d") as? CanvasRenderingContext2D

    /** One pixel per cell: agents, then the field overlay. */
    private val buffer: HTMLCanvasElement = (document.createElement("canvas") as HTMLCanvasElement)
    private val bufferCtx: CanvasRenderingContext2D?
        get() = buffer.getContext("2d") as? CanvasRenderingContext2D

    private var image: ImageData? = null

    /** Transparent except for the agent cells, overlaid on the rendered fields when requested. */
    private val agentBuffer: HTMLCanvasElement = (document.createElement("canvas") as HTMLCanvasElement)
    private val agentBufferCtx: CanvasRenderingContext2D?
        get() = agentBuffer.getContext("2d") as? CanvasRenderingContext2D
    private var agentImage: ImageData? = null

    private val newPixelView = js("function(img) { return new Uint8Array(img.data.buffer); }")

    /** Text selected in the page (empty when none): the shortcuts then belong to the browser. */
    private val textSelection = js(
        "function() { return window.getSelection ? window.getSelection().toString() : ''; }"
    )

    /** entity id -> packed RGBA (little endian: r, g, b, a in memory order). */
    private var entityColors: IntArray = IntArray(0)

    /** entity id -> CSS colour of the entity, "" when the id is unknown: used by the preview. */
    private var entityColorCss: Array<String> = emptyArray()
    private var entityVisible: BooleanArray = BooleanArray(0)

    /**
     * Propriété encodée dans la saturation des agents (`null` : aucune, chaque agent garde sa
     * couleur pleine). La valeur est normalisée sur l'ensemble des agents qui déclarent la
     * propriété : saturation [SimulationSettings.saturationMin] pour la valeur minimale, 1 pour la
     * maximale.
     */
    var displayProperty: String? = null
        set(value) {
            if (field != value) {
                field = value
                saturationCacheStep = -1
                render()
            }
        }

    /** Géométrie dont les cases-frontières sont superposées (teinte orange), null pour aucune. */
    var displayedGeometry: Geometry? = null
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** Vrai : superposer les cases-frontières de toutes les géométries (même teinte orange). */
    var displayAllGeometries: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** Mesure dont le masque courant est superposé à la grille, null pour aucune. */
    var displayedMeasure: Measure? = null
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** Vrai : superposer les masques courants de toutes les mesures (même teinte bleue). */
    var displayAllMeasureMasks: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /**
     * Encodage appliqué quand la propriété encodée est de type texte : la saturation n'encode
     * qu'un nombre, il faut donc convertir le texte. Défaut : la longueur de la chaîne.
     */
    var displayEncoding: NumericEncoding = NumericEncoding.Length
        set(value) {
            if (field != value) {
                field = value
                saturationCacheStep = -1
                saturationPalette = IntArray(0)
                render()
            }
        }

    /** Affiche à saturation pleine les agents qui ne déclarent pas la propriété encodée. */
    var displayOthers: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /**
     * "Render" mode: each visible field is stretched between its current minimum and maximum
     * and mapped to the selected palette. Weak variations (Turing spots, for instance) become
     * readable instead of staying near the low end of the alpha ramp.
     */
    var renderMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** Palette used by [renderMode]. */
    var renderPalette: FieldPalette = FieldPalette.VIRIDIS
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** In Render mode, draw the agents on top of the normalized fields. */
    var renderAgents: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                render()
            }
        }

    /** Borne basse et haute de la propriété encodée, recalculées à chaque pas. */
    private var saturationMinValue = 0.0
    private var saturationMaxValue = 1.0
    private var saturationCacheStep = -1
    private var saturationCacheProperty: String? = null

    /** Couleurs désaturées, indexées par type d'agent et par palier de 1/32 de la plage. */
    private var saturationPalette: IntArray = IntArray(0)
    private var background: Int = 0xff808080.toInt()

    private var colorsValid = false

    private fun invalidateColors() {
        colorsValid = false
    }

    private fun rgbOf(name: String): Triple<Int, Int, Int>? = colorToRgb(name)

    private fun packed(name: String, default: Triple<Int, Int, Int>): Int {
        val (r, g, b) = rgbOf(name) ?: default
        return (0xff shl 24) or (b shl 16) or (g shl 8) or r
    }

    private fun rebuildColors() {
        val model = data.model
        val maxId = model.entities.maxOfOrNull { it.id } ?: -1
        val colors = IntArray(maxId + 1) { -1 }
        model.entities.forEach { entity ->
            if (entity.id in colors.indices) colors[entity.id] = packed(entity.color, Triple(0, 128, 0))
        }
        entityColors = colors
        // CSS colour of each entity, for the translucent cells of the paste preview: the packed
        // int is not usable directly (its alpha byte makes it negative)
        val css = Array(colors.size) { "" }
        model.entities.forEach { entity -> if (entity.id in css.indices) css[entity.id] = colorHex(entity.color) }
        entityColorCss = css
        val hidden = page.appContext.hiddenEntityIds
        entityVisible = BooleanArray(colors.size) { index ->
            model.entities.any { it.id == index && !it.invisible && index !in hidden }
        }
        background = packed(data.displaySettings.backgroundColor ?: "Grey", Triple(128, 128, 128))
        colorsValid = true
    }

    // ------------------------------------------------------------------ layout

    /** Zoom applied inside the view: 1 = whole grid visible, above = magnified then panned. */
    private var zoom = 1.0

    /**
     * Size factor of the grid window itself (the canvas area), independent of the wheel zoom:
     * 1 = largest fitted window, below = smaller window showing the very same cells, smaller.
     */
    private var windowScale = 1.0

    /** Pixels per cell of the fitted view (zoom 1, window 1): depends on the available box only. */
    private var fitCell = 1.0

    /** Pixels per cell actually painted (fitCell * zoom * windowScale). */
    private var cellScale = 1.0

    /** Offset of the grid inside the canvas, in CSS pixels (0 or negative when panned). */
    private var offsetX = 0.0
    private var offsetY = 0.0

    private fun availableSize(): Pair<Int, Int> {
        val parent = container.root.parentElement as? HTMLElement
        val width = (parent?.offsetWidth ?: (window.innerWidth - 40)).coerceAtLeast(200) - 12
        val height = ((0.80 * window.innerHeight).toInt() - 120).coerceAtLeast(200)
        return width to height
    }

    fun resize() = layout()

    fun resizeToFullscreen() = layout(window.innerWidth - 40, window.innerHeight - 140)

    /** Refits the grid to the window (the former "reset camera"). */
    fun resetCamera() {
        zoom = 1.0
        offsetX = 0.0
        offsetY = 0.0
        layout()
    }

    /**
     * Loupe +/- of the grid window: changes the size of the drawing area only. The wheel zoom
     * and the viewed cells are untouched; the cell scale and the offsets follow the window so
     * the same region stays visible, just smaller or larger. A right click on the loupe calls
     * [shrinkGridWindow], as a dezoom shortcut.
     */
    fun shrinkGridWindow() = changeGridWindow(1.0 / WINDOW_SCALE_STEP)

    fun enlargeGridWindow() = changeGridWindow(WINDOW_SCALE_STEP)

    private fun changeGridWindow(factor: Double) {
        val next = (windowScale * factor).coerceIn(WINDOW_SCALE_MIN, 1.0)
        if (next == windowScale) return
        val ratio = next / windowScale
        windowScale = next
        // same cells stay on screen: offsets and cell scale shrink or grow together
        offsetX *= ratio
        offsetY *= ratio
        layout()
    }

    /** Current window size factor (1 = max), for the controls and the tutorials. */
    val gridWindowScale: Double get() = windowScale

    private var cssWidth = 0.0
    private var cssHeight = 0.0

    private fun layout(
        availableWidth: Int = availableSize().first,
        availableHeight: Int = availableSize().second
    ) {
        val simulation = data.simulation
        val cellsW = simulation.width.coerceAtLeast(1)
        val cellsH = simulation.height.coerceAtLeast(1)
        // the canvas keeps the fitted size: zoom magnifies inside it, so a square grid
        // stays square and never grows beyond the available box
        fitCell = max(0.2, min(availableWidth.toDouble() / cellsW, availableHeight.toDouble() / cellsH))
        cellScale = fitCell * zoom * windowScale
        cssWidth = max(1.0, cellsW * fitCell * windowScale)
        cssHeight = max(1.0, cellsH * fitCell * windowScale)

        display.style.width = "${cssWidth.roundToInt()}px"
        // La hauteur suit la largeur, mais le rapport est celui de la **grille**, pas 1:1 : une
        // grille 100 × 10 s'affiche à plat, avec des cases carrées, au lieu d'être étirée dans un
        // carré. Le pointage des cases suppose des cases carrées : c'est ici que la cohérence
        // entre le dessin, le CSS et la conversion écran → case est établie.
        display.style.height = "auto"
        display.style.setProperty("aspect-ratio", "$cellsW / $cellsH")

        // backing store in device pixels: the canvas is then displayed 1:1, no resampling
        val ratio = window.devicePixelRatio.takeIf { it > 0.0 } ?: 1.0
        display.width = max(1, (cssWidth * ratio).roundToInt())
        display.height = max(1, (cssHeight * ratio).roundToInt())

        if (buffer.width != cellsW || buffer.height != cellsH) {
            buffer.width = cellsW
            buffer.height = cellsH
            image = null
        }
        clampOffset()
        render()
    }

    /** Keeps the magnified grid covering the canvas: no blank band while zoomed in. */
    private fun clampOffset() {
        val simulation = data.simulation
        if (zoom <= 1.0) {
            offsetX = 0.0
            offsetY = 0.0
            return
        }
        // how far the magnified grid overflows the canvas: the offset can slide in [-overflow, 0]
        val overflowX = max(0.0, simulation.width * cellScale - cssWidth)
        val overflowY = max(0.0, simulation.height * cellScale - cssHeight)
        offsetX = offsetX.coerceIn(-overflowX, 0.0)
        offsetY = offsetY.coerceIn(-overflowY, 0.0)
    }

    // ----------------------------------------------------------------- drawing

    /** Builds the pixel buffer: background, agents, then the visible fields. */
    private fun renderBuffer() {
        if (!colorsValid) rebuildColors()

        val simulation = data.simulation
        val cellsW = simulation.width
        val cellsH = simulation.height
        val ctx = bufferCtx ?: return
        var img = image
        if (img == null || img.width != cellsW || img.height != cellsH) {
            img = ctx.createImageData(cellsW.toDouble(), cellsH.toDouble())
            image = img
        }

        // byte view over the ImageData buffer: typed-array writes are far cheaper than per-pixel calls
        val pixels = newPixelView(img) as Uint8Array
        val agents = data.currentAgents
        val count = min(cellsW * cellsH, agents.size)
        val excludeTarget = fieldExcludeTarget
        exclusionMaskCells = if (
            drawingMode == DrawingMode.Field && excludeTarget.isNotEmpty() &&
            activeFields().isNotEmpty()
        ) {
            val cells = ArrayList<Int>()
            for (i in 0 until count) {
                val id = agents[i]
                if (id >= 0 && (excludeTarget == "*" || id.toString() == excludeTarget)) cells.add(i)
            }
            cells.toIntArray()
        } else IntArray(0)

        // encodage d'une propriété dans la saturation : la plage est recalculée à chaque pas
        val encoded = displayProperty
        if (encoded != null) updateSaturationRange(encoded, agents, count)

        // couche transparente des agents, dessinée par-dessus les champs en mode Rendu
        val overlayAgents = renderMode && renderAgents
        val overlayCtx = if (overlayAgents) agentBufferCtx else null
        var overlayPixels: Uint8Array? = null
        if (overlayCtx != null) {
            if (agentBuffer.width != cellsW || agentBuffer.height != cellsH) {
                agentBuffer.width = cellsW
                agentBuffer.height = cellsH
                agentImage = null
            }
            var layerImage = agentImage
            if (layerImage == null || layerImage.width != cellsW || layerImage.height != cellsH) {
                layerImage = overlayCtx.createImageData(cellsW.toDouble(), cellsH.toDouble())
                agentImage = layerImage
            }
            val view = newPixelView(layerImage) as Uint8Array
            for (k in 0 until view.length) view[k] = 0
            overlayPixels = view
        }

        // agents (empty cells take the background colour)
        val overlay = overlayPixels
        for (i in 0 until count) {
            val id = agents[i]
            val visible = id >= 0 && id < entityColors.size && entityVisible[id]
            val chosen = if (visible) encodedColor(i, id, encoded) else null
            val color = chosen ?: background
            val p = i * 4
            pixels[p] = (color and 0xff).toByte()
            pixels[p + 1] = ((color ushr 8) and 0xff).toByte()
            pixels[p + 2] = ((color ushr 16) and 0xff).toByte()
            pixels[p + 3] = 0xff.toByte()
            if (overlay != null && chosen != null) {
                overlay[p] = (chosen and 0xff).toByte()
                overlay[p + 1] = ((chosen ushr 8) and 0xff).toByte()
                overlay[p + 2] = ((chosen ushr 16) and 0xff).toByte()
                overlay[p + 3] = 0xff.toByte()
            }
        }
        if (overlayCtx != null && overlay != null) {
            overlayCtx.putImageData(agentImage!!, 0.0, 0.0)
        }

        // superposition du masque d'une mesure (ou de toutes) : une teinte bleue translucide sur
        // ses capteurs élémentaires — les masques **courants**, ceux que les modificateurs peuvent
        // avoir édités ; toutes les mesures partagent la même teinte, l'union ne la pose qu'une fois
        val maskCells: IntArray? = when {
            displayAllMeasureMasks -> {
                val shown = BooleanArray(count)
                for (measure in data.model.measures) {
                    for (cell in data.sensorMask(measure).cells) if (cell in 0 until count) shown[cell] = true
                }
                IntArray(count) { if (shown[it]) it else -1 }.filter { it >= 0 }.toIntArray()
            }
            displayedMeasure != null -> data.sensorMask(displayedMeasure!!).cells
            else -> null
        }
        if (maskCells != null) {
            for (cell in maskCells) {
                if (cell !in 0 until count) continue
                val p = cell * 4
                val r = (pixels[p].toInt() and 0xff) * 55 / 100 + 50 * 45 / 100
                val g = (pixels[p + 1].toInt() and 0xff) * 55 / 100 + 115 * 45 / 100
                val b = (pixels[p + 2].toInt() and 0xff) * 55 / 100 + 220 * 45 / 100
                pixels[p] = r.toByte()
                pixels[p + 1] = g.toByte()
                pixels[p + 2] = b.toByte()
            }
        }

        // superposition des cases-frontières d'une géométrie (ou de toutes) : teinte orange translucide
        val shownGeometry = displayedGeometry
        if (displayAllGeometries || shownGeometry != null) {
            for (cell in 0 until count) {
                val boundary = if (displayAllGeometries) data.isBoundaryCell(cell)
                else data.isBoundaryCellOf(cell, shownGeometry!!.id)
                if (!boundary) continue
                val p = cell * 4
                pixels[p] = ((pixels[p].toInt() and 0xff) * 55 / 100 + 235 * 45 / 100).toByte()
                pixels[p + 1] = ((pixels[p + 1].toInt() and 0xff) * 55 / 100 + 140 * 45 / 100).toByte()
                pixels[p + 2] = ((pixels[p + 2].toInt() and 0xff) * 55 / 100 + 30 * 45 / 100).toByte()
            }
        }

        ctx.putImageData(img, 0.0, 0.0)
    }

    /**
     * Recalcule la plage (minimum, maximum) de la propriété encodée, une fois par pas : elle
     * porte sur les agents qui déclarent la propriété, pas sur les cellules vides.
     */
    private fun updateSaturationRange(property: String, agents: IntArray, count: Int) {
        val step = data.step
        if (saturationCacheStep == step && saturationCacheProperty == property) return
        var min = Double.MAX_VALUE
        var max = -Double.MAX_VALUE
        for (i in 0 until count) {
            val id = agents[i]
            if (id < 0) continue
            val value = numericProperty(i, id, property) ?: continue
            if (value < min) min = value
            if (value > max) max = value
        }
        saturationMinValue = if (min == Double.MAX_VALUE) 0.0 else min
        saturationMaxValue = if (max == -Double.MAX_VALUE) 1.0 else max
        saturationCacheStep = step
        saturationCacheProperty = property
        saturationPalette = IntArray(0)
    }

    /** Valeur numérique de [property] pour l'agent [entityId] de la case [index], null s'il ne l'a pas. */
    private fun numericProperty(index: Int, entityId: Int, property: String): Double? {
        if (data.model.entityForId(entityId)?.property(property) == null) return null
        return when (val value = data.propertyValue(index, property)) {
            is PropertyValue.Integer -> value.value.toDouble()
            is PropertyValue.Real -> value.value
            // un booléen vaut 0 ou 1 (comme pour la capture, l'export et les mesures) : sans
            // cette branche, choisir une propriété booléenne dans la barre d'affichage rendait
            // null et tous les agents passaient en fond, comme s'ils n'avaient pas la propriété
            is PropertyValue.Bool -> if (value.value) 1.0 else 0.0
            // un vecteur est lu sur sa première composante, comme pour les sommes de mesures
            is PropertyValue.Vector -> value.x
            // propriété de texte : conversion par l'encodage choisi dans la barre d'affichage
            // encodage « texte entier » sur un texte qui n'est pas un nombre : la valeur compte
            // pour 0. Faire disparaître l'agent était pire que de le colorer au minimum : le
            // choix d'un encodage ne doit jamais cacher des agents.
            is PropertyValue.Text -> try {
                displayEncoding.applyTo(value.value)
            } catch (e: Throwable) {
                0.0
            }
            else -> null
        }
    }

    /**
     * Couleur d'un agent, saturée selon la propriété encodée. `null` quand l'agent n'a pas la
     * propriété et que « Display others » est décoché : il n'est alors pas dessiné.
     */
    private fun encodedColor(index: Int, entityId: Int, property: String?): Int? {
        if (property == null) return entityColors[entityId]
        val value = numericProperty(index, entityId, property)
        if (value == null) {
            return if (displayOthers) saturateColor(entityColors[entityId], 1.0) else null
        }
        val range = saturationMaxValue - saturationMinValue
        // un booléen garde son échelle 0/1 même quand toutes les cases ont la même valeur :
        // sinon une bande entièrement FALSE (plage nulle) serait peinte à saturation 1.0,
        // exactement comme une case TRUE, et « tout est vrai » se lirait à tort
        val boolean = data.model.entityForId(entityId)?.property(property)?.type == PropertyType.BOOL
        val ratio = if (boolean) value.coerceIn(0.0, 1.0)
        else if (range <= 0.0) 1.0
        else ((value - saturationMinValue) / range).coerceIn(0.0, 1.0)
        val bins = SATURATION_BINS
        val bin = (ratio * (bins - 1)).toInt().coerceIn(0, bins - 1)
        if (saturationPalette.size != entityColors.size * bins) {
            saturationPalette = IntArray(entityColors.size * bins)
        }
        val slot = entityId * bins + bin
        var color = saturationPalette[slot]
        if (color == 0) {
            val low = data.displaySettings.saturationMin.coerceIn(0.0, 1.0)
            val saturation = low + (1.0 - low) * (bin.toDouble() / (bins - 1))
            color = saturateColor(entityColors[entityId], saturation)
            saturationPalette[slot] = color
        }
        return color
    }

    /** Cases occupées par un agent exclu, masquées dans le rendu des champs. */
    private var exclusionMaskCells: IntArray = IntArray(0)

    private fun backgroundCss(): String {
        val r = background and 0xff
        val g = (background ushr 8) and 0xff
        val b = (background ushr 16) and 0xff
        return "rgb($r, $g, $b)"
    }

    /** One canvas per field, at grid resolution: exact cell alignment (no half-cell shift). */
    private val fieldLayers = HashMap<Int, HTMLCanvasElement>()

    /** RGB look-up tables of the palettes, 256 entries each. */
    private val paletteLuts = HashMap<FieldPalette, IntArray>()

    private fun paletteLut(palette: FieldPalette): IntArray =
        paletteLuts.getOrPut(palette) { IntArray(256) { palette.colorAt(it / 255.0) } }

    /**
     * Builds the layer of one field. In normal mode it is the field colour with the alpha of
     * each value (opacity included). In [renderMode] each field is normalized between its
     * current minimum and maximum and painted with [renderPalette], at the field opacity.
     * Written at half resolution, then upscaled by [paint] with smoothing, so the per-pixel CPU
     * work is divided by four and the blend is done by the compositor.
     */
    private fun fieldLayer(field: com.centyllion.model.Field): HTMLCanvasElement? {
        val values = data.field(field.id)
        if (values.isEmpty()) return null
        val simulation = data.simulation
        val layerWidth = simulation.width
        val layerHeight = simulation.height
        var canvas = fieldLayers[field.id]
        if (canvas == null || canvas.width != layerWidth || canvas.height != layerHeight) {
            canvas = (document.createElement("canvas") as HTMLCanvasElement).apply {
                width = layerWidth
                height = layerHeight
            }
            fieldLayers[field.id] = canvas
        }
        val layerCtx = canvas.getContext("2d") as CanvasRenderingContext2D
        val img = layerCtx.createImageData(layerWidth.toDouble(), layerHeight.toDouble())
        val pixels = newPixelView(img) as Uint8Array
        if (renderMode) {
            var min = Float.POSITIVE_INFINITY
            var max = Float.NEGATIVE_INFINITY
            for (value in values) {
                if (!value.isFinite()) continue
                if (value < min) min = value
                if (value > max) max = value
            }
            if (!min.isFinite() || !max.isFinite()) {
                min = 0f
                max = 1f
            }
            val lut = paletteLut(renderPalette)
            val alpha = (field.opacity.coerceIn(0, 100) * 255) / 100
            if (alpha <= 0) return null
            for (y in 0 until layerHeight) {
                val row = y * simulation.width
                for (x in 0 until layerWidth) {
                    val ratio = normalizeFieldValue(values[row + x], min, max)
                    val bin = (ratio * 255.0).roundToInt().coerceIn(0, 255)
                    val rgb = lut[bin]
                    val p = (y * layerWidth + x) * 4
                    pixels[p] = ((rgb ushr 16) and 0xff).toByte()
                    pixels[p + 1] = ((rgb ushr 8) and 0xff).toByte()
                    pixels[p + 2] = (rgb and 0xff).toByte()
                    pixels[p + 3] = alpha.toByte()
                }
            }
            layerCtx.putImageData(img, 0.0, 0.0)
            return canvas
        }
        val (fr, fg, fb) = rgbOf(field.color) ?: return null
        val lut = opacityLut(field)
        val signed = field.range != com.centyllion.model.FieldRange.UNIT
        var maxAbs = 0f
        if (signed) {
            for (value in values) if (value.isFinite() && kotlin.math.abs(value) > maxAbs) maxAbs = kotlin.math.abs(value)
        }
        for (y in 0 until layerHeight) {
            val row = y * simulation.width
            for (x in 0 until layerWidth) {
                val value = values[row + x]
                val index = if (signed) fieldSignedAlpha(value, maxAbs) else fieldAlpha(value)
                val alpha = lut[index]
                if (alpha <= 0) continue
                val p = (y * layerWidth + x) * 4
                pixels[p] = fr.toByte()
                pixels[p + 1] = fg.toByte()
                pixels[p + 2] = fb.toByte()
                pixels[p + 3] = alpha.toByte()
            }
        }
        layerCtx.putImageData(img, 0.0, 0.0)
        return canvas
    }

    /** Base alpha of a field value, before the field opacity. */
    private val opacityLuts = HashMap<Int, Pair<Int, IntArray>>()

    /**
     * Alpha table of a field: the 256 base alphas scaled by its opacity, so the per-pixel
     * cost stays a single table read. Rebuilt only when the opacity changes.
     */
    private fun opacityLut(field: com.centyllion.model.Field): IntArray {
        val cached = opacityLuts[field.id]
        if (cached != null && cached.first == field.opacity) return cached.second
        val opacity = field.opacity.coerceIn(0, 100)
        val lut = IntArray(256) { (it * opacity) / 100 }
        opacityLuts[field.id] = opacity to lut
        return lut
    }

    /** Opacity of a field value (same mapping as the former 3D alpha texture). */
    private fun fieldAlpha(level: Float): Int = when {
        level <= minFieldLevel -> 0
        level >= 1f -> 200
        level >= 0.1f -> (111 * level + 89f).toInt()
        else -> (-100f / log10(level)).toInt()
    }.coerceIn(0, 255)

    /**
     * Alpha d'un champ signé ou libre : proportionnel à |value|, normalisé par la plus grande
     * valeur absolue courante du champ. Le signe reste lisible dans l'infobulle ; les valeurs
     * nulles sont transparentes.
     */
    private fun fieldSignedAlpha(value: Float, maxAbs: Float): Int =
        if (!value.isFinite() || maxAbs <= minFieldLevel) 0
        else ((kotlin.math.abs(value) / maxAbs * 200f).roundToInt()).coerceIn(0, 200)

    fun render() {
        val ctx = displayCtx ?: return
        if (display.width == 0 || display.height == 0 || cssWidth <= 0.0) return
        renderBuffer()
        paint(
            ctx, display.width / cssWidth, cssWidth, cssHeight,
            cellScale, offsetX, offsetY, aids = true
        )
        display.classList.toggle("is-danger", data.step > 0)
        refreshTooltip()
    }

    /**
     * Paints the grid of the current state into [ctx], the one renderer of the view: the display
     * calls it every frame, and the grid-sized capture calls it into an off-screen canvas.
     *
     * Every drawing is done in the units of the target: [ratio] is the number of device pixels
     * per unit (the backing store ratio of the display, 1 for a canvas measured in pixels),
     * [viewWidth] and [viewHeight] are its size in those units, [cellPx] is the size of a cell
     * there and [offX]/[offY] its origin. The grid is drawn `width * cellPx` units wide: [ratio]
     * must therefore stay the only scale applied, or the picture is magnified by [cellPx].
     *
     * [aids] draws what only helps the editing — the grid lines, the selection rectangle, the
     * paste preview and the brush preview under the mouse. A picture written for the record is
     * painted without them: they belong to the screen, not to the model.
     */
    private fun paint(
        ctx: CanvasRenderingContext2D,
        ratio: Double, viewWidth: Double, viewHeight: Double,
        cellPx: Double, offX: Double, offY: Double, aids: Boolean
    ) {
        ctx.setTransform(ratio, 0.0, 0.0, ratio, 0.0, 0.0)
        ctx.clearRect(0.0, 0.0, viewWidth, viewHeight)
        ctx.imageSmoothingEnabled = false
        val simulation = data.simulation
        ctx.drawImage(buffer, offX, offY, simulation.width * cellPx, simulation.height * cellPx)

        // fields: one layer each, blended by the compositor (no per-pixel CPU blend)
        ctx.imageSmoothingEnabled = true
        data.model.fields.forEach { field ->
            if (field.invisible || page.appContext.hiddenFieldIds.contains(field.id)) return@forEach
            if (field.opacity <= 0) return@forEach
            val layer = fieldLayer(field) ?: return@forEach
            ctx.drawImage(
                layer, offX, offY,
                simulation.width * cellPx, simulation.height * cellPx
            )
        }
        // exclusion par les agents : les cases occupées par un agent exclu masquent les champs
        if (exclusionMaskCells.isNotEmpty()) {
            ctx.save()
            ctx.beginPath()
            val width = simulation.width
            for (index in exclusionMaskCells) {
                if (index !in 0 until simulation.dataSize) continue
                val y = index / width
                val x = index - y * width
                ctx.rect(offX + x * cellPx, offY + y * cellPx, cellPx, cellPx)
            }
            ctx.clip()
            if (renderMode) {
                ctx.fillStyle = backgroundCss()
                ctx.fillRect(offX, offY, simulation.width * cellPx, simulation.height * cellPx)
            } else {
                ctx.imageSmoothingEnabled = false
                ctx.drawImage(buffer, offX, offY, simulation.width * cellPx, simulation.height * cellPx)
            }
            ctx.restore()
        }
        ctx.imageSmoothingEnabled = false
        if (renderMode && renderAgents) {
            ctx.drawImage(
                agentBuffer, offX, offY,
                simulation.width * cellPx, simulation.height * cellPx
            )
        }
        if (!aids) return

        drawGrid(ctx, cellPx, offX, offY, viewWidth, viewHeight)
        drawSelection(ctx)
        drawPastePreview(ctx)
        drawPointer(ctx)
    }

    private var gridPath: Path2D? = null
    private var gridKey: String = ""

    private fun drawGrid(
        ctx: CanvasRenderingContext2D,
        cellPx: Double, offX: Double, offY: Double,
        viewWidth: Double, viewHeight: Double
    ) {
        val simulation = data.simulation
        if (!data.displaySettings.showGrid) return
        if (cellPx < 4.0) return

        // only the cells currently visible are stroked: a zoomed grid can be far larger
        val left = max(0.0, offX)
        val top = max(0.0, offY)
        val right = min(viewWidth, offX + simulation.width * cellPx)
        val bottom = min(viewHeight, offY + simulation.height * cellPx)
        val firstX = max(1, ceil((left - offX) / cellPx).toInt())
        val lastX = min(simulation.width - 1, floor((right - offX) / cellPx).toInt())
        val firstY = max(1, ceil((top - offY) / cellPx).toInt())
        val lastY = min(simulation.height - 1, floor((bottom - offY) / cellPx).toInt())

        // the path only changes when the view changes (zoom, pan, size), not every frame
        val key = "$firstX:$lastX:$firstY:$lastY:$cellPx:$offX:$offY:$left:$top:$right:$bottom"
        if (key != gridKey || gridPath == null) {
            val path = Path2D()
            for (x in firstX..lastX) {
                val px = offX + x * cellPx
                path.moveTo(px, top)
                path.lineTo(px, bottom)
            }
            for (y in firstY..lastY) {
                val py = offY + y * cellPx
                path.moveTo(left, py)
                path.lineTo(right, py)
            }
            gridPath = path
            gridKey = key
        }

        ctx.save()
        ctx.strokeStyle = "rgba(255, 255, 255, 0.22)"
        ctx.lineWidth = 1.0
        ctx.stroke(gridPath!!)
        ctx.restore()
    }

    /** Brush preview under the mouse: the cells that a click would fill. */
    private fun drawPointer(ctx: CanvasRenderingContext2D) {
        if (hoverX < 0 || hoverY < 0) return
        val simulation = data.simulation
        val cellPx = cellScale
        if (drawingMode == DrawingMode.Field && activeFields().isNotEmpty()) {
            val color = activeFields().firstOrNull()?.color?.let { colorHex(it) } ?: "#d24193"
            if (drawStep >= 0 && selectedTool in listOf(EditTool.Square, EditTool.Circle, EditTool.Line)) {
                ctx.save()
                ctx.strokeStyle = color
                ctx.lineWidth = if (selectedTool == EditTool.Line) max(1.0, fieldBrushSize * cellPx) else 2.0
                val sx = offsetX + (simulationSourceX + 0.5) * cellPx
                val sy = offsetY + (simulationSourceY + 0.5) * cellPx
                val tx = offsetX + (simulationX + 0.5) * cellPx
                val ty = offsetY + (simulationY + 0.5) * cellPx
                when (selectedTool) {
                    EditTool.Square -> {
                        val x1 = min(simulationSourceX, simulationX)
                        val y1 = min(simulationSourceY, simulationY)
                        val x2 = max(simulationSourceX, simulationX)
                        val y2 = max(simulationSourceY, simulationY)
                        ctx.strokeRect(
                            offsetX + x1 * cellPx, offsetY + y1 * cellPx,
                            (x2 - x1 + 1) * cellPx, (y2 - y1 + 1) * cellPx
                        )
                    }
                    EditTool.Circle -> {
                        val dx = simulationX - simulationSourceX
                        val dy = simulationY - simulationSourceY
                        val radius = sqrt((dx * dx + dy * dy).toDouble()).roundToInt()
                        ctx.beginPath()
                        ctx.ellipse(sx, sy, (radius + 0.5) * cellPx, (radius + 0.5) * cellPx, 0.0, 0.0, 2 * PI)
                        ctx.stroke()
                    }
                    else -> {
                        ctx.beginPath()
                        ctx.moveTo(sx, sy)
                        ctx.lineTo(tx, ty)
                        ctx.stroke()
                    }
                }
                ctx.restore()
                return
            }
            if (selectedTool == EditTool.Pen || selectedTool == EditTool.Eraser) {
                val radius = (fieldBrushSize.coerceAtLeast(1) / 2.0) * cellPx
                ctx.save()
                ctx.globalAlpha = 0.3
                ctx.fillStyle = if (selectedTool == EditTool.Eraser) "rgba(0, 0, 0, 0.9)" else color
                ctx.beginPath()
                ctx.ellipse(
                    offsetX + (hoverX + 0.5) * cellPx, offsetY + (hoverY + 0.5) * cellPx,
                    max(cellPx * 0.5, radius), max(cellPx * 0.5, radius), 0.0, 0.0, 2 * PI
                )
                ctx.fill()
                ctx.restore()
                return
            }
            return
        }
        val size = toolSize(selectedTool)
        val half = (size / 2).coerceAtLeast(1)

        ctx.save()
        ctx.globalAlpha = when (selectedTool) {
            EditTool.Eraser -> 0.35
            EditTool.Spray -> 0.4
            else -> 0.55
        }
        ctx.fillStyle = when (selectedTool) {
            EditTool.Eraser -> "rgba(0, 0, 0, 0.9)"
            else -> selectedEntity?.color?.let { colorHex(it) } ?: "#338033"
        }
        if (half <= 1) {
            ctx.fillRect(offsetX + hoverX * cellPx, offsetY + hoverY * cellPx, cellPx, cellPx)
        } else {
            ctx.beginPath()
            ctx.ellipse(
                offsetX + (hoverX + 0.5) * cellPx, offsetY + (hoverY + 0.5) * cellPx,
                half * cellPx, half * cellPx, 0.0, 0.0, 2 * PI
            )
            ctx.fill()
        }
        ctx.restore()
    }

    private fun colorHex(name: String): String {
        val (r, g, b) = rgbOf(name) ?: Triple(51, 128, 51)
        return "rgb($r, $g, $b)"
    }

    // -------------------------------------------------------------- interaction

    private var hoverX = -1
    private var hoverY = -1
    private var simulationX = -1
    private var simulationY = -1
    private var simulationSourceX = -1
    private var simulationSourceY = -1
    private var drawStep = -1
    private var panning = false
    private var panX = 0.0
    private var panY = 0.0

    /** Cell under a mouse event, or null outside the grid. */
    private fun cellAt(evt: MouseEvent): Pair<Int, Int>? {
        val rect = display.getBoundingClientRect()
        if (rect.width <= 0.0 || rect.height <= 0.0) return null
        // Le dessin se fait dans l'espace cssWidth x cssHeight, mais le navigateur peut afficher
        // le canvas plus petit que cette taille (largeur maximale du conteneur, zoom de page,
        // écran haute densité). Comparer directement des pixels écran à cet espace décalait la
        // case pointée de plusieurs cellules : on ramène d'abord le point dans l'espace du dessin.
        val unitX = (evt.clientX - rect.left - display.clientLeft) * cssWidth / rect.width
        val unitY = (evt.clientY - rect.top - display.clientTop) * cssHeight / rect.height
        val x = floor((unitX - offsetX) / cellScale).toInt()
        val y = floor((unitY - offsetY) / cellScale).toInt()
        return if (data.simulation.positionInside(x, y)) x to y else null
    }

    private fun panBy(evt: MouseEvent) {
        offsetX += evt.clientX - panX
        offsetY += evt.clientY - panY
        panX = evt.clientX.toDouble()
        panY = evt.clientY.toDouble()
        clampOffset()
        render()
    }

    private fun installListeners() {
        display.addEventListener("pointerdown", { event ->
            val evt = event as MouseEvent
            evt.preventDefault()
            if (readOnly) {
                // aperçu verrouillé : seul le déplacement de la vue reste possible
                if (selectedTool == EditTool.Move) {
                    panning = true
                    panX = evt.clientX.toDouble()
                    panY = evt.clientY.toDouble()
                    display.style.cursor = "grabbing"
                }
                return@addEventListener
            }
            // Shift + left button: rectangle selection, never a drawing action
            if (evt.shiftKey && evt.button.toInt() == 0) {
                beginSelection(evt)
            } else if (previewActive() && evt.button.toInt() == 0) {
                // a left click while a copy waits for its paste anchors it on the cell under
                // the pointer (the place a paste will land) instead of drawing on the grid;
                // Escape gives the click back to the drawing tools
                anchorAt(evt)
            } else if (selectedTool == EditTool.Move) {
                panning = true
                panX = evt.clientX.toDouble()
                panY = evt.clientY.toDouble()
                display.style.cursor = "grabbing"
            } else if (drawingMode == DrawingMode.Field && selectedTool == EditTool.Fill &&
                activeFields().isNotEmpty()
            ) {
                cellAt(evt)?.let { (x, y) -> fillFieldAt(x, y) }
            } else {
                cellAt(evt)?.let { (x, y) ->
                    drawStep = 0
                    simulationX = x
                    simulationY = y
                    simulationSourceX = x
                    simulationSourceY = y
                    drawOnSimulation()
                    drawStep += 1
                }
            }
        })

        display.addEventListener("pointermove", { event ->
            val evt = event as MouseEvent
            if (selecting) {
                dragSelection(evt)
                return@addEventListener
            }
            if (panning) {
                tooltipCell = null
                hideTooltip()
                panBy(evt)
                return@addEventListener
            }
            val cell = cellAt(evt)
            updateTooltip(evt, cell)
            if (cell == null) {
                hoverX = -1
                hoverY = -1
                drawStep = -1
                onPointerMove(-1, -1)
                render()
            } else {
                hoverX = cell.first
                hoverY = cell.second
                onPointerMove(hoverX, hoverY)
                if (selectedTool != EditTool.Move && drawStep > 0) {
                    simulationX = hoverX
                    simulationY = hoverY
                    drawOnSimulation()
                    drawStep += 1
                } else {
                    render()
                }
            }
        })

        display.addEventListener("pointerup", { event ->
            val evt = event as MouseEvent
            if (readOnly) {
                if (panning) {
                    panning = false
                    display.style.cursor = "crosshair"
                }
                evt.preventDefault()
                return@addEventListener
            }
            if (selecting) {
                finishSelection(evt)
            } else if (panning) {
                panning = false
                display.style.cursor = "crosshair"
            } else if (drawStep >= 0) {
                // line and square tools are applied on release
                drawStep = -1
                drawOnSimulation()
                simulationSourceX = -1
                simulationSourceY = -1
                simulationX = -1
                simulationY = -1
                render()
            }
            evt.preventDefault()
        })

        display.addEventListener("pointerleave", {
            hoverX = -1
            hoverY = -1
            drawStep = -1
            tooltipCell = null
            hideTooltip()
            render()
        })

        display.addEventListener("wheel", { event ->
            val evt = event as WheelEvent
            evt.preventDefault()
            val factor = if (evt.deltaY < 0) 1.2 else 1.0 / 1.2
            val newZoom = (zoom * factor).coerceIn(1.0, 24.0)
            if (newZoom == zoom) return@addEventListener
            // the cell under the pointer stays under the pointer
            val rect = display.getBoundingClientRect()
            val mouseX = evt.clientX - rect.left
            val mouseY = evt.clientY - rect.top
            val anchorX = (mouseX - offsetX) / cellScale
            val anchorY = (mouseY - offsetY) / cellScale
            zoom = newZoom
            cellScale = fitCell * zoom * windowScale
            offsetX = mouseX - anchorX * cellScale
            offsetY = mouseY - anchorY * cellScale
            clampOffset()
            render()
        })

        // right click on the canvas detaches the anchored copy (the preview floats again);
        // otherwise, inside the selection, it drops the selection. The canvas has no native menu.
        display.addEventListener("contextmenu", { event ->
            val evt = event as MouseEvent
            if (!detachAnchor()) {
                val rect = selection
                if (rect != null) {
                    cellAt(evt)?.let { (x, y) -> if (rect.contains(x, y)) clearSelection() }
                }
            }
            evt.preventDefault()
        })
    }

    fun writeEntity(i: Int, j: Int, id: Int) = data.simulation.toIndex(i, j).let { index ->
        if (data.idAtIndex(index) < 0) data.setIdAtIndex(index, id)
    }

    /**
     * Cells of the brush, a disc of the size of the selected tool: the disc of the core
     * ([circleRows], solid), clipped to the grid.
     */
    /** Taille effective de l'outil d'agent : préréglage Fin/Petit/Moyen/Grand ou taille personnalisée. */
    private fun toolSize(tool: EditTool): Int =
        if (agentCustomSizeSelected) agentCustomSize else tool.actualSize(selectedSize)

    fun circle(x: Int, y: Int, block: (i: Int, j: Int) -> Unit) {
        val radius = (toolSize(selectedTool) / 2).coerceAtLeast(0)
        circleRows(x, y, radius).forEachCell(data.simulation.width, data.simulation.height, block)
    }

    fun line(sourceX: Int, sourceY: Int, x: Int, y: Int, block: (i: Int, j: Int) -> Unit) {
        // Bresenham complet, extrémités incluses et pente exacte dans les huit octants.
        var x0 = sourceX
        var y0 = sourceY
        val dx = abs(x - sourceX)
        val dy = -abs(y - sourceY)
        val sx = if (sourceX < x) 1 else -1
        val sy = if (sourceY < y) 1 else -1
        var err = dx + dy
        while (true) {
            block(x0, y0)
            if (x0 == x && y0 == y) break
            val e2 = 2 * err
            if (e2 >= dy) {
                err += dy
                x0 += sx
            }
            if (e2 <= dx) {
                err += dx
                y0 += sy
            }
        }
    }

    /**
     * Calls [block] with every cell of these shape runs that lands in the grid.
     *
     * The runs come from the core ([rectangleRows], [circleRows]): the drawing tools and the
     * shape meta-actions therefore draw the very same rectangle and disc. A cell that
     * overflows the grid is folded on the opposite side when the "Toric ?" switch is on
     * ([toricPaste]) and dropped otherwise, like a paste.
     */
    private fun forEachShapeCell(rows: List<CellRow>, block: (i: Int, j: Int) -> Unit) {
        val simulation = data.simulation
        for (run in rows) {
            val y = if (toricPaste) wrapCoordinate(run.row, simulation.height) else run.row
            if (y < 0 || y >= simulation.height) continue
            for (column in run.from..run.to) {
                val x = if (toricPaste) wrapCoordinate(column, simulation.width) else column
                if (x < 0 || x >= simulation.width) continue
                block(x, y)
            }
        }
    }

    /** Rectangle tool: the solid rectangle, or its border when "Fill ?" is off. */
    fun square(sourceX: Int, sourceY: Int, x: Int, y: Int, block: (i: Int, j: Int) -> Unit) {
        forEachShapeCell(rectangleRows(sourceX, sourceY, x, y, fillShapes), block)
    }

    /**
     * Circle tool: the radius is the distance between the press cell and the pointer, so the
     * shape follows the drag (a click without a drag draws the single cell of radius 0).
     */
    fun circleShape(sourceX: Int, sourceY: Int, x: Int, y: Int, block: (i: Int, j: Int) -> Unit) {
        val dx = x - sourceX
        val dy = y - sourceY
        val radius = sqrt((dx * dx + dy * dy).toDouble()).roundToInt()
        forEachShapeCell(circleRows(sourceX, sourceY, radius, fillShapes), block)
    }

    /** Vrai quand la case est occupée par un agent exclu de la peinture des champs. */
    private fun fieldExclusionBlocks(index: Int): Boolean {
        val agentId = data.idAtIndex(index)
        if (agentId < 0) return false
        val target = fieldExcludeTarget
        return target == "*" || target == agentId.toString()
    }

    /** Poids maximal par case d'une passe : évite de peindre deux fois la même case d'un geste. */
    private fun putMaxWeight(weights: MutableMap<Int, Double>, index: Int, weight: Double) {
        if (weight <= 0.0) return
        if (weight > (weights[index] ?: 0.0)) weights[index] = weight
    }

    /** Estampille la brosse ronde (taille, dureté) autour de `(cx, cy)`. */
    private fun addRoundFieldStamp(weights: MutableMap<Int, Double>, cx: Int, cy: Int) {
        val sim = data.simulation
        val size = fieldBrushSize.coerceAtLeast(1)
        val r = size / 2
        for (dy in -r..r) {
            for (dx in -r..r) {
                val x = cx + dx
                val y = cy + dy
                if (x < 0 || y < 0 || x >= sim.width || y >= sim.height) continue
                val weight = fieldBrushWeight(FieldBrushShape.Round, dx, dy, size, fieldHardness)
                if (weight > 0.0) putMaxWeight(weights, sim.toIndex(x, y), weight)
            }
        }
    }

    /** Ligne de champ : cellules Bresenham de la ligne, chacune tamponnée par la brosse ronde. */
    private fun addFieldLineWeights(
        weights: MutableMap<Int, Double>, sourceX: Int, sourceY: Int, x: Int, y: Int
    ) {
        line(sourceX, sourceY, x, y) { i, j -> addRoundFieldStamp(weights, i, j) }
    }

    /** Rectangle de champ : intérieur avec dégradé de dureté, ou contour quand « Fill ? » est éteint. */
    private fun addFieldRectangleWeights(
        weights: MutableMap<Int, Double>, sourceX: Int, sourceY: Int, x: Int, y: Int
    ) {
        val sim = data.simulation
        val x1 = min(sourceX, x).coerceIn(0, sim.width - 1)
        val x2 = max(sourceX, x).coerceIn(0, sim.width - 1)
        val y1 = min(sourceY, y).coerceIn(0, sim.height - 1)
        val y2 = max(sourceY, y).coerceIn(0, sim.height - 1)
        val cx = (x1 + x2) / 2.0
        val cy = (y1 + y2) / 2.0
        val halfW = max(1.0, (x2 - x1) / 2.0)
        val halfH = max(1.0, (y2 - y1) / 2.0)
        for (j in y1..y2) {
            for (i in x1..x2) {
                val border = i == x1 || i == x2 || j == y1 || j == y2
                if (!fillShapes && !border) continue
                val weight = if (fillShapes) {
                    val d = max(abs((i - cx) / halfW), abs((j - cy) / halfH))
                    fieldFalloffWeight(d, fieldHardness)
                } else 1.0
                if (weight > 0.0) putMaxWeight(weights, sim.toIndex(i, j), weight)
            }
        }
    }

    /** Disque de champ : intérieur avec dégradé radial, ou contour quand « Fill ? » est éteint. */
    private fun addFieldDiscWeights(
        weights: MutableMap<Int, Double>, sourceX: Int, sourceY: Int, x: Int, y: Int
    ) {
        val sim = data.simulation
        val dx = x - sourceX
        val dy = y - sourceY
        val radius = sqrt((dx * dx + dy * dy).toDouble()).roundToInt()
        circleRows(sourceX, sourceY, radius, fillShapes).forEachCell(sim.width, sim.height) { i, j ->
            val weight = if (fillShapes && radius > 0) {
                val d = sqrt(
                    ((i - sourceX) * (i - sourceX) + (j - sourceY) * (j - sourceY)).toDouble()
                ) / radius
                fieldFalloffWeight(d, fieldHardness)
            } else 1.0
            if (weight > 0.0) putMaxWeight(weights, sim.toIndex(i, j), weight)
        }
    }

    /** Applique les poids d'une passe à tous les champs ciblés. */
    private fun applyFieldWeights(
        fields: List<com.centyllion.model.Field>, weights: Map<Int, Double>, erasing: Boolean
    ) {
        val initial = data.step == 0
        val epsilon = data.simulation.settings.fieldEpsilon.toFloat().let {
            if (it.isFinite() && it > 0f) it else com.centyllion.model.minField
        }
        for (field in fields) {
            val array = data.field(field.id)
            if (array.isEmpty()) continue
            for ((index, weight) in weights) {
                if (index !in array.indices) continue
                if (fieldExclusionBlocks(index)) continue
                val current = if (initial) data.initialFieldBaseValue(field.id, index) else array[index]
                val value = paintedFieldValue(
                    current, fieldForce, weight, fieldPaintEffect, erasing,
                    baseValue = field.baseValue(),
                    project = { field.project(it, epsilon) },
                )
                if (initial) data.setInitialFieldValue(field.id, index, value)
                else data.setCurrentFieldValue(field.id, index, value)
            }
        }
        if (initial) onUpdate(true, data, this)
        render()
    }

    /** Outils de forme et brosse du mode Champ. */
    private fun drawFieldOnSimulation(fields: List<com.centyllion.model.Field>) {
        if (selectedTool == EditTool.Fill) return
        val weights = mutableMapOf<Int, Double>()
        val sim = data.simulation
        when (selectedTool) {
            EditTool.Pen, EditTool.Eraser -> if (drawStep >= 0) {
                addRoundFieldStamp(weights, simulationX, simulationY)
            }
            EditTool.Line -> if (drawStep == -1) {
                addFieldLineWeights(
                    weights, simulationSourceX, simulationSourceY, simulationX, simulationY
                )
            }
            EditTool.Square -> if (drawStep == -1) {
                addFieldRectangleWeights(
                    weights, simulationSourceX, simulationSourceY, simulationX, simulationY
                )
            }
            EditTool.Circle -> if (drawStep == -1) {
                addFieldDiscWeights(
                    weights, simulationSourceX, simulationSourceY, simulationX, simulationY
                )
            }
            else -> {}
        }
        if (weights.isNotEmpty()) {
            applyFieldWeights(fields, weights, selectedTool == EditTool.Eraser)
        } else if (drawStep >= 0) {
            // glissement d'une forme : redessine le cadre, le cercle ou la ligne de prévisualisation
            render()
        } else if (data.step == 0 && drawStep == -1) {
            // fin d'un trait libre (pinceau, gomme) : publie le raster initial dans le modèle
            onUpdate(true, data, this)
        }
    }

    /** Remplit les champs ciblés depuis `(x, y)`, avec les agents exclus comme murs. */
    private fun fillFieldAt(x: Int, y: Int) {
        val fields = activeFields()
        if (fields.isEmpty()) return
        val sim = data.simulation
        if (x < 0 || y < 0 || x >= sim.width || y >= sim.height) return
        val cells = floodFillCells(sim.width, sim.height, sim.toIndex(x, y)) { index ->
            fieldExclusionBlocks(index)
        }
        if (cells.isEmpty()) return
        val weights = LinkedHashMap<Int, Double>()
        for (index in cells) weights[index] = 1.0
        applyFieldWeights(fields, weights, false)
    }

    /** Poubelle des champs : vide la cible (tous les champs ou un champ) selon le pas courant. */
    private fun clearSelectedFields() {
        val target = fieldClearTarget
        val fields = if (target == "*" || target.isEmpty()) data.model.fields
        else data.model.fields.filter { it.id.toString() == target }
        if (fields.isEmpty()) return
        if (data.step == 0) {
            fields.forEach { data.clearInitialField(it.id) }
            onUpdate(true, data, this)
        } else {
            fields.forEach { data.clearCurrentField(it.id) }
        }
        render()
    }

    fun drawOnSimulation() {
        if (readOnly) return
        if (drawingMode == DrawingMode.Field) {
            val fields = activeFields()
            if (fields.isNotEmpty()) drawFieldOnSimulation(fields)
            return
        }
        when (selectedTool) {
            EditTool.Pen -> if (drawStep >= 0) {
                selectedEntity?.id?.let { id -> circle(simulationX, simulationY) { i, j -> writeEntity(i, j, id) } }
            }

            EditTool.Line -> selectedEntity?.id?.let { id ->
                if (drawStep == -1) {
                    line(simulationSourceX, simulationSourceY, simulationX, simulationY) { i, j -> writeEntity(i, j, id) }
                }
            }

            EditTool.Square -> selectedEntity?.id?.let { id ->
                if (drawStep == -1) {
                    square(simulationSourceX, simulationSourceY, simulationX, simulationY) { i, j -> writeEntity(i, j, id) }
                }
            }

            EditTool.Circle -> selectedEntity?.id?.let { id ->
                if (drawStep == -1) {
                    circleShape(simulationSourceX, simulationSourceY, simulationX, simulationY) { i, j ->
                        writeEntity(i, j, id)
                    }
                }
            }

            EditTool.Spray -> if (drawStep >= 0) {
                selectedEntity?.id?.let { id ->
                    val sprayDensity = 0.005
                    circle(simulationX, simulationY) { i, j ->
                        if (Random.nextDouble() < sprayDensity) writeEntity(i, j, id)
                    }
                }
            }

            EditTool.Eraser -> circle(simulationX, simulationY) { i, j ->
                data.resetIdAtIndex(data.simulation.toIndex(i, j))
            }

            EditTool.Move -> {}
            EditTool.Fill -> {}
        }

        onUpdate(drawStep == -1, data, this)
        render()
    }

    // ---------------------------------------------------- selection & clipboard

    /**
     * Frozen selection, null when nothing is selected. Survives the simulation steps.
     *
     * La sélection est publiée dans le simulateur (`scriptSelection`) : c'est celle que lisent
     * les modificateurs, et celle que le noyau change quand une commande de grille s'exécute.
     */
    private var selection: CellRect? = null
        set(value) {
            field = value
            data.scriptSelection = value
        }

    /** True while Shift + left button drags a new rectangle. */
    private var selecting = false
    private var selectAnchorX = 0
    private var selectAnchorY = 0
    private var selectCurrentX = 0
    private var selectCurrentY = 0

    /** Last extraction: a visible entity id per cell, or -1 for an empty (or masked) cell. */
    private var clipboard: IntArray? = null
    private var clipboardWidth = 0
    private var clipboardHeight = 0

    /**
     * False while the extraction still waits for its paste: only then the preview floats under
     * the mouse. A successful paste sets it, so the frame never lingers over the grid; the
     * clipboard itself is kept, so a second Ctrl+V still pastes, but without any preview.
     * A new copy or cut resets it.
     */
    private var clipboardPasted = false

    /**
     * Cell where the pending copy is anchored, null while it floats under the mouse.
     *
     * The floating preview follows the pointer; a left click on the canvas anchors it to the
     * cell under the pointer, so the copy stops moving and the frame marks the exact place a
     * paste will write to. A right click on the canvas detaches it (it floats again) and a new
     * copy, a cut, an erase, a paste or [clearSelection] drops it.
     */
    private var anchor: Pair<Int, Int>? = null

    /** True while a copy or a cut waits for its paste: the preview is then shown. */
    private fun previewActive(): Boolean = clipboard != null && !clipboardPasted && !readOnly

    // ------------------------------------------------- lecture de l'état (tutoriels)

    /** Vrai quand une sélection rectangulaire est figée sur la grille. */
    val hasSelection: Boolean get() = selection != null

    /** Vrai quand le presse-papiers de grille contient une extraction. */
    val hasClipboard: Boolean get() = clipboard != null

    /** Vrai quand l'extraction est ancrée en attente de collage. */
    val isAnchored: Boolean get() = anchor != null

    /** Vrai quand l'aperçu flotte sous le pointeur (extraction non collée, non ancrée). */
    val previewFloating: Boolean get() = previewActive() && anchor == null

    /** Vrai quand le dernier collage a consommé l'aperçu (Ctrl+V ou bouton Coller). */
    val wasPasted: Boolean get() = clipboardPasted

    /** Vrai quand la fenêtre Stencil est ouverte (lu par le tutoriel Stencil). */
    val stencilDialogOpen: Boolean get() = stencilDialog.isOpen

    /** Vrai quand la grille courante porte au moins un agent. */
    val hasAgentsOnGrid: Boolean get() = (0 until data.simulation.dataSize).any { data.idAtIndex(it) >= 0 }

    /** Compteurs d'opérations réussies : les tutoriels en prennent une base dans prepare(). */
    var copyCount: Int = 0
        private set
    var cutCount: Int = 0
        private set
    var rotateCount: Int = 0
        private set
    var flipCount: Int = 0
        private set
    var pasteCount: Int = 0
        private set
    var eraseCount: Int = 0
        private set
    var stencilLoadCount: Int = 0
        private set

    /** Anchors the pending copy on the cell under the mouse: the preview stops following it. */
    private fun anchorAt(evt: MouseEvent): Boolean {
        val cell = cellAt(evt) ?: return false
        anchor = cell
        hoverX = cell.first
        hoverY = cell.second
        render()
        return true
    }

    /** Detaches the anchored copy: the preview follows the mouse again. */
    private fun detachAnchor(): Boolean {
        if (anchor == null) return false
        anchor = null
        render()
        return true
    }

    /**
     * Drops the pending preview and its anchor (Escape) without touching the clipboard, so the
     * drawing tools get the left click back: a copy that waits for its paste always anchors on
     * a click, hence this way out.
     */
    private fun dismissPreview(): Boolean {
        if (!previewActive() && anchor == null) return false
        clipboardPasted = true
        anchor = null
        render()
        return true
    }

    /** True when the "Écraser" switch is active: a paste then replaces the visible agents. */
    var overwriteOnPaste: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            // the core mirrors this switch for its state tests (IsOverwritingOn)
            data.overwritingOn = value
            refreshEditButtons()
        }

    /**
     * True when the "Torique ?" switch is active: a paste that overflows the grid continues on
     * the opposite side (coordinates wrapped modulo the width and the height, like the edges
     * of the simulation) instead of losing the cells that fall outside.
     *
     * It applies to the manual paste and to the `Paste`/`PasteAndFlush` meta-actions, which
     * both go through [pasteAt].
     */
    var toricPaste: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            // the core mirrors this switch for its state tests (IsToricSelectionOn)
            data.toricSelectionOn = value
            // the preview of the extraction shows the wrapped cells: repaint it
            render()
        }

    private fun ensureColors() {
        if (!colorsValid) rebuildColors()
    }

    /**
     * Copies the edition state owned by the view into the simulator: the two switches and the
     * hidden entity ids. The core needs it for the state tests of a modifier condition
     * (IsToricSelectionOn, IsOverwritingOn, IsVisible), which is why the mirror is refreshed at
     * start-up, on every widget change and after each applied grid command.
     */
    private fun pushEditionState() {
        data.toricSelectionOn = toricPaste
        data.overwritingOn = overwriteOnPaste
        data.hiddenEntities = page.appContext.hiddenEntityIds.toSet()
    }

    /**
     * Applies the state a grid command asked for to the matching widget, so the toolbar shows
     * what the simulation just did (an AllowToricSelection/AllowOverwriting is not a silent
     * internal flag). The switch setter pushes the value back into the simulator.
     */
    private fun setToricSwitch(enabled: Boolean) {
        toricSwitch.checked = enabled
        toricPaste = enabled
    }

    private fun setOverwriteSwitch(enabled: Boolean) {
        overwriteSwitch.checked = enabled
        overwriteOnPaste = enabled
    }

    /** Id of the agent at [index] when it is visible in the view, -1 otherwise. */
    private fun visibleIdAt(index: Int): Int {
        ensureColors()
        val agents = data.currentAgents
        if (index < 0 || index >= agents.size) return -1
        val id = agents[index]
        return if (id >= 0 && id < entityVisible.size && entityVisible[id]) id else -1
    }

    /** Rectangle spanned by two cells, both included. */
    private fun rectOf(ax: Int, ay: Int, bx: Int, by: Int): CellRect {
        val left = min(ax, bx)
        val top = min(ay, by)
        return CellRect(left, top, abs(ax - bx) + 1, abs(ay - by) + 1)
    }

    /** Cell under a mouse event, clamped to the grid (a drag can leave the canvas). */
    private fun clampedCellAt(evt: MouseEvent): Pair<Int, Int>? {
        val rect = display.getBoundingClientRect()
        if (rect.width <= 0.0 || rect.height <= 0.0 || cellScale <= 0.0) return null
        val simulation = data.simulation
        // same mapping as cellAt: pixel -> cell, rounded down, offset and scale included
        val column = floor((evt.clientX - rect.left - offsetX) / cellScale).toInt()
        val row = floor((evt.clientY - rect.top - offsetY) / cellScale).toInt()
        return column.coerceIn(0, simulation.width - 1) to row.coerceIn(0, simulation.height - 1)
    }

    private fun beginSelection(evt: MouseEvent) {
        val cell = clampedCellAt(evt) ?: return
        selecting = true
        selectAnchorX = cell.first
        selectAnchorY = cell.second
        selectCurrentX = cell.first
        selectCurrentY = cell.second
        hoverX = cell.first
        hoverY = cell.second
        tooltipCell = null
        hideTooltip()
        render()
    }

    private fun dragSelection(evt: MouseEvent) {
        val cell = clampedCellAt(evt) ?: return
        selectCurrentX = cell.first
        selectCurrentY = cell.second
        hoverX = cell.first
        hoverY = cell.second
        render()
    }

    /** Freezes the dragged rectangle: only an explicit action can change the selection. */
    private fun finishSelection(evt: MouseEvent?) {
        if (!selecting) return
        selecting = false
        if (evt != null) {
            clampedCellAt(evt)?.let { cell ->
                selectCurrentX = cell.first
                selectCurrentY = cell.second
            }
        }
        selection = rectOf(selectAnchorX, selectAnchorY, selectCurrentX, selectCurrentY)
        refreshEditButtons()
        render()
    }

    /**
     * Forgets the copied or cut selection: nothing is left to paste. The clipboard is only a
     * memory, so the selection rectangle stays where it is; the grid commands that end an
     * operation drop it in addition (see [GridCommand.dropsSelection]).
     */
    fun flushClipboard() {
        clipboard = null
        publishClipboard()
        clipboardPasted = false
        anchor = null
        refreshEditButtons()
    }

    /**
     * Drops the selection rectangle and the anchor (the "Deselect" button, Ctrl+Shift+S, the
     * right click inside the selection, the `Unselect()` meta-action and the end of an
     * operation on the selection). Neither the grid nor the memory is touched: the clipboard
     * keeps its content. Returns true when something was dropped.
     */
    fun clearSelection(): Boolean {
        val changed = selection != null || anchor != null
        selection = null
        anchor = null
        if (!changed) return false
        refreshEditButtons()
        render()
        return true
    }

    /**
     * Freezes the rectangle spanned by two cells, both included and in any order, clamped to
     * the grid: the programmatic counterpart of the shift + drag selection (meta-action
     * `Select(x1, y1, x2, y2)`).
     */
    fun selectRect(x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
        val simulation = data.simulation
        if (simulation.width <= 0 || simulation.height <= 0) return false
        val ax = x1.coerceIn(0, simulation.width - 1)
        val ay = y1.coerceIn(0, simulation.height - 1)
        val bx = x2.coerceIn(0, simulation.width - 1)
        val by = y2.coerceIn(0, simulation.height - 1)
        // a drag in progress would override the frozen rectangle at its next move
        selecting = false
        selection = rectOf(ax, ay, bx, by)
        refreshEditButtons()
        render()
        return true
    }

    /** Dark veil and frame over the selected cells, or over the rectangle being dragged. */
    private fun drawSelection(ctx: CanvasRenderingContext2D) {
        val rect = if (selecting) {
            rectOf(selectAnchorX, selectAnchorY, selectCurrentX, selectCurrentY)
        } else {
            selection ?: return
        }
        val left = offsetX + rect.x * cellScale
        val top = offsetY + rect.y * cellScale
        val width = rect.width * cellScale
        val height = rect.height * cellScale
        ctx.save()
        ctx.fillStyle = "rgba(0, 0, 0, 0.30)"
        ctx.fillRect(left, top, width, height)
        // dark then light outline: the frame stays readable on any entity colour
        ctx.strokeStyle = "rgba(0, 0, 0, 0.85)"
        ctx.lineWidth = 3.0
        ctx.strokeRect(left, top, width, height)
        ctx.strokeStyle = "rgba(255, 255, 255, 0.95)"
        ctx.lineWidth = 1.0
        ctx.strokeRect(left + 1.5, top + 1.5, max(0.0, width - 3.0), max(0.0, height - 3.0))
        ctx.restore()
    }

    /**
     * Frame of the paste under the mouse: same top-left cell, same size in cells and same
     * pixel -> cell mapping as [pasteSelection], so it shows exactly what a paste would write.
     * Its style follows the paste mode, and it is not the selection frame (no dark veil).
     * The memorised cells are also painted in their entity colour (translucent), so the shape
     * of the extraction - especially after a rotation or a flip - is visible before pasting.
     * It is drawn by [render], so it follows the mouse, never flickers and adds no listener.
     * It only exists while a copy or a cut waits for its paste: see [clipboardPasted].
     *
     * When the extraction is anchored ([anchor]), the frame stays on its cell whatever the
     * pointer does and is drawn thicker and plain yellow over a dark outline, instead of the
     * thin cool frame of the floating mode: the two states cannot be mistaken.
     */
    private fun drawPastePreview(ctx: CanvasRenderingContext2D) {
        val cells = clipboard ?: return
        if (clipboardPasted || readOnly || selecting) return
        val anchored = anchor
        val originX: Int
        val originY: Int
        if (anchored != null) {
            // an anchored frame outlives the pointer: it is drawn even when it leaves the canvas
            if (!data.simulation.positionInside(anchored.first, anchored.second)) return
            originX = anchored.first
            originY = anchored.second
        } else {
            // hoverX/hoverY are -1 as soon as the pointer leaves the canvas: the frame disappears
            if (hoverX < 0 || hoverY < 0) return
            if (!data.simulation.positionInside(hoverX, hoverY)) return
            originX = hoverX
            originY = hoverY
        }
        val left = offsetX + originX * cellScale
        val top = offsetY + originY * cellScale
        val width = clipboardWidth * cellScale
        val height = clipboardHeight * cellScale
        ctx.save()

        // content of the extraction first: one translucent square per memorised cell, empty
        // cells stay transparent; cells outside the grid are skipped, as the paste ignores them
        // (or wrapped on the opposite side, as the paste does, when the toric switch is on)
        ensureColors()
        val simulation = data.simulation
        ctx.globalAlpha = 0.3
        for (row in 0 until clipboardHeight) {
            val pastedY = originY + row
            val y = if (toricPaste) wrapCoordinate(pastedY, simulation.height) else pastedY
            if (!simulation.positionInside(originX, y)) continue
            for (column in 0 until clipboardWidth) {
                val pastedX = originX + column
                val x = if (toricPaste) wrapCoordinate(pastedX, simulation.width) else pastedX
                if (!simulation.positionInside(x, y)) continue
                val id = cells[row * clipboardWidth + column]
                if (id < 0 || id >= entityVisible.size || !entityVisible[id]) continue
                val color = entityColorCss.getOrNull(id) ?: ""
                if (color.isEmpty()) continue
                ctx.fillStyle = color
                ctx.fillRect(offsetX + x * cellScale, offsetY + y * cellScale, cellScale, cellScale)
            }
        }
        ctx.globalAlpha = 1.0

        // then the frame: drawn last, it stays readable over the content
        if (anchored != null) {
            // anchored: a dark outline then a thick plain yellow frame, drawn just outside the
            // block so the ghost content stays readable even for a one cell high copy; the
            // small square on the top-left cell marks the paste origin
            ctx.strokeStyle = "rgba(0, 0, 0, 0.9)"
            ctx.lineWidth = 5.0
            ctx.strokeRect(left - 3.0, top - 3.0, width + 6.0, height + 6.0)
            ctx.strokeStyle = "rgba(255, 224, 102, 1)"
            ctx.lineWidth = 2.5
            ctx.strokeRect(left - 1.25, top - 1.25, width + 2.5, height + 2.5)
            ctx.fillStyle = "rgba(255, 224, 102, 1)"
            ctx.fillRect(left + 1.0, top + 1.0, 3.0, 3.0)
        } else {
            if (overwriteOnPaste) {
                // "Écraser": warm frame and veil, the pasted content will replace what is there
                ctx.fillStyle = "rgba(255, 160, 0, 0.22)"
                ctx.fillRect(left, top, width, height)
                ctx.strokeStyle = "rgba(255, 160, 0, 0.95)"
            } else {
                // "Conserver": thin cool frame, only the empty target cells will be written
                ctx.strokeStyle = "rgba(120, 220, 255, 0.95)"
            }
            ctx.lineWidth = 2.0
            ctx.strokeRect(left + 1.0, top + 1.0, max(0.0, width - 2.0), max(0.0, height - 2.0))
        }
        ctx.restore()
    }

    /** Publie le presse-papiers de la vue dans le simulateur : les modificateurs le lisent. */
    private fun publishClipboard() {
        val cells = clipboard
        data.scriptClipboard = if (cells == null) null else GridClipboard(clipboardWidth, clipboardHeight, cells.copyOf())
    }

    /** Adopte la sélection et le presse-papiers que le noyau vient de changer. */
    private fun adoptScriptState() {
        selection = data.scriptSelection
        val script = data.scriptClipboard
        clipboard = script?.cells
        clipboardWidth = script?.width ?: 0
        clipboardHeight = script?.height ?: 0
        clipboardPasted = false
        anchor = null
        refreshEditButtons()
    }

    /** Copies the selection: visible agent ids, -1 for empty and for masked agents. */
    fun copySelection(): Boolean {
        val rect = selection ?: return false
        ensureColors()
        val simulation = data.simulation
        val cells = IntArray(rect.width * rect.height) { -1 }
        for (row in 0 until rect.height) {
            val y = rect.y + row
            if (y < 0 || y >= simulation.height) continue
            for (column in 0 until rect.width) {
                val x = rect.x + column
                if (x < 0 || x >= simulation.width) continue
                cells[row * rect.width + column] = visibleIdAt(simulation.toIndex(x, y))
            }
        }
        clipboard = cells
        clipboardWidth = rect.width
        clipboardHeight = rect.height
        publishClipboard()
        // a fresh extraction waits for its paste: the preview must float again
        clipboardPasted = false
        // a new extraction cannot be anchored where the previous one was
        anchor = null
        refreshEditButtons()
        // the paste preview must show up without waiting for the next mouse move
        render()
        copyCount += 1
        return true
    }

    /**
     * Loads a stencil into the clipboard, exactly as a Copy would: the extraction floats under
     * the mouse, is anchored with a left click, turns and mirrors with the existing buttons and
     * paste shortcuts, and writes with the current "Écraser" and "Torique ?" rules — the stencil
     * brings no rule of its own.
     *
     * The cells designating a entity the model does not have become empty (the paste then leaves
     * them alone, unless "Écraser" is on) and are reported once in the journal, with the number
     * of cells and the ids in cause. A pattern that loses every cell is not loaded at all: an
     * extraction that is entirely transparent would erase what it covers under "Écraser".
     */
    fun loadStencil(stencil: Stencil): Boolean {
        if (readOnly) return false
        val filtering = stencil.restrictTo(data.model)
        if (filtering.hasIgnoredCells) page.journal(
            JournalLevel.WARNING,
            STENCIL_IGNORED_KEY,
            filtering.ignoredCells,
            filtering.unknownIds.joinToString(", ")
        )
        val pattern = filtering.stencil
        if (pattern.isEmpty) {
            page.journal(JournalLevel.WARNING, STENCIL_ALL_UNKNOWN_KEY)
            return false
        }
        clipboard = pattern.cells.toIntArray()
        clipboardWidth = pattern.width
        clipboardHeight = pattern.height
        publishClipboard()
        // a fresh extraction waits for its paste: the preview must float again, as after a Copy
        clipboardPasted = false
        anchor = null
        page.journal(JournalLevel.INFO, STENCIL_LOADED_KEY, pattern.width, pattern.height)
        refreshEditButtons()
        // the paste preview must show up without waiting for the next mouse move
        render()
        stencilLoadCount += 1
        return true
    }

    /** Copies then clears the visible agents of the selection; masked agents stay in place. */
    fun cutSelection(): Boolean {
        if (readOnly) return false
        val rect = selection ?: return false
        if (!copySelection()) return false
        val simulation = data.simulation
        var changed = false
        for (row in 0 until rect.height) {
            val y = rect.y + row
            if (y < 0 || y >= simulation.height) continue
            for (column in 0 until rect.width) {
                val x = rect.x + column
                if (x < 0 || x >= simulation.width) continue
                val index = simulation.toIndex(x, y)
                if (visibleIdAt(index) >= 0) {
                    data.resetIdAtIndex(index)
                    changed = true
                }
            }
        }
        if (changed) updateAfterEdit()
        cutCount += 1
        return true
    }

    /**
     * Erases the visible agents of the selection from the grid, then drops the selection (the
     * "Suppr" button, Ctrl+Delete and the `EraseSelection()` meta-action).
     *
     * Masked agents are left in place, exactly like [cutSelection]: they are invisible for the
     * tool, so they do not belong to the selection. The clipboard is untouched.
     */
    fun eraseSelection(): Boolean {
        if (readOnly) return false
        val rect = selection ?: return false
        val simulation = data.simulation
        var changed = false
        for (row in 0 until rect.height) {
            val y = rect.y + row
            if (y < 0 || y >= simulation.height) continue
            for (column in 0 until rect.width) {
                val x = rect.x + column
                if (x < 0 || x >= simulation.width) continue
                val index = simulation.toIndex(x, y)
                if (visibleIdAt(index) >= 0) {
                    data.resetIdAtIndex(index)
                    changed = true
                }
            }
        }
        if (changed) updateAfterEdit()
        // erasing always deselects, even when the rectangle was empty: the action is over
        clearSelection()
        eraseCount += 1
        return true
    }

    /**
     * Top-left cell of a paste: the anchor when the copy is anchored, otherwise under the
     * mouse, otherwise the selection corner (button bar, pointer outside the canvas).
     */
    private fun pasteOrigin(): Pair<Int, Int>? {
        // an anchored copy pastes where it was anchored, whatever the pointer does
        anchor?.let { return it }
        val simulation = data.simulation
        if (simulation.positionInside(hoverX, hoverY)) return hoverX to hoverY
        val rect = selection ?: return null
        return rect.x to rect.y
    }

    // ---------------------------------------------- clipboard transformations

    /**
     * Rotates the extraction a quarter turn clockwise: its width and height are swapped
     * (a 5x3 extraction becomes 3x5), and the top row becomes the right column.
     * Only the clipboard is rewritten, never the simulation: nothing to undo until a paste.
     * The paste preview is redrawn at once so it shows the new size under the mouse.
     */
    fun rotateClipboard(): Boolean {
        val cells = clipboard ?: return false
        val sourceWidth = clipboardWidth
        val sourceHeight = clipboardHeight
        val rotated = IntArray(cells.size)
        // clockwise: source (column, row) -> (sourceHeight - 1 - row) is the new row, column the new column
        for (row in 0 until sourceHeight) {
            for (column in 0 until sourceWidth) {
                rotated[column * sourceHeight + (sourceHeight - 1 - row)] = cells[row * sourceWidth + column]
            }
        }
        clipboard = rotated
        clipboardWidth = sourceHeight
        clipboardHeight = sourceWidth
        publishClipboard()
        refreshEditButtons()
        render()
        rotateCount += 1
        return true
    }

    /** Mirrors the extraction left/right: the columns are exchanged, the size is unchanged. */
    fun flipClipboardHorizontal(): Boolean {
        val cells = clipboard ?: return false
        val width = clipboardWidth
        val height = clipboardHeight
        val flipped = IntArray(cells.size)
        for (row in 0 until height) {
            for (column in 0 until width) {
                flipped[row * width + (width - 1 - column)] = cells[row * width + column]
            }
        }
        clipboard = flipped
        publishClipboard()
        refreshEditButtons()
        render()
        flipCount += 1
        return true
    }

    /** Mirrors the extraction top/bottom: the rows are exchanged, the size is unchanged. */
    fun flipClipboardVertical(): Boolean {
        val cells = clipboard ?: return false
        val width = clipboardWidth
        val height = clipboardHeight
        val flipped = IntArray(cells.size)
        for (row in 0 until height) {
            for (column in 0 until width) {
                flipped[(height - 1 - row) * width + column] = cells[row * width + column]
            }
        }
        clipboard = flipped
        publishClipboard()
        refreshEditButtons()
        render()
        flipCount += 1
        return true
    }

    /**
     * Pastes the extraction with its top-left corner under the mouse, ignoring the cells
     * outside the grid. A masked agent in place is never replaced: it is invisible for the
     * tool, so its cell counts as empty.
     */
    fun pasteSelection(): Boolean {
        val origin = pasteOrigin() ?: return false
        return pasteAt(origin.first, origin.second, overwriteOnPaste)
    }

    /**
     * Pastes the extraction at a given top-left cell (the meta-action `Paste(x, y, overwrite)`
     * and `PasteAndFlush(x, y, overwrite)`), with an explicit paste mode: same rules as the
     * manual paste, same model update path (undo).
     *
     * Cells outside the grid are dropped, unless the "Torique ?" switch ([toricPaste]) is on:
     * their coordinates are then wrapped modulo the width and the height, so a paste that
     * overflows on the left or on the top comes back from the right or the bottom edge (this
     * also holds for negative coordinates, e.g. `Paste(-10, 10, true)`).
     */
    fun pasteAt(x: Int, y: Int, overwrite: Boolean): Boolean {
        if (readOnly) return false
        val cells = clipboard ?: return false
        val simulation = data.simulation
        if (simulation.width <= 0 || simulation.height <= 0) return false
        var changed = false
        for (row in 0 until clipboardHeight) {
            val pastedY = y + row
            // toric: fold the overflowing rows on the opposite side instead of dropping them
            val targetY = if (toricPaste) wrapCoordinate(pastedY, simulation.height) else pastedY
            if (targetY < 0 || targetY >= simulation.height) continue
            for (column in 0 until clipboardWidth) {
                val pastedX = x + column
                val targetX = if (toricPaste) wrapCoordinate(pastedX, simulation.width) else pastedX
                if (targetX < 0 || targetX >= simulation.width) continue
                val index = simulation.toIndex(targetX, targetY)
                val incoming = cells[row * clipboardWidth + column]
                val inPlace = data.idAtIndex(index)
                // masked agent in place: nothing to see, nothing to overwrite
                if (inPlace >= 0 && visibleIdAt(index) < 0) continue
                if (incoming >= 0) {
                    // a visible agent in place wins unless "Écraser" is active
                    if (inPlace >= 0 && !overwrite) continue
                    if (inPlace == incoming) continue
                    data.setIdAtIndex(index, incoming)
                    changed = true
                } else if (inPlace >= 0 && overwrite) {
                    // an empty pasted cell erases the visible agent in place
                    data.resetIdAtIndex(index)
                    changed = true
                }
            }
        }
        if (changed) updateAfterEdit()
        // the paste is done: the floating preview disappears until the next copy or cut,
        // even though the clipboard stays available for another Ctrl+V; the placement is
        // consumed too, so the next paste is again placed under the mouse
        clipboardPasted = true
        anchor = null
        render()
        pasteCount += 1
        return true
    }

    /** Same path as the drawing tools: the model records the change (undo/redo) and repaints. */
    private fun updateAfterEdit() {
        onUpdate(true, data, this)
        render()
    }

    /** True for the text fields and the editors: the shortcuts must not steal their keys. */
    private fun isEditableTarget(target: EventTarget?): Boolean {
        var node = target as? Node ?: return false
        while (true) {
            val element = node as? HTMLElement ?: return false
            when (element.tagName.lowercase()) {
                "input", "textarea", "select" -> return true
            }
            if (element.isContentEditable) return true
            val editable = element.getAttribute("contenteditable")
            if (editable != null && editable != "false") return true
            node = element.parentNode ?: return false
        }
    }

    /** True when text is selected: then Ctrl+C / Ctrl+X belong to the browser. */
    private fun hasTextSelection(): Boolean {
        val text = textSelection() as? String ?: return false
        return text.isNotEmpty()
    }

    /**
     * Ctrl+C / Ctrl+X / Ctrl+V on the simulation clipboard, Ctrl+R / Ctrl+F / Ctrl+Shift+F on
     * its transformations, Ctrl+Delete on the selection content and Ctrl+Shift+S to deselect
     * (Cmd on macOS). Escape drops the pending paste preview.
     */
    private fun handleShortcut(event: Event) {
        val evt = event as? KeyboardEvent ?: return
        // the text fields, the editors and the search boxes keep all their keys
        if (isEditableTarget(evt.target)) return
        if (readOnly) return
        if (evt.key == "Escape") {
            if (dismissPreview()) evt.preventDefault()
            return
        }
        if (!evt.ctrlKey && !evt.metaKey) return
        if (evt.altKey) return
        when (evt.key.lowercase()) {
            "c" -> if (!hasTextSelection() && copySelection()) evt.preventDefault()
            "x" -> if (!hasTextSelection() && cutSelection()) evt.preventDefault()
            "v" -> if (pasteSelection()) evt.preventDefault()
            // the transformations work on the clipboard, anchored or floating
            "r" -> if (rotateClipboard()) evt.preventDefault()
            "f" -> {
                val flipped = if (evt.shiftKey) flipClipboardVertical() else flipClipboardHorizontal()
                if (flipped) evt.preventDefault()
            }
            "s" -> if (evt.shiftKey && clearSelection()) evt.preventDefault()
            "delete" -> if (eraseSelection()) evt.preventDefault()
        }
    }

    // ------------------------------------------------------------------ toolbar

    val tool get() = selectedTool
    val size get() = selectedSize

    /** État et contrôles exposés aux tutoriels (le mode Champ et ses options de dessin). */
    val drawingModeIsField: Boolean get() = drawingMode == DrawingMode.Field
    val fieldExclusionIsAll: Boolean get() = fieldExcludeTarget == "*"
    val drawingModeControl get() = toolbar.root
    val fillSwitchControl get() = fillSwitch.root
    val fieldExcludeControl get() = fieldExcludeSelect
    val drawingToolbarControl get() = toolbar.root

    val toolButtons = EditTool.entries.map { tool ->
        iconButton(
            Icon(tool.icon), ElementColor.Primary,
            rounded = true, outlined = tool.ordinal == selectedTool.ordinal
        ) { selectTool(tool) }.apply {
            root.setAttribute("title", page.i18n(when (tool) {
                EditTool.Move -> "Move agents"
                EditTool.Pen -> "Draw with the pen"
                EditTool.Square -> "Draw a rectangle"
                EditTool.Circle -> "Draw a circle"
                EditTool.Line -> "Draw a line"
                EditTool.Spray -> "Spray agents at random"
                EditTool.Fill -> "Fill the field from the clicked cell"
                EditTool.Eraser -> "Erase agents"
            }))
        }
    }

    val toolsField = Field(addons = true).apply { body = toolButtons.map { Control(it) } }

    val randomAddCountInput: Input = Input("20", rounded = true, columns = 3) { _, v ->
        val isNotPositiveInt = v.toIntOrNull()?.let { it <= 0 } ?: true
        randomAddButton.disabled = isNotPositiveInt
        randomAddButton.color = if (isNotPositiveInt) ElementColor.Danger else ElementColor.Primary
    }.apply {
        root.title = page.i18n("Number of agents per spray")
    }

    val randomAddButton = iconButton(Icon("spray-can"), ElementColor.Primary, rounded = true) {
        val entityId = selectedEntity?.id
        val count = randomAddCountInput.value.toIntOrNull()
        if (count != null && count > 0 && entityId != null) {
            repeat(count) {
                for (i in 0 until 5) {
                    val index = Random.nextInt(data.simulation.dataSize)
                    if (data.idAtIndex(index) < 0) {
                        data.setIdAtIndex(index, entityId)
                        break
                    }
                }
            }
            onUpdate(true, data, this)
            render()
        }
    }.apply { root.title = page.i18n("Spray agents at random") }

    val randomAddField = Field(
        Control(randomAddCountInput),
        Control(randomAddButton),
        addons = true
    )

    val clearAllButton = iconButton(Icon("trash"), ElementColor.Danger, true) {
        val target = agentClearTarget
        if (target.isEmpty() || target == "*") {
            (0 until data.simulation.dataSize).forEach { data.resetIdAtIndex(it) }
        } else {
            val entityId = target.toIntOrNull()
            if (entityId != null) {
                for (index in 0 until data.simulation.dataSize) {
                    if (data.idAtIndex(index) == entityId) data.resetIdAtIndex(index)
                }
            }
        }
        onUpdate(true, data, this)
        render()
    }.apply { root.title = page.i18n("Clear agents") }

    /** "Value info" mode: hovering a cell shows the field concentrations at that point.
     *  On by default; the switch lives in the Settings tab. */
    private var valueInfo = true

    private val tooltip: Div = Div(classes = "cent-value-info").also { div ->
        with(div.root.style) {
            position = "absolute"
            setProperty("pointer-events", "none")
            background = "rgba(20, 20, 20, 0.82)"
            color = "#ffffff"
            padding = "3px 7px"
            borderRadius = "4px"
            fontSize = "12px"
            lineHeight = "1.35"
            whiteSpace = "pre"
            zIndex = "40"
            display = "none"
        }
    }

    /** "Fill ?" switch: solid or outlined rectangles and discs, in both Agent and Field modes. */
    private val fillSwitch = Switch(
        text = page.i18n("Fill ?"), checked = fillShapes,
        color = ElementColor.Success, size = Size.Small, rounded = true
    ) { _, value -> fillShapes = value }.apply {
        // texte avant l'interrupteur, dans les deux modes (Agent et Champ)
        ((root.querySelector("input") as? HTMLInputElement) ?: (root as? HTMLInputElement))
            ?.classList?.add("is-rtl")
    }

    // --------------------------------------------------- drawing controls

    private fun newDrawingSelect(): HTMLSelectElement =
        (document.createElement("select") as HTMLSelectElement).apply {
            style.height = "2rem"
            style.width = "100%"
            style.fontSize = "0.72rem"
            style.paddingTop = "0"
            style.paddingBottom = "0"
            style.paddingLeft = "0.45rem"
            style.paddingRight = "1.5rem"
        }

    private fun wrapDrawingSelect(select: HTMLSelectElement, width: String): Div = Div().apply {
        root.classList.add("select", "is-rounded")
        root.style.height = "2rem"
        root.style.width = width
        root.style.flex = "0 0 auto"
        root.appendChild(select)
    }

    private fun newNumberInput(initial: String, width: String): HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "text"
            value = initial
            classList.add("input", "is-rounded")
            style.height = "2rem"
            style.width = width
            style.fontSize = "0.7rem"
            style.paddingTop = "0"
            style.paddingBottom = "0"
            style.paddingLeft = "0.25rem"
            style.paddingRight = "0.25rem"
            style.textAlign = "center"
            style.flex = "0 0 auto"
        }

    private fun rangeInputOf(slider: Slider): HTMLInputElement? =
        (slider.root as? HTMLInputElement)
            ?: (slider.root.querySelector("input[type=range]") as? HTMLInputElement)

    private fun propertyGroup(label: String?, vararg elements: HTMLElement): Div = Div().apply {
        root.style.setProperty("display", "flex")
        root.style.setProperty("align-items", "center")
        root.style.setProperty("gap", "0.2rem")
        root.style.marginLeft = "0"
        root.style.marginBottom = "0"
        root.style.flex = "0 0 auto"
        if (label != null) {
            val labelElement = (document.createElement("span") as HTMLElement).apply {
                textContent = label
                style.fontSize = "0.7rem"
                style.whiteSpace = "nowrap"
                style.color = "#4a4a4a"
            }
            root.appendChild(labelElement)
        }
        elements.forEach {
            it.style.marginBottom = "0"
            val controlElement = (document.createElement("div") as HTMLElement).apply {
                classList.add("control")
                appendChild(it)
            }
            root.appendChild(controlElement)
        }
    }

    /** Préfixe d'une liste : libellé et éventuellement une icône, collé à la liste. */
    private fun selectPrefixLabel(
        text: String, iconClass: String? = null, iconColor: String? = null
    ): HTMLElement = (document.createElement("span") as HTMLElement).apply {
        classList.add("centy-select-prefix")
        if (iconClass != null) {
            val icon = (document.createElement("i") as HTMLElement).apply {
                classList.add("fas", iconClass)
                style.fontSize = "0.72rem"
                if (iconColor != null) style.color = iconColor
            }
            appendChild(icon)
        }
        val label = (document.createElement("span") as HTMLElement).apply { textContent = text }
        appendChild(label)
    }

    /** Regroupe un préfixe et sa liste déroulante dans un seul contrôle visuel. */
    private fun selectPrefixGroup(label: HTMLElement, select: HTMLSelectElement, width: String): Div =
        Div().apply {
            root.classList.add("centy-select-prefix-group")
            root.style.flex = "0 0 auto"
            root.appendChild(label)
            root.appendChild(wrapDrawingSelect(select, width).root)
        }

    private fun maxGridSize(): Int = max(1, max(data.simulation.width, data.simulation.height))

    private fun formatUnit(value: Double): String =
        ((value * 100).roundToInt() / 100.0).toString()

    private val clearTargetSelect = newDrawingSelect().apply {
        addEventListener("change", { agentClearTarget = value })
    }

    private val clearTargetField = wrapDrawingSelect(clearTargetSelect, "140px").apply {
        root.title = page.i18n("Clear agents")
    }

    private fun trashGroup(button: Button, selectField: Div): Div = Div().apply {
        root.classList.add("field", "has-addons")
        root.style.marginBottom = "0"
        root.style.flex = "0 0 auto"
        val buttonControl = (document.createElement("div") as HTMLElement).apply {
            classList.add("control")
            appendChild(button.root)
        }
        val selectControl = (document.createElement("div") as HTMLElement).apply {
            classList.add("control")
            appendChild(selectField.root)
        }
        root.appendChild(buttonControl)
        root.appendChild(selectControl)
    }

    private val agentTrashGroup = trashGroup(clearAllButton, clearTargetField)

    private val agentExtras = Div(randomAddField, agentTrashGroup).apply {
        root.classList.add("is-flex", "is-align-items-center")
        root.style.setProperty("gap", "0.3rem")
        root.style.flex = "0 0 auto"
    }

    // ---------------------------------------- poubelle des champs

    private val fieldClearTargetSelect = newDrawingSelect().apply {
        addEventListener("change", { fieldClearTarget = value })
    }

    private val fieldClearTargetField = wrapDrawingSelect(fieldClearTargetSelect, "140px").apply {
        root.title = page.i18n("Clear fields")
    }

    private val clearFieldsButton = iconButton(Icon("trash"), ElementColor.Danger, true) {
        clearSelectedFields()
    }.apply { root.title = page.i18n("Clear fields") }

    private val fieldTrashGroup = trashGroup(clearFieldsButton, fieldClearTargetField)

    private val fieldExtras = Div(fieldTrashGroup).apply {
        root.classList.add("is-flex", "is-align-items-center")
        root.style.flex = "0 0 auto"
    }

    // ---------------------------------------- propriétés du mode Agent

    private val agentSizeSelect = newDrawingSelect().apply {
        addEventListener("change", {
            if (value == "custom") {
                agentCustomSizeSelected = true
                agentCustomSize = selectedTool.actualSize(selectedSize).coerceAtLeast(0)
                setAgentCustomSize(agentCustomSize)
            } else {
                agentCustomSizeSelected = false
                runCatching { ToolSize.valueOf(value) }.getOrNull()?.let { selectedSize = it }
            }
            refreshDrawingModeUI()
            render()
        })
    }

    private val agentSizeControl = selectPrefixGroup(
        selectPrefixLabel(page.i18n("Spray size")), agentSizeSelect, "128px"
    ).apply { root.title = page.i18n("Spray size") }

    private val agentCustomSlider = Slider(
        agentCustomSize.toString(), "0", maxGridSize().toString(), "1",
        color = ElementColor.Info, circle = true
    ) { _, _ -> }.apply { root.style.width = "70px" }

    private val agentCustomInput = newNumberInput(agentCustomSize.toString(), "2.8rem").apply {
        title = page.i18n("Spray size")
    }

    private val agentCustomGroup = propertyGroup(
        null, agentCustomSlider.root, agentCustomInput
    ).apply { root.title = page.i18n("Custom spray size") }

    private val agentPropertiesGroup = Div(agentSizeControl, agentCustomGroup).apply {
        root.classList.add("is-flex", "is-align-items-center")
        root.style.setProperty("gap", "0.3rem")
        root.style.flex = "0 0 auto"
    }

    // ---------------------------------------- propriétés du mode Field

    private val fieldSizeSlider = Slider(
        "10", "1", "20", "1", color = ElementColor.Info, circle = true
    ) { _, _ -> }.apply { root.style.width = "40px" }

    private val fieldSizeInput = newNumberInput("10", "2.8rem").apply {
        title = page.i18n("Field brush size")
    }

    private val fieldSizeGroup = propertyGroup("Size", fieldSizeSlider.root, fieldSizeInput).apply {
        root.title = page.i18n("Field brush size")
    }

    private val fieldHardnessSlider = Slider(
        "0.5", "0", "1", "0.05", color = ElementColor.Info, circle = true
    ) { _, _ -> }.apply { root.style.width = "36px" }

    private val fieldHardnessInput = newNumberInput("0.5", "2.6rem").apply {
        title = page.i18n("Field brush hardness")
    }

    private val fieldHardnessGroup = propertyGroup(
        page.i18n("Hardness"), fieldHardnessSlider.root, fieldHardnessInput
    ).apply { root.title = page.i18n("Field brush hardness") }

    private val fieldForceSlider = Slider(
        "1", "-1", "1", "0.05", color = ElementColor.Info, circle = true
    ) { _, _ -> }.apply { root.style.width = "36px" }

    private val fieldForceInput = newNumberInput("1", "2.6rem").apply {
        title = page.i18n("Field brush force")
    }

    private val fieldForceGroup = propertyGroup(
        page.i18n("Force"), fieldForceSlider.root, fieldForceInput
    ).apply { root.title = page.i18n("Field brush force") }

    private val fieldEffectSelect = newDrawingSelect().apply {
        addEventListener("change", {
            fieldPaintEffect =
                if (value == "add") FieldPaintEffect.Add else FieldPaintEffect.Replace
        })
    }

    private val fieldEffectGroup = propertyGroup(
        null, wrapDrawingSelect(fieldEffectSelect, "108px").root
    ).apply { root.title = page.i18n("Field paint effect") }

    private val fieldExcludeSelect = newDrawingSelect().apply {
        addEventListener("change", {
            fieldExcludeTarget = value
            render()
        })
    }

    private val fieldExcludeGroup = selectPrefixGroup(
        selectPrefixLabel(page.i18n("Exclusion") + " :", "fa-times", "#d63031"),
        fieldExcludeSelect, "126px"
    ).apply {
        root.style.marginLeft = "0.4rem"
        root.title = page.i18n("Agent exclusion mask")
    }

    private val fieldPropertiesGroup = Div(
        fieldSizeGroup, fieldHardnessGroup, fieldForceGroup, fieldExcludeGroup
    ).apply {
        root.classList.add("is-flex", "is-align-items-center")
        root.style.setProperty("gap", "0.22rem")
        root.style.flex = "0 0 auto"
    }

    private val fillGroup = propertyGroup(null, fillSwitch.root).apply {
        root.title = page.i18n("Fill shapes or draw outlines")
    }

    private val propertiesLine = Div(
        fillGroup, agentPropertiesGroup, fieldPropertiesGroup
    ).apply {
        root.classList.add("is-flex", "is-align-items-center", "centy-properties-line")
        root.style.setProperty("flex-wrap", "nowrap")
        root.style.justifyContent = "flex-start"
        root.style.width = "max-content"
        root.style.flex = "0 0 auto"
        root.style.setProperty("gap", "0.3rem")
    }

    /** Message affiché dans la barre de dessin quand ni agent ni champ n'est sélectionné. */
    private val drawingSelectionMessage = p(
        page.i18n("Select an agent or one or more fields (crtl+click) in the browser")
    ).apply {
        root.classList.add("has-text-centered", "is-size-6")
        root.style.marginBottom = "0"
        root.style.padding = "0.35rem 0.6rem"
    }

    private val drawTopLine = Div(
        fieldEffectGroup, toolsField, fieldExtras, agentExtras
    ).apply {
        root.classList.add("is-flex", "is-align-items-center", "centy-draw-line")
        root.style.setProperty("flex-wrap", "nowrap")
        root.style.justifyContent = "flex-start"
        root.style.width = "max-content"
        root.style.flex = "0 0 auto"
        root.style.setProperty("gap", "0.3rem")
    }

    /** Barre de dessin : message si aucune sélection, sinon outils puis propriétés. */
    val toolbar = Div(drawingSelectionMessage, drawTopLine, propertiesLine).apply {
        root.classList.add("is-flex", "is-align-items-center", "centy-draw-toolbar")
        root.style.setProperty("flex-direction", "column")
        root.style.setProperty("flex-wrap", "nowrap")
        root.style.justifyContent = "center"
        root.style.width = "max-content"
        root.style.flex = "0 0 auto"
        root.style.setProperty("gap", "0.25rem")
    }

    private fun activeFields(): List<com.centyllion.model.Field> {
        if (drawingMode != DrawingMode.Field) return emptyList()
        val ids = (page as? ShowPage)?.modelController?.selectedFieldIds ?: emptySet()
        if (ids.isEmpty()) return emptyList()
        return data.model.fields.filter { it.id in ids }
    }

    /**
     * Met à jour le mode de la barre de dessin d'après la sélection courante : l'agent
     * sélectionné impose le dessin d'agents, un ou plusieurs champs sélectionnés imposent le
     * dessin de champs, sinon aucun outil n'est proposé et un message invite à sélectionner.
     */
    fun refreshDrawingFieldSelection() {
        val ids = (page as? ShowPage)?.modelController?.selectedFieldIds ?: emptySet()
        val next = when {
            selectedEntity != null -> DrawingMode.Agent
            ids.isNotEmpty() -> DrawingMode.Field
            else -> DrawingMode.None
        }
        if (next != drawingMode) {
            drawingMode = next
            val allowed = when (next) {
                DrawingMode.Agent -> listOf(
                    EditTool.Move, EditTool.Pen, EditTool.Square, EditTool.Circle,
                    EditTool.Line, EditTool.Spray, EditTool.Eraser
                )
                DrawingMode.Field -> listOf(
                    EditTool.Pen, EditTool.Square, EditTool.Circle,
                    EditTool.Line, EditTool.Fill, EditTool.Eraser
                )
                DrawingMode.None -> listOf(EditTool.Pen)
            }
            if (selectedTool !in allowed) selectTool(EditTool.Pen)
        }
        if (!fieldControlsReady) return
        refreshDrawingModeUI()
        updateFieldControlsState()
        render()
    }

    private fun refreshDrawingModeUI() {
        if (!fieldControlsReady) return
        val none = drawingMode == DrawingMode.None
        drawingSelectionMessage.root.classList.toggle("is-hidden", !none)
        drawTopLine.root.classList.toggle("is-hidden", none)
        propertiesLine.root.classList.toggle("is-hidden", none)
        val fieldMode = drawingMode == DrawingMode.Field
        fieldEffectGroup.root.classList.toggle("is-hidden", !fieldMode)
        fieldExtras.root.classList.toggle("is-hidden", !fieldMode)
        agentExtras.root.classList.toggle("is-hidden", fieldMode)
        agentPropertiesGroup.root.classList.toggle("is-hidden", fieldMode)
        fieldPropertiesGroup.root.classList.toggle("is-hidden", !fieldMode)
        val order = if (fieldMode) listOf(
            EditTool.Pen, EditTool.Square, EditTool.Circle, EditTool.Line,
            EditTool.Fill, EditTool.Eraser
        ) else listOf(
            EditTool.Move, EditTool.Pen, EditTool.Square, EditTool.Circle,
            EditTool.Line, EditTool.Spray, EditTool.Eraser
        )
        toolsField.body = order.map { Control(toolButtons[it.ordinal]) }
        toolButtons[EditTool.Eraser.ordinal].root.setAttribute(
            "data-tooltip", page.i18n(if (fieldMode) "Erase the field" else "Erase agents")
        )
        agentCustomGroup.root.classList.toggle(
            "is-hidden", !(drawingMode == DrawingMode.Agent && agentCustomSizeSelected)
        )
        updateFieldControlsState()
    }

    private fun fillDrawingSelect(
        select: HTMLSelectElement,
        options: List<Pair<String, String>>,
        selected: String
    ) {
        select.innerHTML = ""
        for ((value, label) in options) {
            val option = document.createElement("option") as HTMLOptionElement
            option.value = value
            option.textContent = label
            select.appendChild(option)
        }
        select.value = if (options.any { it.first == selected }) selected else (options.firstOrNull()?.first ?: "")
    }

    /** Remplit les listes dépendant du modèle et l'état des contrôles. */
    private fun refreshFieldSelectors() {
        if (!fieldControlsReady) return
        fillDrawingSelect(
            agentSizeSelect,
            ToolSize.entries.map { it.name to page.i18n(it.name) } +
                ("custom" to page.i18n("Custom")),
            if (agentCustomSizeSelected) "custom" else selectedSize.name
        )
        fillDrawingSelect(
            fieldEffectSelect,
            listOf("replace" to page.i18n("Replace"), "add" to page.i18n("Add")),
            if (fieldPaintEffect == FieldPaintEffect.Add) "add" else "replace"
        )
        val excludeOptions = listOf(
            "" to page.i18n("No exclusion"),
            "*" to page.i18n("All agents")
        ) + data.model.entities.map { it.id.toString() to "${it.name} (A,${it.id})" }
        if (excludeOptions.none { it.first == fieldExcludeTarget }) fieldExcludeTarget = ""
        fillDrawingSelect(fieldExcludeSelect, excludeOptions, fieldExcludeTarget)

        val clearOptions = listOf("*" to page.i18n("All agents")) +
            data.model.entities.map { it.id.toString() to "${it.name} (A,${it.id})" }
        if (clearOptions.none { it.first == agentClearTarget }) agentClearTarget = "*"
        fillDrawingSelect(clearTargetSelect, clearOptions, agentClearTarget)

        val clearFieldOptions = listOf("*" to page.i18n("All fields")) +
            data.model.fields.map { it.id.toString() to "${it.name} (F,${it.id})" }
        if (clearFieldOptions.none { it.first == fieldClearTarget }) fieldClearTarget = "*"
        fillDrawingSelect(fieldClearTargetSelect, clearFieldOptions, fieldClearTarget)

        val maxSize = maxGridSize()
        rangeInputOf(agentCustomSlider)?.max = maxSize.toString()
        rangeInputOf(fieldHardnessSlider)?.min = "0"
        rangeInputOf(fieldForceSlider)?.max = "1"
        setAgentCustomSize(agentCustomSize)
        setFieldSize(fieldBrushSize)
        setFieldHardness(fieldHardness)
        setFieldForce(fieldForce)
        refreshDrawingFieldSelection()
    }

    private fun setAgentCustomSize(value: Int) {
        agentCustomSize = value.coerceIn(0, maxGridSize())
        agentCustomInput.value = agentCustomSize.toString()
        agentCustomSlider.value = agentCustomSize.toString()
    }

    private fun setFieldSize(value: Int) {
        fieldBrushSize = value.coerceIn(1, maxGridSize())
        val over = fieldBrushSize > 20
        fieldSizeInput.value = fieldBrushSize.toString()
        fieldSizeSlider.value = min(fieldBrushSize, 20).toString()
        val range = rangeInputOf(fieldSizeSlider)
        if (range != null) {
            range.classList.toggle("is-danger", over)
            range.classList.toggle("is-info", !over)
            range.style.setProperty("accent-color", if (over) "#d63031" else "")
            range.style.background = if (over) "#d63031" else ""
        }
    }

    private fun setFieldHardness(value: Double) {
        fieldHardness = value.coerceIn(0.0, 1.0)
        val text = formatUnit(fieldHardness)
        fieldHardnessInput.value = text
        fieldHardnessSlider.value = text
    }

    private fun setFieldForce(value: Double) {
        fieldForce = value.coerceIn(-1.0, 1.0)
        val text = formatUnit(fieldForce)
        fieldForceInput.value = text
        fieldForceSlider.value = text
    }

    /** Branche les curseurs et saisies manuelles (les callbacks Bulma ne voient pas toutes les frappes). */
    private fun installDrawingInputListeners() {
        rangeInputOf(agentCustomSlider)?.addEventListener("input", {
            (it.target as? HTMLInputElement)?.value?.toIntOrNull()?.let { v -> setAgentCustomSize(v) }
            render()
        })
        agentCustomInput.addEventListener("input", {
            agentCustomInput.value.toIntOrNull()?.let { v -> setAgentCustomSize(v) }
            render()
        })
        agentCustomInput.addEventListener("change", { setAgentCustomSize(agentCustomSize) })

        rangeInputOf(fieldSizeSlider)?.addEventListener("input", {
            (it.target as? HTMLInputElement)?.value?.toIntOrNull()?.let { v ->
                setFieldSize(v)
            }
        })
        fieldSizeInput.addEventListener("input", {
            fieldSizeInput.value.toIntOrNull()?.let { v -> setFieldSize(v) }
        })
        fieldSizeInput.addEventListener("change", { setFieldSize(fieldBrushSize) })

        rangeInputOf(fieldHardnessSlider)?.addEventListener("input", {
            (it.target as? HTMLInputElement)?.value?.toDoubleOrNull()?.let { v -> setFieldHardness(v) }
        })
        fieldHardnessInput.addEventListener("input", {
            fieldHardnessInput.value.replace(',', '.').toDoubleOrNull()?.let { v -> setFieldHardness(v) }
        })
        fieldHardnessInput.addEventListener("change", { setFieldHardness(fieldHardness) })

        rangeInputOf(fieldForceSlider)?.addEventListener("input", {
            (it.target as? HTMLInputElement)?.value?.toDoubleOrNull()?.let { v -> setFieldForce(v) }
        })
        fieldForceInput.addEventListener("input", {
            fieldForceInput.value.replace(',', '.').toDoubleOrNull()?.let { v -> setFieldForce(v) }
        })
        fieldForceInput.addEventListener("change", { setFieldForce(fieldForce) })
    }

    private fun updateFieldControlsState() {
        if (!fieldControlsReady) return
        val active = activeFields().isNotEmpty()
        rangeInputOf(fieldSizeSlider)?.disabled = !active
        fieldSizeInput.disabled = !active
        rangeInputOf(fieldHardnessSlider)?.disabled = !active
        fieldHardnessInput.disabled = !active
        rangeInputOf(fieldForceSlider)?.disabled = !active
        fieldForceInput.disabled = !active
        fieldEffectSelect.disabled = !active
        fieldExcludeSelect.disabled = !active
    }

    /** Native tooltip of a button: the action and its keyboard shortcut, in the current language. */
    /**
     * Infobulle commune à toutes les barres : même mécanisme que la barre de lecture
     * (`.centy-tooltip`, affichée après deux secondes de survol), et non l'infobulle native du
     * navigateur, dont on ne maîtrise pas le délai.
     */
    // ------------------------------------------------------------- edit toolbar

    /** Native tooltip of a button: the action and its keyboard shortcut, in the current language. */
    /**
     * Infobulle commune à toutes les barres : même mécanisme que la barre de lecture
     * (`.centy-tooltip`, affichée après deux secondes de survol), et non l'infobulle native du
     * navigateur, dont on ne maîtrise pas le délai.
     */
    private fun withTooltip(button: Button, key: String): Button = button.also {
        it.withTooltip(page.i18n(key))
    }

    val copyButton = withTooltip(
        Button(page.i18n("Copy"), Icon("copy"), color = ElementColor.Primary, rounded = true) { copySelection() },
        "Copy (Ctrl+C)"
    )

    val cutButton = withTooltip(
        Button(page.i18n("Cut"), Icon("cut"), color = ElementColor.Primary, rounded = true) { cutSelection() },
        "Cut (Ctrl+X)"
    )

    val pasteButton = withTooltip(
        Button(page.i18n("Paste"), Icon("paste"), color = ElementColor.Primary, rounded = true) { pasteSelection() },
        "Paste (Ctrl+V)"
    )

    /** The stencil window: a text zone and a file chooser that fill the clipboard like a Copy. */
    private val stencilDialog = StencilDialog(page) { stencil -> loadStencil(stencil) }

    /**
     * Opens the stencil window ([StencilDialog]): the pattern it reads lands in the floating
     * clipboard, so nothing is written until it is anchored and pasted.
     */
    val stencilButton = withTooltip(
        Button(page.i18n("Stencil"), Icon("stamp"), color = ElementColor.Info, rounded = true) { stencilDialog.show() },
        "Stencil (load a pattern)"
    )

    /** Contextual help of the edit bar: the stencil formats and the paste rules they follow. */
    val stencilHelpButton = withTooltip(
        iconButton(Icon("question-circle"), ElementColor.Info, rounded = true) { stencilDialog.showHelp() },
        "Stencil help (formats and paste)"
    )

    /** Erases the content of the selection in the grid, then deselects (see [eraseSelection]). */
    val eraseButton = withTooltip(
        Button(page.i18n("Erase"), Icon("eraser"), color = ElementColor.Danger, rounded = true) { eraseSelection() },
        "Erase selection (Ctrl+Delete)"
    )

    val deselectButton = withTooltip(
        Button(page.i18n("Deselect"), Icon("times"), color = ElementColor.Warning, rounded = true) { clearSelection() },
        "Deselect (Ctrl+Shift+S)"
    )

    /**
     * Icon-only button whose symbol is drawn inline.
     *
     * The FontAwesome 5 solid set loaded by the project has no mirror icon (two arrows on both
     * sides of the plane they mirror), and a text label is far wider than the other buttons of
     * the bar. The SVG inherits currentColor, so the button colour still applies, and it fills
     * the same `.icon` box as the FontAwesome glyphs, so all the buttons keep the same size.
     */
    private fun svgButton(paths: String, tooltipKey: String, action: () -> Unit): Button {
        val button = Button("", Icon("circle"), color = ElementColor.Info, rounded = true) { action() }
        button.root.innerHTML = """<span class="icon is-small"><svg viewBox="0 0 24 24" """ +
            """width="1em" height="1em" fill="none" stroke="currentColor" stroke-width="2" """ +
            """stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">$paths</svg></span>"""
        return withTooltip(button, tooltipKey)
    }

    /** Double arrow on both sides of a vertical separation plane: the horizontal mirror. */
    private val flipHorizontalSvg =
        """<path d="M4 12h5.5M4 12l2.5-2.5M4 12l2.5 2.5"/>""" +
            """<path d="M20 12h-5.5M20 12l-2.5-2.5M20 12l-2.5 2.5"/>""" +
            """<path d="M12 3v18"/>"""

    /** Same symbol turned a quarter: the separation plane is horizontal. */
    private val flipVerticalSvg =
        """<path d="M12 4v5.5M12 4l-2.5 2.5M12 4l2.5 2.5"/>""" +
            """<path d="M12 20v-5.5M12 20l-2.5-2.5M12 20l2.5 2.5"/>""" +
            """<path d="M3 12h18"/>"""

    /**
     * Quarter turn of the clipboard (see [rotateClipboard]). The FontAwesome solid set of the
     * project does contain "redo", a clockwise circular arrow: no need to draw it.
     */
    val rotateButton = withTooltip(
        iconButton(Icon("redo"), ElementColor.Info, rounded = true) { rotateClipboard() },
        "Rotate 90° (Ctrl+R)"
    )

    /** Left/right mirror of the clipboard (see [flipClipboardHorizontal]). */
    val flipHorizontalButton =
        svgButton(flipHorizontalSvg, "Flip horizontal (Ctrl+F)") { flipClipboardHorizontal() }

    /** Top/bottom mirror of the clipboard (see [flipClipboardVertical]). */
    val flipVerticalButton =
        svgButton(flipVerticalSvg, "Flip vertical (Ctrl+Shift+F)") { flipClipboardVertical() }

    /**
     * Toolbar switch with its caption above it, in a column. Bulma's [Switch] draws the text
     * on the right of the input, which does not fit a compact bar where two switches sit side
     * by side: the caption is therefore a separate label over the switch, and the switch itself
     * is kept by the caller so that a grid command can flip it (AllowToricSelection...).
     */
    private fun captionedSwitch(caption: String, switch: Switch): Div {
        val captionLabel = Label(page.i18n(caption)).apply {
            root.classList.add("is-size-7")
            root.style.marginBottom = "0.15rem"
            root.style.whiteSpace = "nowrap"
        }
        // Bulma's field wrapper carries a bottom margin: the caption already spaces the switch
        switch.root.style.marginBottom = "0"
        return Div(captionLabel, switch).apply {
            root.classList.add("has-text-centered")
            root.style.marginLeft = "1rem"
            // clicking the caption toggles the switch, like a native <label for>
            switch.root.querySelector("input")?.let { input ->
                captionLabel.root.setAttribute("for", input.id)
            }
        }
    }

    /** "Toric paste" switch: when on, a paste that overflows the grid is folded on the opposite side. */
    private val toricSwitch = Switch(
        text = page.i18n("Toric paste"), checked = toricPaste,
        color = ElementColor.Info, size = Size.Small, rounded = true
    ) { _, value -> toricPaste = value }.apply {
        root.title = page.i18n("Toric paste: wrap overflowing cells on the opposite side")
    }

    /** "Overwrite ?" switch: when on, a paste replaces the visible agents in place. */
    private val overwriteSwitch = Switch(
        text = page.i18n("Overwrite ?"), checked = overwriteOnPaste,
        color = ElementColor.Warning, size = Size.Small, rounded = true
    ) { _, value -> overwriteOnPaste = value }.apply {
        root.title = page.i18n("Overwrite: replace visible agents when pasting")
    }

    /** Première ligne d'édition : copier, couper, coller, stencil et son aide. */
    private val editButtonsField = Field(addons = true).apply {
        body = listOf(
            Control(copyButton), Control(cutButton), Control(pasteButton),
            Control(stencilButton), Control(stencilHelpButton)
        )
    }

    /** Seconde ligne d'édition : supprimer, pivoter, miroirs, désélectionner. */
    private val editButtonsField2 = Field(addons = true).apply {
        body = listOf(
            Control(eraseButton),
            Control(rotateButton), Control(flipHorizontalButton), Control(flipVerticalButton),
            Control(deselectButton)
        )
    }

    /** Options de collage : deux interrupteurs seuls, alignés sur la seconde ligne. */
    private val pasteOptionsField = Div(toricSwitch, overwriteSwitch).apply {
        root.classList.add("is-flex", "is-align-items-center", "is-flex-wrap-nowrap")
        root.style.setProperty("gap", "0.65rem")
        root.style.marginLeft = "0.75rem"
        root.style.flex = "0 0 auto"
    }

    /** Bar under the drawing tools: copy, cut, paste, deselect and the paste options. */
    /**
     * Barre d'édition sur deux lignes : la première va de Copier à Stencil, la seconde de Suppr
     * aux interrupteurs de collage. Sur une seule ligne elle débordait à droite de la fenêtre.
     */
    val editToolbar = Div(
        Div(editButtonsField).apply { root.classList.add("is-flex", "is-justify-content-center") },
        Div(editButtonsField2, pasteOptionsField).apply {
            root.classList.add("is-flex", "is-justify-content-center", "is-align-items-center")
            root.style.setProperty("flex-wrap", "nowrap")
            root.style.setProperty("gap", "0.4rem")
        }
    ).apply {
        root.classList.add("centy-edit-toolbar")
        root.style.width = "max-content"
        root.style.flex = "0 0 auto"
    }

    private fun refreshEditButtons() {
        val selected = selection != null
        val filled = clipboard != null
        copyButton.disabled = !selected
        cutButton.disabled = !selected || readOnly
        pasteButton.disabled = !filled || readOnly
        // the stencil window only fills the clipboard: it is available without any selection
        stencilButton.disabled = readOnly
        stencilHelpButton.disabled = false
        eraseButton.disabled = !selected || readOnly
        // the three transformations of the extraction need a filled clipboard, nothing else
        rotateButton.disabled = !filled || readOnly
        flipHorizontalButton.disabled = !filled || readOnly
        flipVerticalButton.disabled = !filled || readOnly
        deselectButton.disabled = !selected
    }

    /** Last known pointer position and cell: the tooltip can refresh without a mouse move. */
    private var tooltipCell: Pair<Int, Int>? = null
    private var tooltipClientX = 0.0
    private var tooltipClientY = 0.0

    /** Records the cell under the mouse, then shows (or hides) the tooltip. */
    private fun updateTooltip(evt: MouseEvent, cell: Pair<Int, Int>?) {
        tooltipClientX = evt.clientX.toDouble()
        tooltipClientY = evt.clientY.toDouble()
        tooltipCell = cell
        refreshTooltip()
    }

    /**
     * Rewrites the tooltip from the current state. Called on a mouse move and after every
     * render: while the simulation runs the values under the pointer change even when the
     * mouse stays still.
     */
    fun refreshTooltip() {
        val cell = tooltipCell
        if (!valueInfo || cell == null) {
            hideTooltip()
            return
        }
        val (x, y) = cell
        val index = data.simulation.toIndex(x, y)
        val lines = mutableListOf("($x, $y)")
        // le DESSIN lit data.currentAgents (initialAgents au pas 0, agents ensuite) : l'infobulle
        // doit lire la même grille, sinon elle annonce « aucun agent » sur une case colorée
        val agentId = data.currentAgents.getOrNull(index) ?: -1
        // le type de l'agent, son âge, puis chaque propriété déclarée avec sa valeur sur la case
        val entity = if (agentId < 0) null else
            data.model.entities.getOrNull(agentId) ?: data.model.entityForId(agentId)
        lines.add(
            if (entity == null) page.i18n("No agent")
            else "${page.i18n("Agent")} : ${entity.name} ($agentId)"
        )
        if (entity != null) {
            lines.add("${page.i18n("Age")} : ${data.ageAt(index)}")
            entity.properties.forEach { property ->
                val value = data.propertyValue(index, property.name)
                lines.add("${property.name} : ${value?.readableText() ?: "—"}")
            }
        }
        val fields = data.model.fields
        if (fields.isEmpty()) lines.add(page.i18n("No field"))
        fields.forEach { field ->
            val level = data.field(field.id).getOrElse(index) { 0f }
            val name = field.name.ifBlank { "field ${field.id}" }
            lines.add("$name : ${formatLevel(level)}")
        }
        val text = lines.joinToString("\n")
        if (tooltip.root.textContent != text) tooltip.root.textContent = text
        tooltip.root.style.display = "block"

        val viewportRect = gridView.root.getBoundingClientRect()
        val width = tooltip.root.offsetWidth.toDouble()
        val height = tooltip.root.offsetHeight.toDouble()
        val left = tooltipClientX - viewportRect.left + 14.0
        val top = tooltipClientY - viewportRect.top + 14.0
        val maxLeft = max(0.0, viewportRect.width - width - 4.0)
        val maxTop = max(0.0, viewportRect.height - height - 4.0)
        tooltip.root.style.left = "${left.coerceIn(0.0, maxLeft).roundToInt()}px"
        tooltip.root.style.top = "${top.coerceIn(0.0, maxTop).roundToInt()}px"
    }

    private fun hideTooltip() {
        tooltip.root.style.display = "none"
    }

    /** Field values are in 0..1: three decimals, scientific notation for the very small ones. */
    private fun formatLevel(value: Float): String {
        val sign = if (value < 0f) "-" else ""
        val magnitude = abs(value)
        // fields are concentrations in 0..1: below this, the value is numerically nothing
        if (value == 0f || magnitude < 1e-9f) return "0"
        return if (magnitude >= 0.001f) {
            sign + (round(magnitude * 1000f) / 1000f).toString()
        } else {
            var mantissa = magnitude
            var exponent = 0
            while (mantissa < 1f && exponent > -12) {
                mantissa *= 10f
                exponent -= 1
            }
            sign + (round(mantissa * 100f) / 100f).toString() + "e" + exponent
        }
    }

    /** Turns the value tooltip on or off (driven by the switch of the Settings tab). */
    fun setValueInfo(enabled: Boolean) {
        if (valueInfo == enabled) return
        valueInfo = enabled
        if (!enabled) hideTooltip()
        render()
    }

    /** Area holding the canvas: the grid is magnified inside it and panned with the Move tool. */
    /** La grille seule : le cadre vert de la simulation s'arrête ici, avant l'édition. */
    val gridView = Div(simulationCanvas, tooltip, classes = "has-text-centered").apply {
        root.style.setProperty("overflow", "hidden")
        root.style.setProperty("position", "relative")
    }

    /**
     * Cadre unique autour du dessin et de l'édition : un seul encadré rouge, titré, pour que la
     * zone se lise d'un coup d'œil (le switch « Toric ? » appartient au collage, pas au dessin).
     */
    override val container = Div(gridView)

    private val resizeCallback: (Event) -> Unit = { layout() }

    /** A selection released outside the canvas must still be frozen. */
    private val selectionPointerUp: (Event) -> Unit = { if (selecting) finishSelection(null) }

    private val shortcutCallback: (Event) -> Unit = { handleShortcut(it) }

    init {
        installListeners()
        // the simulator starts with the state of the widgets (a freshly loaded model gets it too)
        pushEditionState()
        // first layout once the container is attached to the document
        window.setTimeout({ layout() }, 0)
        window.addEventListener("resize", resizeCallback)
        window.addEventListener("pointerup", selectionPointerUp)
        // document level, so the shortcuts also work right after a click on the canvas
        document.addEventListener("keydown", shortcutCallback)
        editToolbar.hidden = readOnly
        refreshEditButtons()
        fieldControlsReady = true
        installDrawingInputListeners()
        refreshFieldSelectors()
    }

    fun selectTool(tool: EditTool) {
        toolButtons.forEach { it.outlined = false }
        toolButtons[tool.ordinal].outlined = true
        selectedTool = tool
        display.style.cursor = if (tool == EditTool.Move) "grab" else "crosshair"
        render()
    }

    // --------------------------------------------------------------- simulation

    /** Nothing per-agent to update: the arrays are the source of truth, repaint. */
    fun oneStep(
        applied: Collection<ApplicableBehavior>,
        dead: Collection<Int>,
        render: Boolean = true,
    ) {
        applyGridCommands()
        if (render) render()
    }

    /**
     * Applies the grid commands queued by the meta-actions of the step that has just run, in
     * the order of the formula, through the very functions the user calls by hand
     * ([selectRect], [copySelection], [pasteAt], [rotateClipboard]...). The core cannot do it:
     * it knows neither the selection nor the clipboard.
     */
    private fun applyGridCommands() {
        val commands = data.drainGridCommands()
        if (commands.isEmpty()) return
        for (command in commands) {
            when (command) {
                // la sélection et le presse-papiers sont tenus par le noyau depuis que les
                // modificateurs y dessinent : ces commandes ont déjà été exécutées, la vue se
                // contente d'adopter l'état qui en résulte
                is GridCommand.Select, GridCommand.Cut, GridCommand.Copy, GridCommand.EraseSelection,
                is GridCommand.Paste, GridCommand.FlushSelection, GridCommand.Unselect,
                is GridCommand.PasteAndFlush -> Unit
                // a quarter turn is the only transformation offered by the toolbar: N of them
                is GridCommand.Rotate -> repeat(command.quarterTurns) { rotateClipboard() }
                GridCommand.FlipX -> flipClipboardHorizontal()
                GridCommand.FlipY -> flipClipboardVertical()
                is GridCommand.Show -> setEntityVisible(command.entityId, true)
                is GridCommand.Hide -> setEntityVisible(command.entityId, false)
                is GridCommand.DisplayProperty -> setDisplayPropertyFromCommand(command.name)
                is GridCommand.DisplayMask -> setDisplayMaskFromCommand(command.measureId, command.all)
                is GridCommand.DisplayGeometry -> setDisplayGeometryFromCommand(command.geometryId, command.all)
                is GridCommand.DisplayRender -> setDisplayRenderFromCommand(command.enabled, command.palette)
                // the switch commanded by the formula is flipped on the toolbar, not only in the core
                is GridCommand.AllowToricSelection -> setToricSwitch(command.enabled)
                is GridCommand.AllowOverwriting -> setOverwriteSwitch(command.enabled)
            }
        }
        adoptScriptState()
    }

    /**
     * Called after a meta-action changed the displayed property, mask, geometry or field
     * rendering: the controls of the simulation bar re-read the view state.
     */
    var onDisplayChanged: (() -> Unit)? = null

    /** Property chosen by `DisplayProperty(name)`; None clears it, an unknown name is ignored. */
    private fun setDisplayPropertyFromCommand(name: String?) {
        displayProperty = if (name == null) null else {
            if (data.model.entities.none { entity -> entity.properties.any { it.name == name } }) return
            name
        }
        onDisplayChanged?.invoke()
        render()
    }

    /** Measure mask chosen by `DisplayMask(id|None|All)`; an unknown id is ignored. */
    private fun setDisplayMaskFromCommand(measureId: Int?, all: Boolean) {
        if (all) {
            displayedMeasure = null
            displayAllMeasureMasks = true
        } else if (measureId == null) {
            displayedMeasure = null
            displayAllMeasureMasks = false
        } else {
            val measure = data.model.measures.firstOrNull { it.id == measureId } ?: return
            displayedMeasure = measure
            displayAllMeasureMasks = false
        }
        onDisplayChanged?.invoke()
        render()
    }

    /** Geometry overlay chosen by `DisplayGeometry(id|None|All)`; an unknown id is ignored. */
    private fun setDisplayGeometryFromCommand(geometryId: Int?, all: Boolean) {
        if (all) {
            displayedGeometry = null
            displayAllGeometries = true
        } else if (geometryId == null) {
            displayedGeometry = null
            displayAllGeometries = false
        } else {
            val geometry = data.model.geometries.firstOrNull { it.id == geometryId } ?: return
            displayedGeometry = geometry
            displayAllGeometries = false
        }
        onDisplayChanged?.invoke()
        render()
    }

    /** Normalized rendering chosen by `DisplayRender(enabled[, palette])`. */
    private fun setDisplayRenderFromCommand(enabled: Boolean, palette: String?) {
        if (palette != null) renderPalette = FieldPalette.fromLabel(palette)
        renderMode = enabled
        onDisplayChanged?.invoke()
        render()
    }

    /** Shows or hides the agents of type [entityId], like the "Show ?" switch of the explorer. */
    private fun setEntityVisible(entityId: Int, visible: Boolean) {
        // unknown id: silently ignored (the model may have changed since the formula was written)
        if (data.model.entities.none { it.id == entityId }) return
        val hidden = page.appContext.hiddenEntityIds
        val changed = if (visible) hidden.remove(entityId) else hidden.add(entityId)
        if (!changed) return
        // the colour table and the visibility flags are cached: rebuild them before repainting;
        // refreshVisibility also tells the explorer switches to re-read the hidden ids
        refreshVisibility()
    }

    /**
     * Called whenever the hidden agent/field ids may have changed, so the explorer switches can
     * re-read them (see [refreshVisibility] and [setEntityVisible]). Wired by the ModelController.
     */
    var onVisibilityChanged: (() -> Unit)? = null

    /** Re-applies the visibility toggles from the side panel (hidden entity types and fields). */
    fun refreshVisibility() {
        invalidateColors()
        // the hidden ids changed in the view: the core mirror used by IsVisible(id) follows
        data.hiddenEntities = page.appContext.hiddenEntityIds.toSet()
        render()
        // the switches own the ids they hide, but a meta-action can change them out of their
        // own event: they must then be told to re-read the set, otherwise they keep a stale state
        onVisibilityChanged?.invoke()
    }

    override fun refresh() = render()

    @Suppress("UNUSED_PARAMETER")
    fun refresh(force: Boolean) = render()

    fun dispose() {
        window.removeEventListener("resize", resizeCallback)
        window.removeEventListener("pointerup", selectionPointerUp)
        document.removeEventListener("keydown", shortcutCallback)
    }

    // ------------------------------------------------------------- thumbnails

    fun screenshotURL(): String = display.toDataURL("image/webp")

    fun screenshot(width: Int, height: Int): Promise<Blob> = Promise { resolve, reject ->
        display.toBlob({ blob ->
            if (blob != null) resolve(blob) else reject(IllegalStateException("empty screenshot"))
        }, "image/webp")
    }

    fun thumbnail(): Promise<Blob> = screenshot(400, 267)

    // ---------------------------------------------------------------- captures

    /**
     * Settings of the Records tab, applied by [capture]: the format, the quality and where the
     * size of the picture comes from. Set by the model controller when the tab is built and every
     * time a settings is changed, so a `Capture()` written by a model follows the interface
     * without the core knowing anything about it.
     */
    var recordingSettings: RecordingSettings = RecordingSettings()

    /**
     * Encodes the current state as a picture, following [settings], and returns it — or null when
     * the view is not laid out yet or the browser cannot encode it.
     *
     * The format is the one of the settings (JPEG, with its quality, or lossless PNG) and the size
     * follows the resolution: `Screen` encodes the displayed canvas, exactly like the first
     * captures, while `Grid` paints the grid again off screen at
     * [RecordingSettings.pixelsPerCell] pixels per cell — that is what changes the detail of the
     * picture, not the quality of the encoder.
     *
     * The encoding is synchronous on purpose: `toBlob` would hand the picture back after the next
     * step has repainted the canvas, while a `data:` URL is read at the moment of the call. Called
     * right after [render] by the run controller, this is the complete image of the step that
     * asked for a capture.
     */
    fun capture(settings: RecordingSettings = recordingSettings): Blob? = try {
        val canvas = when (settings.captureResolution) {
            CaptureResolution.Screen -> {
                if (display.width <= 0 || display.height <= 0 || cssWidth <= 0.0) return null
                display
            }
            CaptureResolution.Grid -> gridCanvas(settings.pixelsPerCell) ?: return null
        }
        val mime = settings.captureFormat.mimeType
        val url = canvas.toDataURL(mime, settings.jpegQuality)
        if (url.startsWith("data:$mime")) dataUrlToBlob(url) as Blob else null
    } catch (t: Throwable) {
        console.warn("Capture: the simulation view cannot be encoded.", t)
        null
    }

    /**
     * Paints the whole grid into a canvas that is never attached to the page, one cell being
     * [pixelsPerCell] pixels wide: the picture then has exactly `width * pixelsPerCell` by
     * `height * pixelsPerCell` pixels, whatever the size of the window.
     *
     * The canvas is measured in pixels, so [paint] gets a cell of [cellPx] pixels and no ratio at
     * all: it draws the grid `width * cellPx` units wide, and handing it the cells as its units
     * *and* the pixels per cell as its ratio used to scale the grid twice — the picture then only
     * held the top-left `1 / cellPx` of the simulation, magnified (the "zoomed capture" bug).
     *
     * The buffer and the field layers are the ones of the display, so a capture and the screen
     * never disagree about a colour; both are sized from the simulation, never from the target of
     * a capture, so painting off screen leaves nothing behind for the display. Only the editing
     * aids are left out (see [paint]).
     */
    private fun gridCanvas(pixelsPerCell: Int): HTMLCanvasElement? {
        val simulation = data.simulation
        val cellsW = simulation.width.coerceAtLeast(1)
        val cellsH = simulation.height.coerceAtLeast(1)
        val cellPx = clampPixelsPerCell(pixelsPerCell)
        val pictureWidth = cellsW * cellPx
        val pictureHeight = cellsH * cellPx
        val canvas = (document.createElement("canvas") as HTMLCanvasElement).apply {
            width = pictureWidth
            height = pictureHeight
        }
        val ctx = canvas.getContext("2d") as? CanvasRenderingContext2D ?: return null
        renderBuffer()
        // one unit is one pixel of the picture: the cell size is the only scale (see paint)
        paint(
            ctx, 1.0, pictureWidth.toDouble(), pictureHeight.toDouble(),
            cellPx.toDouble(), 0.0, 0.0, aids = false
        )
        return canvas
    }
}

/**
 * Decodes a `data:` URL into a Blob, in ES5 JavaScript: the synchronous counterpart of
 * `canvas.toBlob`, used by [SimulatorViewController.capture].
 */
private val dataUrlToBlob: dynamic = js("""
function (dataUrl) {
    var comma = dataUrl.indexOf(',');
    var header = dataUrl.substring(0, comma);
    var binary = window.atob(dataUrl.substring(comma + 1));
    var length = binary.length;
    var bytes = new Uint8Array(length);
    for (var i = 0; i < length; i++) {
        bytes[i] = binary.charCodeAt(i);
    }
    var mime = header.substring(header.indexOf(':') + 1, header.indexOf(';'));
    return new Blob([bytes], { type: mime });
}
""")
