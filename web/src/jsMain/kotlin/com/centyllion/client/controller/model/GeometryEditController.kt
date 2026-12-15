package com.centyllion.client.controller.model

import bulma.*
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
            onUpdate(old, new, this@GeometryEditController)
        }
        refresh()
    }

    override var context: GrainModel by observable(initialContext) { _, old, new -> if (old != new) refresh() }
    override var readOnly: Boolean by observable(false) { _, _, new -> nameController.readOnly = new }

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
            if (text.trim().replace(',', '.').toDoubleOrNull() == null) page.i18n("An integer is expected") else null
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
        page.i18n("%0 boundary", 1), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val (w, h) = grid()
        val shape = MeasureShape.Rect(0, 0, min(9, w - 1).coerceAtLeast(0), min(9, h - 1).coerceAtLeast(0))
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

    /** Une forme : type (liste), champs x, y, w, h, r, mode Add/Sub, monter/descendre, supprimer. */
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
                "rect" -> MeasureShape.Rect(nx, ny, nx + 4, ny + 4, mode)
                "circle" -> MeasureShape.Circle(nx, ny, 3, mode)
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
            center = listOf(BField(Control(modeSelect), *fields.toTypedArray(), grouped = true)),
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

    private fun problems(): String = buildList { data.diagnose(context, page.appContext.locale, this) }
        .joinToString("\n") { it.message }

    init { renderBoundaries() }

    override val container = editorBox(
        page.i18n("Geometry"), "vector-square",
        HorizontalField(Label(page.i18n("Name")), nameController.container, BField(Control(Label("id = ${data.id}")))),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        Level(left = listOf(SubTitle(page.i18n("Boundaries"))), right = listOf(addBoundaryButton), mobile = true),
        boundariesRows,
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        descriptionController.refresh()
        val text = problems()
        problemsLabel.text = text
        problemsLabel.root.style.display = if (text.isEmpty()) "none" else ""
    }
}
