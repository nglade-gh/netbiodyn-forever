package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Boundary
import com.centyllion.model.BoundaryFieldMode
import com.centyllion.model.BoundaryTarget
import com.centyllion.model.Geometry
import com.centyllion.model.GrainModel
import com.centyllion.model.MeasureShape
import com.centyllion.model.MeasureShapeMode
import com.centyllion.model.diagnose
import kotlinx.browser.document
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.events.Event
import kotlin.math.min
import kotlin.properties.Delegates.observable
import bulma.Field as BField

/**
 * Éditeur d'une géométrie : son identité, et ses boundaries (masque de formes + table de cibles).
 * Voir GEOMETRY.md. Compose comme l'éditeur de mesure : les lignes ne sont réécrites qu'à l'ajout
 * et à la suppression, chaque saisie relit l'élément courant du modèle.
 */
class GeometryEditController(
    initialData: Geometry,
    initialContext: GrainModel,
    val page: BulmaPage,
    val gridSize: () -> Pair<Int, Int> = { 10 to 10 },
    var onUpdate: (old: Geometry, new: Geometry, controller: GeometryEditController) -> Unit = { _, _, _ -> }
) : Controller<Geometry, GrainModel, Div> {

    override var data: Geometry by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            enabledSwitch.checked = new.enabled
            onUpdate(old, new, this@GeometryEditController)
        }
        refresh()
    }

    override var context: GrainModel by observable(initialContext) { _, old, new -> if (old != new) refresh() }
    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        addBoundaryButton.disabled = new
        enabledSwitch.disabled = new
    }

    /** Allumée ou éteinte : une géométrie éteinte rend ses cases au domaine (GEOMETRY.md §4). */
    val enabledSwitch = Switch(
        page.i18n("Active"), checked = data.enabled, rounded = true, outlined = true
    ) { _, checked -> this.data = this.data.copy(enabled = checked) }

    val nameController = EditableStringController(data.name, page.i18n("Name")) { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    private fun grid(): Pair<Int, Int> = gridSize().let { (w, h) -> if (w > 0 && h > 0) w to h else 10 to 10 }

    private fun intField(value: Int, placeHolder: String, onChange: (Int) -> Unit) =
        EditableStringController("$value", placeHolder, columns = 4, isValid = { text ->
            if (text.trim().toIntOrNull() == null) page.i18n("An integer is expected") else null
        }) { _, new, _ -> new.trim().toIntOrNull()?.let(onChange) }

    private fun floatField(value: Double, placeHolder: String, onChange: (Double) -> Unit) =
        EditableStringController("$value", placeHolder, columns = 4, isValid = { text ->
            if (text.trim().replace(',', '.').toDoubleOrNull() == null) page.i18n("A number is expected") else null
        }) { _, new, _ -> new.trim().replace(',', '.').toDoubleOrNull()?.let(onChange) }

    /** Remplace la boundary [index] par le résultat de [transform] appliqué à sa valeur courante. */
    private fun editBoundary(index: Int, render: Boolean = false, transform: (Boundary) -> Boundary) {
        val list = data.boundaries.toMutableList()
        val current = list.getOrNull(index) ?: return
        val updated = transform(current)
        if (updated == current) return
        list[index] = updated
        update(data.copy(boundaries = list), render)
    }

    private fun update(geometry: Geometry, renderBoundaries: Boolean = false) {
        val changed = geometry != data
        data = geometry
        if (renderBoundaries && changed) renderBoundaries()
    }

    private val boundariesRows = Div()
    private fun renderBoundaries() {
        boundariesRows.body = data.boundaries.mapIndexed { i, b -> boundaryBlock(i, b) }
    }

    private val addBoundaryButton = Button(
        page.i18n("Boundary"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val (w, h) = grid()
        // vide par défaut : un mur est un contour, pas un bloc plein
        val shape = MeasureShape.Rect(
            0, 0, min(9, w - 1).coerceAtLeast(0), min(9, h - 1).coerceAtLeast(0), fill = false
        )
        update(data.copy(boundaries = data.boundaries + Boundary(shapes = listOf(shape))), renderBoundaries = true)
    }

    private fun boundaryBlock(index: Int, boundary: Boundary): BulmaElement {
        val name = EditableStringController(boundary.name, page.i18n("Name"), columns = 12) { _, new, _ ->
            editBoundary(index) { it.copy(name = new) }
        }
        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(boundaries = data.boundaries.filterIndexed { i, _ -> i != index }), true)
        }
        val header = Level(
            left = listOf(BField(name.container)),
            right = listOf(delete), mobile = true
        )
        val shapes = boundary.shapes.mapIndexed { s, shape -> shapeRow(index, s, shape) }
        val addShape = Button(page.i18n("Shape"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
            val (w, h) = grid()
            val shape = MeasureShape.Point(w / 2, h / 2)
            editBoundary(index, true) { it.copy(shapes = it.shapes + shape) }
        }
        val targets = boundary.targets.mapIndexed { t, target -> targetRow(index, t, target) }
        val addAgent = Button("agent", Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
            editBoundary(index, true) { it.copy(targets = it.targets + BoundaryTarget.Agent()) }
        }
        val addField = Button("field", Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
            editBoundary(index, true) { it.copy(targets = it.targets + BoundaryTarget.Field()) }
        }
        return Div(
            Box(
                header,
                Div(*shapes.toTypedArray()),
                BField(Control(addShape)),
                Div(*targets.toTypedArray()),
                BField(Control(addAgent), Control(addField), grouped = true)
            )
        )
    }

    /**
     * Une forme : type (liste), champs x, y, w, h, r, mode Add/Sub, interrupteur Fill (rectangle
     * et cercle seulement : plein ou contour, contour par défaut), monter/descendre, supprimer.
     */
    private fun shapeRow(bIndex: Int, sIndex: Int, shape: MeasureShape): BulmaElement {
        val kinds = listOf("point" to "Point", "line" to "Line", "rect" to "Rectangle", "circle" to "Circle", "stencil" to "Stencil")
        val currentKind = when (shape) {
            is MeasureShape.Point -> "point"
            is MeasureShape.Line -> "line"
            is MeasureShape.Rect -> "rect"
            is MeasureShape.Circle -> "circle"
            is MeasureShape.Stencil -> "stencil"
        }
        val ordered = listOf(currentKind) + kinds.map { it.first }.filter { it != currentKind }
        val typeSelect = Select(ordered.map { k -> Option(page.i18n(kinds.first { it.first == k }.second), k) }, rounded = true) { _: Event, sel: List<Option> ->
            val chosen = sel.firstOrNull()?.value ?: return@Select
            val current = data.boundaries.getOrNull(bIndex)?.shapes?.getOrNull(sIndex) ?: return@Select
            val mode = current.mode
            val nx = when (current) {
                is MeasureShape.Point -> current.x
                is MeasureShape.Line -> current.x
                is MeasureShape.Rect -> min(current.x1, current.x2)
                is MeasureShape.Circle -> current.cx
                is MeasureShape.Stencil -> current.x
            }
            val ny = when (current) {
                is MeasureShape.Point -> current.y
                is MeasureShape.Line -> current.y
                is MeasureShape.Rect -> min(current.y1, current.y2)
                is MeasureShape.Circle -> current.cy
                is MeasureShape.Stencil -> current.y
            }
            val converted: MeasureShape = when (chosen) {
                "point" -> MeasureShape.Point(nx, ny, mode)
                "line" -> MeasureShape.Line(nx, ny, 4, 0, mode)
                "rect" -> MeasureShape.Rect(nx, ny, nx + 4, ny + 4, mode, fill = false)
                "circle" -> MeasureShape.Circle(nx, ny, 3, mode, fill = false)
                else -> MeasureShape.Stencil(nx, ny, "O.O", mode)
            }
            editBoundary(bIndex, true) { boundary ->
                boundary.copy(shapes = boundary.shapes.toMutableList().also { it[sIndex] = converted })
            }
        }
        val modeSelect = Select(
            listOf(Option(page.i18n("Add mode"), "add"), Option(page.i18n("Sub mode"), "sub")).let { opts ->
                if (shape.mode == MeasureShapeMode.ADD) opts else opts.reversed()
            }, rounded = true
        ) { _: Event, sel: List<Option> ->
            val sub = sel.firstOrNull()?.value == "sub"
            val mode = if (sub) MeasureShapeMode.SUB else MeasureShapeMode.ADD
            editBoundary(bIndex) { boundary ->
                boundary.copy(shapes = boundary.shapes.toMutableList().also { list ->
                    list[sIndex] = when (val sh = list[sIndex]) {
                        is MeasureShape.Point -> sh.copy(mode = mode)
                        is MeasureShape.Line -> sh.copy(mode = mode)
                        is MeasureShape.Rect -> sh.copy(mode = mode)
                        is MeasureShape.Circle -> sh.copy(mode = mode)
                        is MeasureShape.Stencil -> sh.copy(mode = mode)
                    }
                })
            }
        }
        fun setShape(transform: (MeasureShape) -> MeasureShape) = editBoundary(bIndex) { boundary ->
            boundary.copy(shapes = boundary.shapes.toMutableList().also { it[sIndex] = transform(it[sIndex]) })
        }
        // plein ou vide : le rectangle et le disque seulement ; vide par défaut à la création
        val fillSwitch: Switch? = when (shape) {
            is MeasureShape.Rect -> Switch(
                page.i18n("Fill"), checked = shape.fill, rounded = true, outlined = true, size = Size.Small
            ) { _, checked -> setShape { (it as MeasureShape.Rect).copy(fill = checked) } }
            is MeasureShape.Circle -> Switch(
                page.i18n("Fill"), checked = shape.fill, rounded = true, outlined = true, size = Size.Small
            ) { _, checked -> setShape { (it as MeasureShape.Circle).copy(fill = checked) } }
            else -> null
        }
        fillSwitch?.let { it.disabled = readOnly }
        val fields: List<FieldElement> = when (shape) {
            is MeasureShape.Point -> listOf(
                intField(shape.x, "x") { v -> setShape { (it as MeasureShape.Point).copy(x = v) } }.container,
                intField(shape.y, "y") { v -> setShape { (it as MeasureShape.Point).copy(y = v) } }.container,
            )
            is MeasureShape.Line -> listOf(
                intField(shape.x, "x") { v -> setShape { (it as MeasureShape.Line).copy(x = v) } }.container,
                intField(shape.y, "y") { v -> setShape { (it as MeasureShape.Line).copy(y = v) } }.container,
                intField(shape.w, "w") { v -> setShape { (it as MeasureShape.Line).copy(w = v) } }.container,
                intField(shape.h, "h") { v -> setShape { (it as MeasureShape.Line).copy(h = v) } }.container,
            )
            is MeasureShape.Rect -> {
                val left = min(shape.x1, shape.x2); val top = min(shape.y1, shape.y2)
                listOf(
                    intField(left, "x") { v -> setShape { s -> val r = s as MeasureShape.Rect; r.copy(x1 = v, x2 = v + (maxOf(r.x1, r.x2) - left) ) } }.container,
                    intField(top, "y") { v -> setShape { s -> val r = s as MeasureShape.Rect; r.copy(y1 = v, y2 = v + (maxOf(r.y1, r.y2) - top) ) } }.container,
                    intField(maxOf(shape.x1, shape.x2) - left + 1, "w") { v -> setShape { s -> val r = s as MeasureShape.Rect; r.copy(x2 = left + v - 1) } }.container,
                    intField(maxOf(shape.y1, shape.y2) - top + 1, "h") { v -> setShape { s -> val r = s as MeasureShape.Rect; r.copy(y2 = top + v - 1) } }.container,
                )
            }
            is MeasureShape.Circle -> listOf(
                intField(shape.cx, "x") { v -> setShape { (it as MeasureShape.Circle).copy(cx = v) } }.container,
                intField(shape.cy, "y") { v -> setShape { (it as MeasureShape.Circle).copy(cy = v) } }.container,
                intField(shape.radius, page.i18n("Radius")) { v -> setShape { (it as MeasureShape.Circle).copy(radius = v) } }.container,
            )
            is MeasureShape.Stencil -> listOf(
                intField(shape.x, "x") { v -> setShape { (it as MeasureShape.Stencil).copy(x = v) } }.container,
                intField(shape.y, "y") { v -> setShape { (it as MeasureShape.Stencil).copy(y = v) } }.container,
                EditableStringController(shape.text, page.i18n("Stencil text"), columns = 10) { _, new, _ ->
                    setShape { (it as MeasureShape.Stencil).copy(text = new) }
                }.container,
            )
        }
        val up = iconButton(Icon("arrow-up", Size.Small), ElementColor.Info, true, size = Size.Small) { moveShape(bIndex, sIndex, -1) }
        val down = iconButton(Icon("arrow-down", Size.Small), ElementColor.Info, true, size = Size.Small) { moveShape(bIndex, sIndex, 1) }
        val remove = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            editBoundary(bIndex, true) { it.copy(shapes = it.shapes.filterIndexed { i, _ -> i != sIndex }) }
        }
        up.disabled = readOnly || sIndex == 0
        down.disabled = readOnly || sIndex == shape0Last(bIndex)
        return Level(
            left = listOf(typeSelect),
            center = listOfNotNull(
                BField(Control(modeSelect), *fields.toTypedArray(), grouped = true),
                fillSwitch?.let { BField(it) }
            ),
            right = listOf(up, down, remove), mobile = true
        )
    }

    private fun shape0Last(bIndex: Int): Int = (data.boundaries.getOrNull(bIndex)?.shapes?.size ?: 1) - 1

    private fun moveShape(bIndex: Int, sIndex: Int, step: Int) {
        editBoundary(bIndex, true) { boundary ->
            val target = sIndex + step
            if (sIndex !in boundary.shapes.indices || target !in boundary.shapes.indices) return@editBoundary boundary
            val list = boundary.shapes.toMutableList()
            val x = list[sIndex]; list[sIndex] = list[target]; list[target] = x
            boundary.copy(shapes = list)
        }
    }

    /** Une cible : agent (type ou tous, fermé/ouvert) ou champ (champ ou tous, N/T/D, valeur). */
    private fun targetRow(bIndex: Int, tIndex: Int, target: BoundaryTarget): BulmaElement {
        fun setTarget(transform: (BoundaryTarget) -> BoundaryTarget) = editBoundary(bIndex) { boundary ->
            boundary.copy(targets = boundary.targets.toMutableList().also { it[tIndex] = transform(it[tIndex]) })
        }
        val remove = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            editBoundary(bIndex, true) { it.copy(targets = it.targets.filterIndexed { i, _ -> i != tIndex }) }
        }
        val grains = context.grains
        val fields = context.fields
        return when (target) {
            is BoundaryTarget.Agent -> {
                val options = listOf(Option(page.i18n("All"), "")) + grains.map { Option("${it.label()} (${it.id})", "${it.id}") }
                val current = target.grain?.toString() ?: ""
                val ordered = listOf(options.first { it.value == current }) + options.filter { it.value != current }
                val grainSelect = Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value ?: return@Select
                    setTarget { BoundaryTarget.Agent(grain = v.toIntOrNull(), open = (it as BoundaryTarget.Agent).open) }
                }
                val openSelect = Select(
                    listOf(Option(page.i18n("Open"), "open"), Option(page.i18n("Closed"), "closed")).let {
                        if (target.open) it else it.reversed()
                    }, rounded = true
                ) { _: Event, sel: List<Option> ->
                    val open = sel.firstOrNull()?.value == "open"
                    setTarget { BoundaryTarget.Agent(grain = (it as BoundaryTarget.Agent).grain, open = open) }
                }
                Level(left = listOf(Label("agent")), center = listOf(BField(Control(grainSelect), Control(openSelect), grouped = true)), right = listOf(remove), mobile = true)
            }
            is BoundaryTarget.Field -> {
                val options = listOf(Option(page.i18n("All"), "")) + fields.map { Option("${it.label()} (${it.id})", "${it.id}") }
                val current = target.field?.toString() ?: ""
                val ordered = listOf(options.first { it.value == current }) + options.filter { it.value != current }
                val fieldSelect = Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value ?: return@Select
                    setTarget { BoundaryTarget.Field(field = v.toIntOrNull(), mode = (it as BoundaryTarget.Field).mode, value = (it as BoundaryTarget.Field).value) }
                }
                val labels = mapOf("n" to "N", "t" to "T", "d" to "D")
                val modeCode = when (target.mode) {
                    BoundaryFieldMode.NEUMANN -> "n"
                    BoundaryFieldMode.TRANSPARENT -> "t"
                    BoundaryFieldMode.DIRICHLET -> "d"
                }
                val orderedModes = listOf(modeCode) + listOf("n", "t", "d").filter { it != modeCode }
                val modeSelect = Select(orderedModes.map { Option(labels.getValue(it), it) }, rounded = true) { _: Event, sel: List<Option> ->
                    val code = sel.firstOrNull()?.value ?: return@Select
                    val mode = when (code) {
                        "n" -> BoundaryFieldMode.NEUMANN
                        "t" -> BoundaryFieldMode.TRANSPARENT
                        else -> BoundaryFieldMode.DIRICHLET
                    }
                    setTarget { BoundaryTarget.Field(field = (it as BoundaryTarget.Field).field, mode = mode, value = (it as BoundaryTarget.Field).value) }
                }
                val valueField = floatField(target.value ?: 0.0, "value") { v ->
                    setTarget { BoundaryTarget.Field(field = (it as BoundaryTarget.Field).field, mode = (it as BoundaryTarget.Field).mode, value = v) }
                }
                Level(
                    left = listOf(Label("field")),
                    center = listOf(BField(Control(fieldSelect), Control(modeSelect), valueField.container, grouped = true)),
                    right = listOf(remove), mobile = true
                )
            }
        }
    }

    private val problemsLabel = Label("").apply {
        root.style.color = "#f14668"
        root.style.whiteSpace = "pre-line"
    }

    private fun problems(): String {
        val (w, h) = grid()
        return buildList { data.diagnose(context, page.appContext.locale, this, w, h) }
            .joinToString("\n") { it.message }
    }

    // ------------------------------------------------------------------ aperçu

    private val preview: HTMLCanvasElement = document.createElement("canvas") as HTMLCanvasElement

    private val previewCaption = Label("").apply {
        root.classList.add("is-size-7", "has-text-grey")
    }

    /**
     * Dessine le masque de la géométrie (l'union de ses boundaries, telles que le repli Add/Sub
     * les compose) sur la grille réelle, de la même façon que l'aperçu d'une mesure.
     */
    private fun drawPreview() {
        val (width, height) = grid()
        val scale = min(PREVIEW_WIDTH / width, PREVIEW_HEIGHT / height)
        val drawnWidth = (scale * width).toInt().coerceAtLeast(1)
        val drawnHeight = (scale * height).toInt().coerceAtLeast(1)
        preview.width = drawnWidth + 2 * PREVIEW_PADDING
        preview.height = drawnHeight + 2 * PREVIEW_PADDING
        preview.style.width = "${preview.width}px"
        preview.style.borderRadius = "4px"

        val ctx = preview.getContext("2d") as? CanvasRenderingContext2D ?: return
        ctx.clearRect(0.0, 0.0, preview.width.toDouble(), preview.height.toDouble())
        ctx.fillStyle = "#f4f6fa"
        ctx.fillRect(PREVIEW_PADDING.toDouble(), PREVIEW_PADDING.toDouble(), drawnWidth.toDouble(), drawnHeight.toDouble())
        ctx.strokeStyle = "#c3c9d6"
        ctx.lineWidth = 1.0
        ctx.strokeRect(
            PREVIEW_PADDING.toDouble() + 0.5, PREVIEW_PADDING.toDouble() + 0.5,
            drawnWidth.toDouble() - 1, drawnHeight.toDouble() - 1
        )

        val mask = data.mask(width, height)
        ctx.fillStyle = "rgba(235, 140, 30, 0.55)"
        val cellWidth = drawnWidth.toDouble() / width
        val cellHeight = drawnHeight.toDouble() / height
        for (y in 0 until height) {
            var column = 0
            while (column < width) {
                if (!mask[y * width + column]) {
                    column += 1
                    continue
                }
                val start = column
                while (column < width && mask[y * width + column]) column += 1
                ctx.fillRect(
                    PREVIEW_PADDING + start * cellWidth,
                    PREVIEW_PADDING + y * cellHeight,
                    (column - start) * cellWidth,
                    cellHeight
                )
            }
        }

        previewCaption.text = page.i18n("Preview on the %0 × %1 grid", width, height) + " — " +
            if (data.boundaries.size == 1) page.i18n("%0 boundary", data.boundaries.size)
            else page.i18n("%0 boundaries", data.boundaries.size)
    }

    private val previewWrapper = HtmlWrapper(preview)

    // ------------------------------------------------------------------ aide

    private fun helpLine(name: String, description: String, example: String? = null) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(if (example == null) description else "$description, par exemple %0".replace("%0", example)),
    )

    private val help = Section(
        p("Une géométrie pose des parois n'importe où dans la grille : un type fermé ne peut ni entrer sur une case-frontière ni en sortir — un agent qui s'y trouve déjà reste immobile — ; un type ouvert la traverse ; les champs y voient une paroi."),
        Table(
            body = listOf(
                helpLine(page.i18n("Geometry"), "L'élément de modèle édité ici : un nom, une description et des boundaries."),
                helpLine(page.i18n("Boundary"), "Un masque de cases (mêmes formes que les mesures) et sa table de cibles. Une case couverte par aucune cible est imperméable pour tout, des deux côtés."),
                helpLine(page.i18n("Targets"), "Ce que la boundary fait d'un agent ou d'un champ. La dernière cible nommée qui correspond l'emporte ; sans cible correspondante, la règle par défaut s'applique."),
                helpLine("agent", "Un type d'agent (ou tous) : Open le laisse passer, Closed le bloque."),
                helpLine("field", "Un champ (ou tous) : N aucun flux, T transparent, D valeur imposée (la case est un ghost maintenu à cette valeur)."),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Shapes")),
        Table(
            body = listOf(
                helpLine("point", "Une case : x, y"),
                helpLine("line", "De (x, y) à (x + w, y + h) : w et h sont les déplacements"),
                helpLine("stencil", "Un motif (texte .cells, RLE ou matrice) posé en x, y : ses cases pleines sont des cases-frontières"),
                helpLine("rectangle", "x, y : coin ; w, h : largeur et hauteur en cases. Vide par défaut (son contour) ; l'interrupteur Fill le donne plein"),
                helpLine("circle", "x, y : centre ; r : rayon. Vide par défaut (son anneau) ; l'interrupteur Fill le donne plein"),
                helpLine("Add / Sub", "Une forme ajoute ses cases au masque de la géométrie ou les en retire ; le repli traverse les boundaries dans l'ordre (un disque en retrait perce un trou dans un rectangle plein, même depuis une boundary séparée) ; l'ordre des listes décide (boutons monter/descendre)"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle("Priorité et recouvrements"),
        p("Si deux boundaries couvrent la même case, la dernière de la liste l'emporte (boundaries dans l'ordre, géométries dans l'ordre) ; le diagnostic signale le recouvrement. Une géométrie éteinte rend ses cases ordinaires."),
        SubTitle("Modificateurs"),
        p("Set(G, id, ON|OFF) allume ou éteint la géométrie ; IsActive(G, id) lit son état ; SetBoundary(G, id, champ, N|T|D[, valeur]) change l'état d'un champ pour toutes les boundaries de la géométrie (effacé au rewind)."),
        SubTitle("Superposition"),
        p("La liste Géométrie de la barre d'affichage de la simulation teinte en orange les cases-frontières de la géométrie choisie."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Geometries"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    init {
        renderBoundaries()
        // le diagnostic et l'aperçu s'affichent dès l'ouverture, sans attendre une première saisie
        refresh()
    }

    override val container = editorBox(
        page.i18n("Geometry"), "vector-square",
        HorizontalField(Label(page.i18n("Name")), nameController.container, BField(Control(Label("id = ${data.id}")))),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        Level(left = listOf(SubTitle(page.i18n("Boundaries"))), right = listOf(helpButton(), addBoundaryButton), mobile = true),
        boundariesRows,
        Div(previewWrapper, previewCaption),
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        descriptionController.refresh()
        val text = problems()
        problemsLabel.text = text
        problemsLabel.root.style.display = if (text.isEmpty()) "none" else ""
        drawPreview()
    }

    private companion object {
        /** Largeur maximale de l'aperçu, en pixels. */
        const val PREVIEW_WIDTH = 260.0

        /** Hauteur maximale de l'aperçu, en pixels. */
        const val PREVIEW_HEIGHT = 150.0

        /** Marge autour de la grille dans l'aperçu, en pixels. */
        const val PREVIEW_PADDING = 6
    }
}
