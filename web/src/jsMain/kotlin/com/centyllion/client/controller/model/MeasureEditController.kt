package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.AGE_PROPERTY
import com.centyllion.model.GrainModel
import com.centyllion.model.Measure
import com.centyllion.model.MeasureOperation
import com.centyllion.model.MeasureProperty
import com.centyllion.model.MeasureShape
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
    initialContext: GrainModel,
    val page: BulmaPage,
    /** Dimensions de la grille de simulation, lues à chaque rafraîchissement (elles changent). */
    val gridSize: () -> Pair<Int, Int> = { 10 to 10 },
    var onUpdate: (old: Measure, new: Measure, controller: MeasureEditController) -> Unit = { _, _, _ -> }
) : Controller<Measure, GrainModel, Div> {

    override var data: Measure by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            cadenceController.data = "${new.cadence}"
            onUpdate(old, new, this@MeasureEditController)
        }
        refresh()
    }

    override var context: GrainModel by observable(initialContext) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        descriptionController.readOnly = new
        cadenceController.readOnly = new
        addRectButton.disabled = new
        addCircleButton.disabled = new
        addPropertyButton.disabled = new
    }

    // ------------------------------------------------------------------ identité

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

    private val addRectButton = Button(
        page.i18n("Rectangle"), Icon("square"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        update(data.copy(shapes = data.shapes + defaultRect()), renderShapes = true)
    }

    private val addCircleButton = Button(
        page.i18n("Circle"), Icon("circle"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        update(data.copy(shapes = data.shapes + defaultCircle()), renderShapes = true)
    }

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
        val icon = Icon(if (shape is MeasureShape.Circle) "circle" else "square")
        // chaque saisie relit la forme **courante** dans le modèle : deux champs de la même ligne
        // édités l'un après l'autre ne doivent pas se défaire mutuellement (la ligne n'est pas
        // reconstruite à chaque frappe)
        val fields: List<BField> = when (shape) {
            is MeasureShape.Rect -> listOf(
                intField(shape.x1, "x₁") { value -> editShape(index) { current -> (current as MeasureShape.Rect).copy(x1 = value) } },
                intField(shape.y1, "y₁") { value -> editShape(index) { current -> (current as MeasureShape.Rect).copy(y1 = value) } },
                intField(shape.x2, "x₂") { value -> editShape(index) { current -> (current as MeasureShape.Rect).copy(x2 = value) } },
                intField(shape.y2, "y₂") { value -> editShape(index) { current -> (current as MeasureShape.Rect).copy(y2 = value) } },
            ).map { it.container }

            is MeasureShape.Circle -> listOf(
                intField(shape.cx, "x") { value -> editShape(index) { current -> (current as MeasureShape.Circle).copy(cx = value) } },
                intField(shape.cy, "y") { value -> editShape(index) { current -> (current as MeasureShape.Circle).copy(cy = value) } },
                intField(shape.radius, page.i18n("Radius")) { value ->
                    editShape(index) { current -> (current as MeasureShape.Circle).copy(radius = value) }
                },
            ).map { it.container }
        }
        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(shapes = data.shapes.filterIndexed { i, _ -> i != index }), renderShapes = true)
        }
        delete.disabled = readOnly
        return Level(
            left = listOf(icon),
            center = listOf(BField(*fields.toTypedArray(), grouped = true)),
            right = listOf(delete),
            mobile = true
        )
    }

    /**
     * Applique [transform] à la forme [index] **telle qu'elle est dans le modèle**, et non telle
     * qu'elle était à la construction de la ligne.
     */
    private fun editShape(index: Int, transform: (MeasureShape) -> MeasureShape) {
        val shapes = data.shapes.toMutableList()
        val current = shapes.getOrNull(index) ?: return
        val updated = transform(current)
        if (updated == current) return
        shapes[index] = updated
        update(data.copy(shapes = shapes))
    }

    // ------------------------------------------------------------------ propriétés de mesure

    private val propertiesRows = Div()

    private val addPropertyButton = Button(
        page.i18n("Add a measure property"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val property = MeasureProperty(
            name = freePropertyName(),
            operation = MeasureOperation.COUNT,
            // un type d'agent est obligatoire pour un compte : on propose le premier, plutôt que
            // de créer une propriété que le diagnostic refuserait aussitôt
            grain = context.grains.firstOrNull()?.id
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
                            it.copy(operation = chosen, grain = null, property = null)

                        MeasureOperation.COUNT, MeasureOperation.DENSITY -> it.copy(
                            operation = chosen,
                            grain = it.grain ?: context.grains.firstOrNull()?.id,
                            property = null
                        )

                        else -> it.copy(
                            operation = chosen,
                            grain = null,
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

            MeasureOperation.COUNT, MeasureOperation.DENSITY -> grainSelect(property) { grain ->
                editProperty(index) { it.copy(grain = grain) }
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
    private fun grainSelect(property: MeasureProperty, onChange: (Int?) -> Unit): FieldElement {
        val grains = context.grains
        if (grains.isEmpty()) {
            return BField(Label(page.i18n("No agent type")).apply { root.classList.add("has-text-danger") })
        }
        val current = grains.firstOrNull { it.id == property.grain } ?: grains.first()
        val ordered = listOf(current) + grains.filter { it.id != current.id }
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
        (context.grains.flatMap { grain -> grain.properties.map { it.name } }.distinct() + AGE_PROPERTY).distinct()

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

        ctx.fillStyle = "rgba(50, 115, 220, 0.35)"
        ctx.strokeStyle = "#3273dc"
        data.shapes.forEach { shape ->
            when (shape) {
                is MeasureShape.Rect -> {
                    val left = min(shape.x1, shape.x2)
                    val right = maxOf(shape.x1, shape.x2)
                    val top = min(shape.y1, shape.y2)
                    val bottom = maxOf(shape.y1, shape.y2)
                    val x = PREVIEW_PADDING + left * scale
                    val y = PREVIEW_PADDING + top * scale
                    val w = (right - left + 1) * scale
                    val h = (bottom - top + 1) * scale
                    ctx.fillRect(x, y, w, h)
                    ctx.strokeRect(x + 0.5, y + 0.5, w - 1, h - 1)
                }

                is MeasureShape.Circle -> {
                    val x = PREVIEW_PADDING + (shape.cx + 0.5) * scale
                    val y = PREVIEW_PADDING + (shape.cy + 0.5) * scale
                    ctx.beginPath()
                    ctx.arc(x, y, (shape.radius + 0.5) * scale, 0.0, 2 * kotlin.math.PI)
                    ctx.fill()
                    ctx.stroke()
                }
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
                helpLine(page.i18n("Measure"), "L'élément de modèle édité ici : un nom, une cadence, un capteur et des propriétés de mesure"),
                helpLine(page.i18n("Sensor"), "La surface lue : l'union des rectangles et des cercles, en cases de la grille"),
                helpLine(page.i18n("Measure property"), "Une valeur calculée sur le capteur : compte, densité, somme, moyenne, minimum, maximum, surface"),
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
        SubTitle(page.i18n("Not available yet")),
        p("Les populations de capteurs (grille propre, types d'agents et règles propres), le suivi positionnel et l'onglet de courbes « Mesures » viendront ensuite. Aujourd'hui une mesure ne lit que l'union de formes géométriques sur la grille principale."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Measures"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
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

    private val sensorHeader = Level(
        left = listOf(SubTitle(page.i18n("Sensor"))),
        right = listOf(helpButton(), addRectButton, addCircleButton),
        mobile = true
    )

    private val propertiesHeader = Level(
        left = listOf(SubTitle(page.i18n("Measure properties"))),
        right = listOf(addPropertyButton),
        mobile = true
    )

    init {
        renderShapes()
        renderProperties()
        drawPreview()
    }

    override val container = editorBox(
        page.i18n("Measure"), "crosshairs",
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}"))),
            BField(Label(page.i18n("Cadence"))),
            cadenceController.container
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        sensorHeader,
        shapesRows,
        Div(previewWrapper, previewCaption),
        propertiesHeader,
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
