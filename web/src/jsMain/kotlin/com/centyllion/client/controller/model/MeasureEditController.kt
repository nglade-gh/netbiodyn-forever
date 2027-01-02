package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.blockSeparator
import com.centyllion.client.controller.utils.blockTitle
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.controller.utils.multiLineStringController
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.AGE_PROPERTY
import com.centyllion.model.EntityModel
import com.centyllion.model.Measure
import com.centyllion.model.MeasureOperation
import com.centyllion.model.MeasureProperty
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
 * Éditeur d'une mesure : son identité, les formes de son capteur, ses propriétés de mesure.
 *
 * Règles de composition, reprises de l'éditeur des propriétés d'agent :
 * - les lignes (formes, propriétés) ne sont **réécrites** qu'à l'ajout et à la suppression : une
 *   saisie en cours ne perd donc ni le curseur ni le focus ;
 * - chaque champ numérique valide à la frappe et refuse le reste avec un message, sans écrire de
 *   valeur fausse dans le modèle ;
 * - les erreurs du modèle sont affichées en bas, calculées par `Measure.diagnose` — le même
 *   diagnostic que le tableau des problèmes, pour qu'il n'y ait qu'une seule vérité.
 *
 * L'aperçu dessine les formes sur la grille réelle : c'est la seule façon de voir qu'un cercle est
 * hors de la grille ou qu'un rectangle est dégénéré avant de lancer une simulation.
 */
class MeasureEditController(
    initialData: Measure,
    initialContext: EntityModel,
    val page: BulmaPage,
    /** Dimensions de la grille de simulation, lues à chaque rafraîchissement (elles changent). */
    val gridSize: () -> Pair<Int, Int> = { 10 to 10 },
    var onUpdate: (old: Measure, new: Measure, controller: MeasureEditController) -> Unit = { _, _, _ -> }
) : Controller<Measure, EntityModel, Div> {

    override var data: Measure by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            cadenceController.data = "${new.cadence}"
            enabledSwitch.checked = new.enabled
            onUpdate(old, new, this@MeasureEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        cadenceController.readOnly = new
        enabledSwitch.disabled = new
        addPointButton.disabled = new
        addLineButton.disabled = new
        addStencilButton.disabled = new
        addRectButton.disabled = new
        addCircleButton.disabled = new
        addPropertyButton.disabled = new
    }

    // ------------------------------------------------------------------ identité

    /** Allumée ou éteinte : une mesure éteinte cesse d'échantillonner (Set(S, id, OFF)). */
    val enabledSwitch = Switch(
        page.i18n("Active"), checked = data.enabled, rounded = true, outlined = true
    ) { _, checked -> this.data = this.data.copy(enabled = checked) }

    val nameController = EditableStringController(data.name, page.i18n("Name")) { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    val cadenceController = EditableStringController(
        "${data.cadence}", page.i18n("Cadence"), columns = 4,
        isValid = { text ->
            val value = text.trim().toIntOrNull()
            when {
                value == null -> page.i18n("An integer is expected")
                value < 1 -> page.i18n("The cadence must be at least one step")
                else -> null
            }
        }
    ) { _, new, _ ->
        new.trim().toIntOrNull()?.takeIf { it >= 1 }?.let { this.data = this.data.copy(cadence = it) }
    }

    // ------------------------------------------------------------------ formes du capteur

    private val shapesRows = Div()

    private fun addShape(shape: MeasureShape) =
        update(data.copy(shapes = data.shapes + shape), renderShapes = true)

    private val addPointButton = Button(
        page.i18n("Point"), Icon("dot-circle"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) { addShape(defaultPoint()) }

    private val addLineButton = Button(
        page.i18n("Line"), Icon("slash"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) { addShape(defaultLine()) }

    private val addStencilButton = Button(
        page.i18n("Stencil"), Icon("th"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) { addShape(defaultStencil()) }

    val addRectButton = Button(
        page.i18n("Rectangle"), Icon("square"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) { addShape(defaultRect()) }

    private val addCircleButton = Button(
        page.i18n("Circle"), Icon("circle"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) { addShape(defaultCircle()) }

    /** Un point au centre de la grille. */
    private fun defaultPoint(): MeasureShape.Point {
        val (width, height) = grid()
        return MeasureShape.Point(width / 2, height / 2)
    }

    /** Une ligne : les dix premières cases de la première ligne, ramenées dans la grille. */
    private fun defaultLine(): MeasureShape.Line {
        val (width, _) = grid()
        return MeasureShape.Line(0, 0, min(9, width - 1).coerceAtLeast(0), 0)
    }

    /** Un motif de trois cases en ligne : visible tout de suite, et modifiable. */
    private fun defaultStencil(): MeasureShape.Stencil = MeasureShape.Stencil(0, 0, "O.O")

    /**
     * Rectangle proposé : les dix premières cases en haut à gauche, ramenées dans la grille. Une
     * forme neuve doit être visible et non dégénérée, sinon elle ressemble à une erreur.
     */
    private fun defaultRect(): MeasureShape.Rect {
        val (width, height) = grid()
        return MeasureShape.Rect(0, 0, min(9, width - 1).coerceAtLeast(0), min(9, height - 1).coerceAtLeast(0))
    }

    private fun defaultCircle(): MeasureShape.Circle {
        val (width, height) = grid()
        val radius = min(3, min(width, height) / 2).coerceAtLeast(1)
        return MeasureShape.Circle(width / 2, height / 2, radius)
    }

    /** Les cinq formes du capteur, dans l'ordre de la liste déroulante. */
    private enum class ShapeKind(val label: String) {
        POINT("Point"), LINE("Line"), STENCIL("Stencil"), RECT("Rectangle"), CIRCLE("Circle");

        companion object {
            fun of(shape: MeasureShape): ShapeKind = when (shape) {
                is MeasureShape.Point -> POINT
                is MeasureShape.Line -> LINE
                is MeasureShape.Stencil -> STENCIL
                is MeasureShape.Rect -> RECT
                is MeasureShape.Circle -> CIRCLE
            }
        }
    }

    /** Le choix courant en tête, comme les autres menus de l'application. */
    private fun shapeKindOptions(current: ShapeKind): List<Option> =
        (listOf(current) + ShapeKind.entries.filter { it != current })
            .map { Option(page.i18n(it.label), it.name.lowercase()) }

    private fun modeOptions(current: MeasureShapeMode): List<Option> {
        val add = Option(page.i18n("Add mode"), "add")
        val sub = Option(page.i18n("Sub mode"), "sub")
        return if (current == MeasureShapeMode.ADD) listOf(add, sub) else listOf(sub, add)
    }

    /** Change le mode d'une forme sans toucher à ses autres champs. */
    private fun withMode(shape: MeasureShape, mode: MeasureShapeMode): MeasureShape = when (shape) {
        is MeasureShape.Point -> shape.copy(mode = mode)
        is MeasureShape.Line -> shape.copy(mode = mode)
        is MeasureShape.Stencil -> shape.copy(mode = mode)
        is MeasureShape.Rect -> shape.copy(mode = mode)
        is MeasureShape.Circle -> shape.copy(mode = mode)
    }

    /**
     * Cadre englobant d'une forme dans la grille : `left, top, width, height`. Il se lit sur le
     * masque d'une forme seule, donc il vaut pour toutes les formes, stencil et ligne compris.
     */
    private fun shapeBounds(shape: MeasureShape): IntArray {
        val (width, height) = grid()
        val mask = BooleanArray(width * height)
        shape.forEachCell(width, height) { index -> mask[index] = true }
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (!mask[y * width + x]) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < 0) return intArrayOf(0, 0, 1, 1)
        return intArrayOf(left, top, right - left + 1, bottom - top + 1)
    }

    /** Un motif plein de w × h cases, proposé quand on transforme une forme en stencil. */
    private fun blockStencil(width: Int, height: Int): String =
        List(height.coerceAtLeast(1)) { "O".repeat(width.coerceAtLeast(1)) }.joinToString("\n")

    /** Passe une forme d'un type à un autre en gardant sa place, son cadre et son mode. */
    private fun convertShape(shape: MeasureShape, kind: ShapeKind): MeasureShape {
        val bounds = shapeBounds(shape)
        val x = bounds[0]
        val y = bounds[1]
        val w = bounds[2]
        val h = bounds[3]
        val mode = shape.mode
        return when (kind) {
            ShapeKind.POINT -> MeasureShape.Point(x, y, mode)
            ShapeKind.LINE -> MeasureShape.Line(x, y, w - 1, h - 1, mode)
            ShapeKind.STENCIL -> MeasureShape.Stencil(
                x, y, (shape as? MeasureShape.Stencil)?.text ?: blockStencil(w, h), mode
            )
            ShapeKind.RECT -> MeasureShape.Rect(x, y, x + w - 1, y + h - 1, mode)
            ShapeKind.CIRCLE -> MeasureShape.Circle(x + w / 2, y + h / 2, maxOf(1, min(w, h) / 2), mode)
        }
    }

    private fun grid(): Pair<Int, Int> = gridSize().let { (width, height) ->
        if (width > 0 && height > 0) width to height else 10 to 10
    }

    /**
     * Champ entier d'une forme : il n'écrit dans le modèle qu'une valeur parsable, et refuse le
     * reste avec un message (une saisie invalide revient à sa valeur au moment de quitter le champ).
     */
    private fun intField(value: Int, placeHolder: String, onChange: (Int) -> Unit) =
        EditableStringController(
            "$value", placeHolder, columns = 4,
            isValid = { text ->
                if (text.trim().toIntOrNull() == null) page.i18n("An integer is expected") else null
            }
        ) { _, new, _ -> new.trim().toIntOrNull()?.let(onChange) }

    private fun renderShapes() {
        shapesRows.body = data.shapes.mapIndexed { index, shape -> shapeRow(index, shape) }
    }

    private fun shapeRow(index: Int, shape: MeasureShape): BulmaElement {
        val kind = ShapeKind.of(shape)
        val typeSelect = Select(shapeKindOptions(kind), rounded = true) { _: Event, selected: List<Option> ->
            val chosen = ShapeKind.entries.firstOrNull { it.name.lowercase() == selected.firstOrNull()?.value }
            val current = data.shapes.getOrNull(index)
            if (chosen != null && current != null && chosen != ShapeKind.of(current)) {
                // la ligne change de nature : elle est reconstruite avec ses nouveaux champs
                editShape(index, renderShapes = true) { convertShape(it, chosen) }
            }
        }
        typeSelect.disabled = readOnly

        val modeSelect = Select(modeOptions(shape.mode), rounded = true) { _: Event, selected: List<Option> ->
            val chosen = if (selected.firstOrNull()?.value == "sub") MeasureShapeMode.SUB else MeasureShapeMode.ADD
            val current = data.shapes.getOrNull(index)
            if (current != null && chosen != current.mode) editShape(index) { withMode(it, chosen) }
        }
        modeSelect.disabled = readOnly

        // chaque saisie relit la forme **courante** dans le modèle : deux champs de la même ligne
        // édités l'un après l'autre ne doivent pas se défaire mutuellement (la ligne n'est pas
        // reconstruite à chaque frappe)
        val fields: List<FieldElement> = when (shape) {
            is MeasureShape.Point -> listOf(
                intField(shape.x, "x") { value -> editShape(index) { (it as MeasureShape.Point).copy(x = value) } }.container,
                intField(shape.y, "y") { value -> editShape(index) { (it as MeasureShape.Point).copy(y = value) } }.container,
            )

            is MeasureShape.Line -> listOf(
                intField(shape.x, "x") { value -> editShape(index) { (it as MeasureShape.Line).copy(x = value) } }.container,
                intField(shape.y, "y") { value -> editShape(index) { (it as MeasureShape.Line).copy(y = value) } }.container,
                intField(shape.w, "w") { value -> editShape(index) { (it as MeasureShape.Line).copy(w = value) } }.container,
                intField(shape.h, "h") { value -> editShape(index) { (it as MeasureShape.Line).copy(h = value) } }.container,
            )

            is MeasureShape.Stencil -> listOf(
                intField(shape.x, "x") { value -> editShape(index) { (it as MeasureShape.Stencil).copy(x = value) } }.container,
                intField(shape.y, "y") { value -> editShape(index) { (it as MeasureShape.Stencil).copy(y = value) } }.container,
                multiLineStringController(
                    shape.text, page.i18n("Stencil text"), readOnly = readOnly, rows = 3, columns = 10
                ) { _, new, _ ->
                    editShape(index) { (it as MeasureShape.Stencil).copy(text = new) }
                }.container,
            )

            is MeasureShape.Rect -> {
                val left = min(shape.x1, shape.x2)
                val top = min(shape.y1, shape.y2)
                val width = maxOf(shape.x1, shape.x2) - left + 1
                val height = maxOf(shape.y1, shape.y2) - top + 1
                listOf(
                    intField(left, "x") { value -> editShape(index) { rectWith(it as MeasureShape.Rect, x = value) } }.container,
                    intField(top, "y") { value -> editShape(index) { rectWith(it as MeasureShape.Rect, y = value) } }.container,
                    intField(width, "w") { value -> editShape(index) { rectWith(it as MeasureShape.Rect, w = value) } }.container,
                    intField(height, "h") { value -> editShape(index) { rectWith(it as MeasureShape.Rect, h = value) } }.container,
                )
            }

            is MeasureShape.Circle -> listOf(
                intField(shape.cx, "x") { value -> editShape(index) { (it as MeasureShape.Circle).copy(cx = value) } }.container,
                intField(shape.cy, "y") { value -> editShape(index) { (it as MeasureShape.Circle).copy(cy = value) } }.container,
                intField(shape.radius, page.i18n("Radius")) { value ->
                    editShape(index) { (it as MeasureShape.Circle).copy(radius = value) }
                }.container,
            )
        }

        val moveUp = iconButton(Icon("arrow-up", Size.Small), ElementColor.Info, true, size = Size.Small) {
            moveShape(index, -1)
        }
        moveUp.disabled = readOnly || index == 0
        val moveDown = iconButton(Icon("arrow-down", Size.Small), ElementColor.Info, true, size = Size.Small) {
            moveShape(index, 1)
        }
        moveDown.disabled = readOnly || index == data.shapes.lastIndex
        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(shapes = data.shapes.filterIndexed { i, _ -> i != index }), renderShapes = true)
        }
        delete.disabled = readOnly

        typeSelect.root.style.flex = "none"
        modeSelect.root.style.flex = "none"
        return Level(
            left = listOf(typeSelect),
            center = listOf(BField(Control(modeSelect), *fields.toTypedArray(), grouped = true)),
            right = listOf(moveUp, moveDown, delete),
            mobile = true
        )
    }

    /**
     * Rectangle avec un coin ou une taille changée : `x, y` est le coin haut-gauche, `w, h` la
     * largeur et la hauteur en cases (w = 1 est une colonne).
     */
    private fun rectWith(shape: MeasureShape.Rect, x: Int? = null, y: Int? = null, w: Int? = null, h: Int? = null): MeasureShape.Rect {
        val left = min(shape.x1, shape.x2)
        val top = min(shape.y1, shape.y2)
        val right = maxOf(shape.x1, shape.x2)
        val bottom = maxOf(shape.y1, shape.y2)
        val newLeft = x ?: left
        val newTop = y ?: top
        val newWidth = (w ?: (right - left + 1)).coerceAtLeast(1)
        val newHeight = (h ?: (bottom - top + 1)).coerceAtLeast(1)
        return shape.copy(x1 = newLeft, y1 = newTop, x2 = newLeft + newWidth - 1, y2 = newTop + newHeight - 1)
    }

    /** Monte (-1) ou descend (+1) une forme : l'ordre décide de l'effet d'un retrait (Add/Sub). */
    private fun moveShape(index: Int, step: Int) {
        val target = index + step
        if (index !in data.shapes.indices || target !in data.shapes.indices) return
        val shapes = data.shapes.toMutableList()
        val moved = shapes[index]
        shapes[index] = shapes[target]
        shapes[target] = moved
        update(data.copy(shapes = shapes), renderShapes = true)
    }

    /**
     * Applique [transform] à la forme [index] **telle qu'elle est dans le modèle**, et non telle
     * qu'elle était à la construction de la ligne.
     */
    private fun editShape(index: Int, renderShapes: Boolean = false, transform: (MeasureShape) -> MeasureShape) {
        val shapes = data.shapes.toMutableList()
        val current = shapes.getOrNull(index) ?: return
        val updated = transform(current)
        if (updated == current) return
        shapes[index] = updated
        update(data.copy(shapes = shapes), renderShapes = renderShapes)
    }

    // ------------------------------------------------------------------ propriétés de mesure

    private val propertiesRows = Div()

    val addPropertyButton = Button(
        page.i18n("Add a sensor property"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val property = MeasureProperty(
            name = freePropertyName(),
            operation = MeasureOperation.COUNT,
            // un type d'agent est obligatoire pour un compte : on propose le premier, plutôt que
            // de créer une propriété que le diagnostic refuserait aussitôt
            entity = context.entities.firstOrNull()?.id
        )
        update(data.copy(properties = data.properties + property), renderProperties = true)
    }

    private fun freePropertyName(): String {
        var index = data.properties.size + 1
        while (data.properties.any { it.name == "p$index" }) index += 1
        return "p$index"
    }

    private fun renderProperties() {
        propertiesRows.body = data.properties.mapIndexed { index, property -> propertyRow(index, property) }
    }

    private fun propertyRow(index: Int, property: MeasureProperty): BulmaElement {
        val name = EditableStringController(property.name, page.i18n("Name"), columns = 12) { _, new, _ ->
            editProperty(index) { it.copy(name = new) }
        }
        name.readOnly = readOnly

        // le choix courant est en tête : c'est le motif maison pour qu'un menu affiche sa valeur
        // sans dépendre de selectedIndex (voir l'éditeur des propriétés d'agent)
        val operation = Select(
            operationOptions(property.operation),
            rounded = true
        ) { _: Event, selected: List<Option> ->
            val chosen = MeasureOperation.entries.firstOrNull { it.name == selected.firstOrNull()?.value }
            val current = data.properties.getOrNull(index)
            if (chosen != null && current != null && chosen != current.operation) {
                // l'argument change de nature : la propriété repart avec un argument valide pour
                // la nouvelle opération, et la ligne est reconstruite avec le bon contrôle
                editProperty(index, renderProperties = true) {
                    when (chosen) {
                        MeasureOperation.AREA ->
                            it.copy(operation = chosen, entity = null, property = null)

                        MeasureOperation.COUNT, MeasureOperation.DENSITY -> it.copy(
                            operation = chosen,
                            entity = it.entity ?: context.entities.firstOrNull()?.id,
                            property = null
                        )

                        else -> it.copy(
                            operation = chosen,
                            entity = null,
                            property = it.property ?: agentPropertyNames().firstOrNull()
                        )
                    }
                }
            }
        }
        operation.disabled = readOnly

        val argument: FieldElement = when (property.operation) {
            MeasureOperation.AREA -> BField(Label("—").apply {
                root.classList.add("has-text-grey")
            })

            MeasureOperation.COUNT, MeasureOperation.DENSITY -> entitySelect(property) { entity ->
                editProperty(index) { it.copy(entity = entity) }
            }

            else -> agentPropertySelect(property) { name ->
                editProperty(index) { it.copy(property = name) }
            }
        }

        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(properties = data.properties.filterIndexed { i, _ -> i != index }), renderProperties = true)
        }
        delete.disabled = readOnly

        // largeurs fixes : sans elles, chaque ligne se dimensionne sur son contenu et la colonne
        // des croix ne s'aligne pas
        name.container.root.style.flex = "none"
        name.container.root.style.width = "10rem"
        operation.root.style.flex = "none"
        argument.root.style.flex = "none"
        argument.root.style.width = "12rem"

        return Level(
            center = listOf(BField(name.container, Control(operation), argument, grouped = true)),
            right = listOf(delete),
            mobile = true
        )
    }

    /** Menu des types d'agents du modèle, pour `count` et `density`. */
    private fun entitySelect(property: MeasureProperty, onChange: (Int?) -> Unit): FieldElement {
        val entities = context.entities
        if (entities.isEmpty()) {
            return BField(Label(page.i18n("No agent type")).apply { root.classList.add("has-text-danger") })
        }
        val current = entities.firstOrNull { it.id == property.entity } ?: entities.first()
        val ordered = listOf(current) + entities.filter { it.id != current.id }
        val select = Select(
            ordered.map { Option("${it.label()} (${it.id})", "${it.id}") },
            rounded = true
        ) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.toIntOrNull()?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    /** Menu des propriétés d'agent déclarées, pour `sum`, `mean`, `min` et `max`. */
    private fun agentPropertySelect(property: MeasureProperty, onChange: (String?) -> Unit): FieldElement {
        val names = agentPropertyNames()
        if (names.isEmpty()) {
            return BField(Label(page.i18n("No agent property")).apply { root.classList.add("has-text-danger") })
        }
        val current = property.property?.takeIf { it in names } ?: names.first()
        val ordered = listOf(current) + names.filter { it != current }
        val select = Select(
            ordered.map { Option(it, it) },
            rounded = true
        ) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    /** Le choix courant en tête, comme le menu des types de propriété d'agent. */
    private fun operationOptions(current: MeasureOperation): List<Option> =
        (listOf(current) + MeasureOperation.entries.filter { it != current })
            .map { Option(operationLabel(it), it.name) }

    /** Les propriétés d'agent que les agrégats peuvent lire : celles déclarées, plus `age`. */
    private fun agentPropertyNames(): List<String> =
        (context.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct() + AGE_PROPERTY).distinct()

    /**
     * Applique [transform] à la propriété [index] **telle qu'elle est dans le modèle**.
     *
     * La ligne n'est reconstruite qu'à l'ajout, à la suppression et au changement d'opération :
     * lire l'instance capturée à la construction ferait perdre la saisie précédente de la même
     * ligne (renommer puis changer d'argument ramènerait l'ancien nom).
     */
    private fun editProperty(index: Int, renderProperties: Boolean = false, transform: (MeasureProperty) -> MeasureProperty) {
        val properties = data.properties.toMutableList()
        val current = properties.getOrNull(index) ?: return
        val updated = transform(current)
        if (updated == current) return
        properties[index] = updated
        update(data.copy(properties = properties), renderProperties = renderProperties)
    }

    /**
     * Écrit la mesure dans le modèle. Les lignes ne sont réécrites que si [renderShapes] ou
     * [renderProperties] le demandent : une saisie ne doit pas reconstruire son propre champ.
     */
    private fun update(
        measure: Measure,
        renderShapes: Boolean = false,
        renderProperties: Boolean = false
    ) {
        val changed = measure != data
        data = measure
        if (renderShapes && changed) this.renderShapes()
        if (renderProperties && changed) this.renderProperties()
        if (renderShapes || renderProperties) drawPreview()
    }

    private fun operationLabel(operation: MeasureOperation): String = page.i18n(
        when (operation) {
            MeasureOperation.COUNT -> "count"
            MeasureOperation.DENSITY -> "density"
            MeasureOperation.SUM -> "sum"
            MeasureOperation.MEAN -> "mean"
            MeasureOperation.MIN -> "minimum"
            MeasureOperation.MAX -> "maximum"
            MeasureOperation.AREA -> "area"
        }
    )

    // ------------------------------------------------------------------ aperçu

    private val preview: HTMLCanvasElement = document.createElement("canvas") as HTMLCanvasElement

    private val previewCaption = Label("").apply {
        root.classList.add("is-size-7", "has-text-grey")
    }

    /**
     * Dessine les formes sur la grille réelle. Les formes sont tracées géométriquement (pas case
     * par case) : un aperçu de grille 200 × 200 ne doit pas coûter 40 000 rectangles.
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
        // la grille, pour situer le capteur
        ctx.fillStyle = "#f4f6fa"
        ctx.fillRect(PREVIEW_PADDING.toDouble(), PREVIEW_PADDING.toDouble(), drawnWidth.toDouble(), drawnHeight.toDouble())
        ctx.strokeStyle = "#c3c9d6"
        ctx.lineWidth = 1.0
        ctx.strokeRect(
            PREVIEW_PADDING.toDouble() + 0.5, PREVIEW_PADDING.toDouble() + 0.5,
            drawnWidth.toDouble() - 1, drawnHeight.toDouble() - 1
        )

        // le masque de design, tel que le repli des formes le compose : Add pose la case, Sub la
        // retire. Peint par plages horizontales : une grille large ne coûte pas un rectangle par case.
        val mask = data.designMask(width, height)
        ctx.fillStyle = "rgba(50, 115, 220, 0.45)"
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

    private fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(description),
    )

    private val help = Section(
        p("Une mesure observe un capteur et conserve ses valeurs ; elle n'agit jamais sur la simulation."),
        Table(
            body = listOf(
                helpLine(page.i18n("Sensor"), "L'élément de modèle édité ici : un nom, une cadence, un capteur et des propriétés de mesure"),
                helpLine(page.i18n("Mask"), "Le masque : les cases captées par les formes, repliées dans l'ordre de la liste — une forme en mode retrait retire ce que les formes précédentes ont posé"),
                helpLine(page.i18n("Sensor property"), "Une valeur calculée sur le capteur : compte, densité, somme, moyenne, minimum, maximum, surface"),
                helpLine(page.i18n("Cadence"), "Nombre de pas entre deux observations ; 1 = à chaque pas"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Operations")),
        Table(
            body = listOf(
                helpLine("count", "Nombre d'agents d'un type à l'intérieur du capteur"),
                helpLine("density", "Ce nombre divisé par le nombre de cases du capteur"),
                helpLine("sum, mean, min, max", "Agrégats d'une propriété d'agent sur les agents du capteur ; l'âge est une propriété comme les autres"),
                helpLine("area", "Nombre de cases du capteur — le dénominateur d'une densité"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("When the values are read")),
        p("Les propriétés sont échantillonnées en fin de pas, une fois l'état du pas consolidé. Une formule lit le dernier échantillon : elle décrit donc l'état de la fin du pas précédent, et un comportement du pas n voit la mesure du pas n-1. Ce décalage est voulu — c'est ce qui empêche une mesure de dépendre de l'état qu'elle est en train de mesurer."),
        p("Une cadence de k pas conserve la valeur et la date du dernier échantillon entre deux observations : une propriété de cadence 3 mise à jour au pas 3 vaut encore 3 aux pas 4 et 5."),
        p("Une mesure se lit dans une formule par measure(id, \"nom\") ou measure(\"nom\", \"nom\") ; avant le premier échantillon elle vaut 0."),
        SubTitle(page.i18n("Shapes")),
        Table(
            body = listOf(
                helpLine("point", "Une case : x, y"),
                helpLine("line", "De (x, y) à (x + w, y + h) : w et h sont les déplacements"),
                helpLine("stencil", "Un motif (texte .cells, RLE ou matrice) posé en x, y : ses cases pleines sont captées"),
                helpLine("rectangle", "x, y : coin ; w, h : largeur et hauteur en cases"),
                helpLine("circle", "x, y : centre ; r : rayon"),
                helpLine("Add / Sub", "Une forme ajoute ses cases au masque ou les retire ; l'ordre de la liste décide (boutons monter/descendre)"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Not available yet")),
        p("Les modificateurs de simulation peuvent dessiner dans le masque avec AddSensor et EraseSensor : voir la section Capteurs de l'aide des modificateurs. La superposition du masque sur la grille de simulation et les populations de capteurs (grille propre, règles propres) viendront ensuite."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Sensors"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    // ------------------------------------------------------------------ diagnostic

    private val problemsLabel = Label("").apply {
        root.style.color = "#f14668"
        root.style.whiteSpace = "pre-line"
    }

    private fun problems(): String = buildList {
        data.diagnose(context, page.appContext.locale, this)
    }.joinToString("\n") { it.message }

    // ------------------------------------------------------------------ montage

    init {
        renderShapes()
        renderProperties()
        drawPreview()
    }

    override val container = editorBox(
        page.i18n("Sensor"), "crosshairs",
        blockTitle(page.i18n("Informations")),
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}"))),
            BField(Label(page.i18n("Cadence"))),
            cadenceController.container,
            BField(Control(helpButton()))
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        blockSeparator(),
        blockTitle(page.i18n("Mask")),
        Level(right = listOf(addPointButton, addLineButton, addStencilButton, addRectButton, addCircleButton), mobile = true),
        shapesRows,
        Div(previewWrapper, previewCaption),
        blockSeparator(),
        blockTitle(page.i18n("Sensor properties")),
        Level(right = listOf(addPropertyButton), mobile = true),
        propertiesRows,
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        descriptionController.refresh()
        cadenceController.refresh()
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
