package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.blockSeparator
import com.centyllion.client.controller.utils.blockTitle
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.BoundaryAtom
import com.centyllion.model.BoundaryFieldMode
import com.centyllion.model.BoundaryPredicates
import com.centyllion.model.BoundaryTarget
import com.centyllion.model.Geometry
import com.centyllion.model.EntityModel
import com.centyllion.model.MeasureShape
import com.centyllion.model.MeasureShapeMode
import com.centyllion.model.Operator
import com.centyllion.model.diagnose
import com.centyllion.model.validateBoundaryPredicate
import kotlin.math.abs
import kotlinx.browser.document
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.events.Event
import kotlin.math.min
import kotlin.properties.Delegates.observable
import bulma.Field as BField

/**
 * Éditeur d'une géométrie : son identité, son masque (une liste de formes) et sa table de cibles
 * — un seul comportement pour les agents, un seul pour les champs, valables pour tout le masque.
 * Voir GEOMETRY.md. Compose comme l'éditeur de mesure : les lignes ne sont réécrites qu'à l'ajout
 * et à la suppression, chaque saisie relit l'élément courant du modèle.
 */
class GeometryEditController(
    initialData: Geometry,
    initialContext: EntityModel,
    val page: BulmaPage,
    expertMode: Boolean = false,
    val gridSize: () -> Pair<Int, Int> = { 10 to 10 },
    var onUpdate: (old: Geometry, new: Geometry, controller: GeometryEditController) -> Unit = { _, _, _ -> }
) : Controller<Geometry, EntityModel, Div> {

    /** Mode normal : lignes graphiques ; mode expert : formule (GEOMETRY.md §3). */
    var expertMode: Boolean by observable(expertMode) { _, old, new ->
        if (old != new) renderRows()
    }

    override var data: Geometry by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            enabledSwitch.checked = new.enabled
            onUpdate(old, new, this@GeometryEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new -> if (old != new) refresh() }
    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        addShapeButton.disabled = new
        addAgentButton.disabled = new
        addFieldButton.disabled = new
        enabledSwitch.disabled = new
        renderRows()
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

    private fun update(geometry: Geometry, render: Boolean = false) {
        val changed = geometry != data
        data = geometry
        if (render && changed) renderRows()
    }

    private fun renderRows() {
        shapesRows.body = data.shapes.mapIndexed { i, shape -> shapeRow(i, shape) }
        targetsRows.body = data.targets.mapIndexed { t, target -> targetRow(t, target) }
    }

    // ------------------------------------------------------------------ masque

    private val shapesRows = Div()

    val addShapeButton = Button(
        page.i18n("Shape"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val (w, h) = grid()
        update(data.copy(shapes = data.shapes + MeasureShape.Point(w / 2, h / 2)), render = true)
    }

    /**
     * Une forme : type (liste), champs x, y, w, h, r, mode Add/Sub, interrupteur Fill (rectangle
     * et cercle seulement : plein ou contour, contour par défaut), monter/descendre, supprimer.
     */
    private fun shapeRow(sIndex: Int, shape: MeasureShape): BulmaElement {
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
            val current = data.shapes.getOrNull(sIndex) ?: return@Select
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
            update(data.copy(shapes = data.shapes.toMutableList().also { it[sIndex] = converted }), render = true)
        }
        val modeSelect = Select(
            listOf(Option(page.i18n("Add mode"), "add"), Option(page.i18n("Sub mode"), "sub")).let { opts ->
                if (shape.mode == MeasureShapeMode.ADD) opts else opts.reversed()
            }, rounded = true
        ) { _: Event, sel: List<Option> ->
            val sub = sel.firstOrNull()?.value == "sub"
            val mode = if (sub) MeasureShapeMode.SUB else MeasureShapeMode.ADD
            update(data.copy(shapes = data.shapes.toMutableList().also { list ->
                list[sIndex] = when (val sh = list[sIndex]) {
                    is MeasureShape.Point -> sh.copy(mode = mode)
                    is MeasureShape.Line -> sh.copy(mode = mode)
                    is MeasureShape.Rect -> sh.copy(mode = mode)
                    is MeasureShape.Circle -> sh.copy(mode = mode)
                    is MeasureShape.Stencil -> sh.copy(mode = mode)
                }
            }))
        }
        fun setShape(transform: (MeasureShape) -> MeasureShape) =
            update(data.copy(shapes = data.shapes.toMutableList().also { it[sIndex] = transform(it[sIndex]) }))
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
        val up = iconButton(Icon("arrow-up", Size.Small), ElementColor.Info, true, size = Size.Small) { moveShape(sIndex, -1) }
        val down = iconButton(Icon("arrow-down", Size.Small), ElementColor.Info, true, size = Size.Small) { moveShape(sIndex, 1) }
        val remove = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(shapes = data.shapes.filterIndexed { i, _ -> i != sIndex }), render = true)
        }
        up.disabled = readOnly || sIndex == 0
        down.disabled = readOnly || sIndex == data.shapes.lastIndex
        return Level(
            left = listOf(typeSelect),
            center = listOfNotNull(
                BField(Control(modeSelect), *fields.toTypedArray(), grouped = true),
                fillSwitch?.let { BField(it) }
            ),
            right = listOf(up, down, remove), mobile = true
        )
    }

    private fun moveShape(sIndex: Int, step: Int) {
        val target = sIndex + step
        if (sIndex !in data.shapes.indices || target !in data.shapes.indices) return
        val list = data.shapes.toMutableList()
        val x = list[sIndex]; list[sIndex] = list[target]; list[target] = x
        update(data.copy(shapes = list), render = true)
    }

    // ------------------------------------------------------------------ cibles

    private val targetsRows = Div()

    val addAgentButton = Button("agent", Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
        update(data.copy(targets = data.targets + BoundaryTarget.Agent()), render = true)
    }

    val addFieldButton = Button("field", Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
        update(data.copy(targets = data.targets + BoundaryTarget.Field()), render = true)
    }

    /** Une cible : agent (type ou tous, fermé/ouvert) ou champ (champ ou tous, N/T/D, valeur). */
    private fun targetRow(tIndex: Int, target: BoundaryTarget): BulmaElement {
        fun setTarget(transform: (BoundaryTarget) -> BoundaryTarget) =
            update(data.copy(targets = data.targets.toMutableList().also { it[tIndex] = transform(it[tIndex]) }))
        val remove = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(targets = data.targets.filterIndexed { i, _ -> i != tIndex }), render = true)
        }
        val up = iconButton(Icon("arrow-up", Size.Small), ElementColor.Info, true, size = Size.Small) { moveTarget(tIndex, -1) }
        val down = iconButton(Icon("arrow-down", Size.Small), ElementColor.Info, true, size = Size.Small) { moveTarget(tIndex, 1) }
        up.disabled = readOnly || tIndex == 0
        down.disabled = readOnly || tIndex == data.targets.lastIndex
        val entities = context.entities
        val fields = context.fields
        return when (target) {
            is BoundaryTarget.Agent -> {
                val options = listOf(Option(page.i18n("All"), "")) + entities.map { Option("${it.label()} (${it.id})", "${it.id}") }
                val current = target.entity?.toString() ?: ""
                val ordered = listOf(options.first { it.value == current }) + options.filter { it.value != current }
                val entitySelect = Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value ?: return@Select
                    setTarget { BoundaryTarget.Agent(entity = v.toIntOrNull(), open = (it as BoundaryTarget.Agent).open, predicate = (it as BoundaryTarget.Agent).predicate) }
                }
                val openSelect = Select(
                    listOf(Option(page.i18n("Opened"), "open"), Option(page.i18n("Closed"), "closed")).let {
                        if (target.open) it else it.reversed()
                    }, rounded = true
                ) { _: Event, sel: List<Option> ->
                    val open = sel.firstOrNull()?.value == "open"
                    setTarget { BoundaryTarget.Agent(entity = (it as BoundaryTarget.Agent).entity, open = open, predicate = (it as BoundaryTarget.Agent).predicate) }
                }
                Column(
                    Level(left = listOf(Label("agent")), center = listOf(BField(Control(entitySelect), Control(openSelect), grouped = true)), right = listOf(up, down, remove), mobile = true),
                    predicateEditor(target) { text ->
                        update(data.copy(targets = data.targets.toMutableList().also { list ->
                            list[tIndex] = (list[tIndex] as BoundaryTarget.Agent).copy(predicate = text)
                        }), render = true)
                    }
                )
            }
            is BoundaryTarget.Field -> {
                val options = listOf(Option(page.i18n("All"), "")) + fields.map { Option("${it.label()} (${it.id})", "${it.id}") }
                val current = target.field?.toString() ?: ""
                val ordered = listOf(options.first { it.value == current }) + options.filter { it.value != current }
                val fieldSelect = Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value ?: return@Select
                    setTarget { BoundaryTarget.Field(field = v.toIntOrNull(), mode = (it as BoundaryTarget.Field).mode, value = (it as BoundaryTarget.Field).value, predicate = (it as BoundaryTarget.Field).predicate) }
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
                    setTarget { BoundaryTarget.Field(field = (it as BoundaryTarget.Field).field, mode = mode, value = (it as BoundaryTarget.Field).value, predicate = (it as BoundaryTarget.Field).predicate) }
                }
                val valueField = floatField(target.value ?: 0.0, "value") { v ->
                    setTarget { BoundaryTarget.Field(field = (it as BoundaryTarget.Field).field, mode = (it as BoundaryTarget.Field).mode, value = v, predicate = (it as BoundaryTarget.Field).predicate) }
                }
                Column(
                    Level(
                        left = listOf(Label("field")),
                        center = listOf(BField(Control(fieldSelect), Control(modeSelect), valueField.container, grouped = true)),
                        right = listOf(up, down, remove), mobile = true
                    ),
                    predicateEditor(target) { text ->
                        update(data.copy(targets = data.targets.toMutableList().also { list ->
                            list[tIndex] = (list[tIndex] as BoundaryTarget.Field).copy(predicate = text)
                        }), render = true)
                    }
                )
            }
        }
    }

    private fun numberText(value: Double): String =
        if (value % 1.0 == 0.0 && abs(value) < 1e15) value.toLong().toString() else value.toString()

    private fun operatorSelect(current: Operator, onChange: (Operator) -> Unit): Select {
        val all = listOf(
            Operator.LessThan to "<", Operator.LessThanOrEquals to "<=",
            Operator.Equals to "==", Operator.NotEquals to "!=",
            Operator.GreaterThan to ">", Operator.GreaterThanOrEquals to ">=",
        )
        val ordered = listOf(all.first { it.first == current }) + all.filter { it.first != current }
        return Select(ordered.map { (_, label) -> Option(label, label) }, rounded = true) { _: Event, sel: List<Option> ->
            val label = sel.firstOrNull()?.value ?: return@Select
            onChange(all.first { it.second == label }.first)
        }
    }

    /**
     * Prédicat d'une cible (GEOMETRY.md §3). En mode normal, des lignes graphiques : `get("masse")
     * < 20` pour un agent, `field(1) > 0.66` pour un champ — la formule stockée est réécrite à
     * chaque changement ; en mode expert, la formule elle-même. Une formule qui n'est pas une
     * conjonction de lignes n'est affichée qu'en lecture : elle s'édite en mode expert.
     */
    private fun predicateEditor(target: BoundaryTarget, onPredicate: (String) -> Unit): BulmaElement {
        val text = when (target) {
            is BoundaryTarget.Agent -> target.predicate
            is BoundaryTarget.Field -> target.predicate
        }
        val label = Label(page.i18n("Predicate")).apply { root.classList.add("has-text-weight-bold") }
        val block = Div().apply {
            root.style.marginTop = "0.25rem"
            root.style.marginBottom = "0.25rem"
        }
        if (expertMode) {
            val formula = EditableStringController(
                text, page.i18n("Predicate"),
                isValid = { value ->
                    if (value.isBlank()) null
                    else validateBoundaryPredicate(value, context.entities.map { it.id }.toSet(), context.variables)
                }
            ) { _, new, _ -> onPredicate(new) }
            formula.readOnly = readOnly
            block.body = listOf(HorizontalField(label, formula.container))
            return block
        }
        val atoms = BoundaryPredicates.fromFormula(text)
        if (atoms == null) {
            val shown = Label(text).apply { root.style.whiteSpace = "pre-line" }
            val note = p(page.i18n("This predicate is not a conjunction of lines (||, !, arithmetic or another call): it can be edited in expert mode only."))
            note.root.classList.add("is-size-7", "has-text-grey")
            block.body = listOf(Div(Level(left = listOf(label), center = listOf(shown))), note)
            return block
        }
        val rows = Div()
        val add = Button(page.i18n("Add predicate"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
            val atom = if (target is BoundaryTarget.Agent) {
                val name = context.entities.flatMap { entity -> entity.properties.map { it.name } }.firstOrNull() ?: "age"
                BoundaryAtom(property = name, op = Operator.LessThan, constant = 0.0)
            } else {
                BoundaryAtom(field = context.fields.firstOrNull()?.id ?: 0, op = Operator.GreaterThan, constant = 0.0)
            }
            onPredicate(BoundaryPredicates.toFormula(atoms + atom))
        }
        add.disabled = readOnly
        fun atomRow(index: Int, atom: BoundaryAtom): BulmaElement {
            fun change(transform: (BoundaryAtom) -> BoundaryAtom) {
                val list = atoms.toMutableList()
                list[index] = transform(atom)
                onPredicate(BoundaryPredicates.toFormula(list))
            }
            val head: Select = if (atom.property != null) {
                val names = (context.entities.flatMap { entity -> entity.properties.map { it.name } } + "age").distinct()
                val options = names.map { Option(it, it) }
                val current = atom.property ?: ""
                val complete = if (current in names) options else listOf(Option(current, current)) + options
                val ordered = listOf(complete.first { it.value == current }) + complete.filter { it.value != current }
                Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value ?: return@Select
                    change { it.copy(property = v, field = null) }
                }
            } else {
                val options = context.fields.map { Option("${it.label()} (${it.id})", "${it.id}") }
                val current = atom.field?.toString() ?: ""
                val ordered = (if (current.isNotEmpty()) listOf(Option(current, current)) + options.filter { it.value != current } else options)
                Select(ordered, rounded = true) { _: Event, sel: List<Option> ->
                    val v = sel.firstOrNull()?.value?.toIntOrNull() ?: return@Select
                    change { it.copy(field = v, property = null) }
                }
            }
            val opSelect = operatorSelect(atom.op) { op -> change { it.copy(op = op) } }
            val valueField = EditableStringController(
                numberText(atom.constant), "value", columns = 4,
                isValid = { t ->
                    if (t.trim().replace(',', '.').toDoubleOrNull() == null) page.i18n("A number is expected") else null
                }
            ) { _, new, _ ->
                new.trim().replace(',', '.').toDoubleOrNull()?.let { v -> change { it.copy(constant = v) } }
            }
            valueField.readOnly = readOnly
            val erase = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
                onPredicate(BoundaryPredicates.toFormula(atoms.filterIndexed { i, _ -> i != index }))
            }
            return Level(
                center = listOf(BField(Control(head), Control(opSelect), valueField.container, grouped = true)),
                right = listOf(erase), mobile = true
            )
        }
        rows.body = atoms.mapIndexed { index, atom -> atomRow(index, atom) }
        block.body = listOf(Level(left = listOf(label), right = listOf(add), mobile = true), rows)
        return block
    }

    /** Échange la cible [tIndex] avec sa voisine : la dernière ligne qui correspond l'emporte. */
    private fun moveTarget(tIndex: Int, step: Int) {
        val target = tIndex + step
        if (tIndex !in data.targets.indices || target !in data.targets.indices) return
        val list = data.targets.toMutableList()
        val moved = list[tIndex]; list[tIndex] = list[target]; list[target] = moved
        update(data.copy(targets = list), render = true)
    }

    private val problemsLabel = Label("").apply {
        root.style.color = "#f14668"
        root.style.whiteSpace = "pre-line"
    }

    private fun problems(): String = buildList { data.diagnose(context, page.appContext.locale, this) }
        .joinToString("\n") { it.message }

    // ------------------------------------------------------------------ aperçu

    private val preview: HTMLCanvasElement = document.createElement("canvas") as HTMLCanvasElement

    private val previewCaption = Label("").apply {
        root.classList.add("is-size-7", "has-text-grey")
    }

    /**
     * Dessine le masque de la géométrie (repli Add/Sub de ses formes) sur la grille réelle, de la
     * même façon que l'aperçu d'une mesure.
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
            if (data.shapes.size == 1) page.i18n("%0 shape", data.shapes.size)
            else page.i18n("%0 shapes", data.shapes.size)
    }

    private val previewWrapper = HtmlWrapper(preview)

    // ------------------------------------------------------------------ aide

    private fun helpLine(name: String, description: String, example: String? = null) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(if (example == null) description else "$description, par exemple %0".replace("%0", example)),
    )

    private val help = Section(
        p("Une géométrie pose des parois n'importe où dans la grille : son masque de cases, et une seule table de cibles pour tout ce masque — ce qu'elle fait des agents (par type, ou tous) et des champs (par champ, ou tous). Un type fermé ne peut ni entrer sur une case-frontière ni en sortir — un agent qui s'y trouve déjà reste immobile ; un type ouvert la traverse ; les champs y voient une paroi."),
        Table(
            body = listOf(
                helpLine(page.i18n("Geometry"), "L'élément de modèle édité ici : un nom, une description, un commutateur Active, un masque et des cibles."),
                helpLine(page.i18n("Mask"), "Les formes de la géométrie (mêmes formes que les mesures), repliées dans l'ordre : Add pose la case, Sub la retire."),
                helpLine(page.i18n("Boundary conditions"), "La table de cibles, valable pour tout le masque. La dernière cible nommée qui correspond l'emporte ; ce qui n'est pas nommé est imperméable des deux côtés."),
                helpLine("agent", "Un type d'agent (ou tous) : Ouvert le laisse passer, Fermé le bloque. Avec un prédicat, la ligne donne cet état là où il est vrai et l'état opposé ailleurs : Fermé avec le prédicat get(\"masse\") >= 16 bloque les agents de masse >= 16 et laisse passer les autres — le miroir exact de Ouvert avec get(\"masse\") < 16."),
                helpLine("field", "Un champ (ou tous) : N aucun flux, T transparent, D valeur imposée (la case est un ghost maintenu à cette valeur)."),
                helpLine(page.i18n("Order"), "La table se parcourt de haut en bas ; pour un agent, la dernière ligne dont le type correspond décide (son prédicat vrai : son état ; faux : l'état opposé), et ce qu'aucune ligne ne nomme reste fermé (agents) ou Neumann (champs). Une ligne suffit donc : agent / tous / Fermé avec get(\"masse\") >= 16 laisse passer les autres ; la dernière ligne d'un même type l'emporte (boutons monter/descendre)."),
                helpLine(page.i18n("Predicate"), "Facultatif. Mode normal : des lignes graphiques en conjonction — propriété de l'agent (ou champ) <op> valeur ; mode expert : la formule elle-même, get(\"masse\") < 20 && get(\"age\") > 10 pour un agent, field(1) > 0.66 pour un champ. get(P, nom) lit une variable globale. Vrai : la ligne donne son état ; faux : l'état opposé (Ouvert <-> Fermé pour un agent, Neumann <-> transparent pour un champ ; Dirichlet ne s'applique que là où le prédicat est vrai). Vide : la ligne s'applique partout. Pour un agent, la formule se lit sur sa case ; pour un champ, sur la case-frontière. Refusés : count(), countEmpty(), onAgent(), age(n), rand(), tests d'état ; en cas de naissance sur une case vide, get(\"propriété\") lit la valeur par défaut du type et get(\"age\") son âge initial."),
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
                helpLine("Add / Sub", "Une forme ajoute ses cases au masque de la géométrie ou les en retire (un disque en retrait perce un trou dans un rectangle plein) ; l'ordre de la liste décide (boutons monter/descendre)"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle("Priorité et recouvrements"),
        p("Pour des comportements différents selon l'endroit ou le type, on pose plusieurs géométries. Si deux géométries actives se recouvrent avec des conditions différentes, la plus basse dans l'explorateur l'emporte ; le diagnostic signale le recouvrement. Une géométrie éteinte rend ses cases ordinaires."),
        SubTitle("Modificateurs"),
        p("Set(G, id, ON|OFF) allume ou éteint la géométrie ; IsActive(G, id) lit son état ; SetBoundary(G, id, champ, N|T|D[, valeur]) change l'état d'un champ sur la géométrie en cours de route (effacé au rewind)."),
        SubTitle("Superposition"),
        p("La liste Géométrie de la barre d'affichage de la simulation teinte en orange les cases-frontières de la géométrie choisie."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Geometries"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    init {
        renderRows()
        // le diagnostic et l'aperçu s'affichent dès l'ouverture, sans attendre une première saisie
        refresh()
    }

    override val container = editorBox(
        page.i18n("Geometry"), "vector-square",
        blockTitle(page.i18n("Informations")),
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("id = ${data.id}"))),
            BField(Control(helpButton()))
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        blockSeparator(),
        blockTitle(page.i18n("Mask")),
        Level(right = listOf(addShapeButton), mobile = true),
        shapesRows,
        blockSeparator(),
        blockTitle(page.i18n("Boundary conditions")),
        Level(right = listOf(addAgentButton, addFieldButton), mobile = true),
        targetsRows,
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
