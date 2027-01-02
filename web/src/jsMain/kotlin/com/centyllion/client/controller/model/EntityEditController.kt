package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.ExpertiseMode
import bulma.extension.Slider
import bulma.extension.Switch
import com.centyllion.client.controller.utils.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.Field
import com.centyllion.model.Entity
import com.centyllion.model.EntityModel
import com.centyllion.model.PropertyType
import com.centyllion.model.entityIcon
import kotlin.properties.Delegates.observable
import bulma.Field as BField

class EntityEditController(
    initialData: Entity, model: EntityModel, val page: BulmaPage, initialMode: ExpertiseMode = ExpertiseMode.Beginner,
    var onUpdate: (old: Entity, new: Entity, controller: EntityEditController) -> Unit = { _, _, _ -> }
) : Controller<Entity, EntityModel, Div> {

    override var data: Entity by observable(initialData) { _, old, new ->
        if (old != new) {
            colorController.data = new.color
            iconController.data = new.icon
            nameController.data = new.name
            descriptionController.data = new.description
            speedController.data = "${new.movementProbability}"
            directionController.data = new.allowedDirection
            directionController.context = null to new.color
            halfLifeController.data = "${new.halfLife}"
            initialAgeController.data = "${new.initialAge}"
            propertiesController.update(new.properties)
            fieldProductionsController.data = context.fields.map { it.id to (data.fieldProductions[it.id] ?: 0f) }
            fieldInfluencesController.data = context.fields.map { it.id to (data.fieldInfluences[it.id] ?: 0f) }
            fieldPermeableController.data = context.fields.map { it.id to (data.fieldPermeable[it.id] ?: 1f) }
            boundaryConditionsController.data = new.boundaryConditions
            onUpdate(old, new, this@EntityEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) {
            fieldProductionsController.data = context.fields.map { it.id to (data.fieldProductions[it.id] ?: 0f) }
            fieldInfluencesController.data = context.fields.map { it.id to (data.fieldInfluences[it.id] ?: 0f) }
            fieldPermeableController.data = context.fields.map { it.id to (data.fieldPermeable[it.id] ?: 1f) }
            fieldProductionsController.context = new.fields
            fieldInfluencesController.context = new.fields
            fieldPermeableController.context = new.fields
            refresh()
        }
    }

    var mode: ExpertiseMode by observable(initialMode) { _, old, new ->
        if (old != new) refresh()
    }

    /** Field controls (productions, influences, permeability) are hidden in Beginner mode. */
    private val fieldControlsVisible get() = mode != ExpertiseMode.Beginner && context.fields.isNotEmpty()

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            colorController.readOnly = new
            iconController.readOnly = new
            invisibleCheckbox.disabled = new
            boundaryConditionsController.readOnly = new
            nameController.readOnly = new
            descriptionController.readOnly = new
            speedController.readOnly = new
            directionController.readOnly = new
            halfLifeController.readOnly = new
            initialAgeController.readOnly = new
            propertiesController.readOnly = new
            fieldProductionsController.readOnly = new
            fieldInfluencesController.readOnly = new
            fieldPermeableController.readOnly = new
        }
    }

    val invisibleCheckbox = Switch(
        page.i18n("Invisible"), rounded = true, outlined = true,
        size = Size.Small, color = ElementColor.Info, checked = data.invisible
    ) { _, new -> data = data.copy(invisible = new) }

    val colorController = ColorSelectController(data.color) { _, new, _ ->
        data = data.copy(color = new)
    }

    val iconController = IconSelectController(data.icon) { _, new, _ ->
        data = data.copy(icon = new)
    }

    val nameController = EditableStringController(data.name, page.i18n("Name"), columns = 8) { _, new, _ ->
        data = data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 60) { _, new, _ ->
        data = data.copy(description = new)
    }

    val halfLifeController = editableIntController(
        page.appContext.locale, data.halfLife, page.i18n("Half-life"), 0
    ) { _, new, _ -> data = data.copy(halfLife = new) }

    /** Valeur par défaut de la propriété intégrée `age` : l'âge de naissance des agents du type. */
    val initialAgeController = editableIntController(
        page.appContext.locale, data.initialAge, page.i18n("Initial age"), 0
    ) { _, new, _ -> data = data.copy(initialAge = new) }

    /** Liste des propriétés déclarées sur ce type, `age` mise à part. */
    val propertiesController = PropertyListController(data.properties, page) { properties ->
        if (data.properties != properties) data = data.copy(properties = properties)
    }

    val speedController = editableDoubleController(
        page.appContext.locale, data.movementProbability, page.i18n("Speed"), 0.0, 1.0
    ) { _, new, _ -> data = data.copy(movementProbability = new) }

    val directionController = DirectionController(data.allowedDirection, null to data.color)
        { _, new, _ -> this.data = this.data.copy(allowedDirection = new) }

    val fieldProductionsController =
        columnsController(
            context.fields.map { it.id to (data.fieldProductions[it.id] ?: 0f) }, context.fields
        ) { pair, previous ->
            previous ?: FieldChangeController(pair, context.fields) { old, new, _ ->
                if (old != new) {
                    this.data = data.updateFieldProduction(new.first, new.second)

                    // revalidate the corresponding permeability
                    fieldPermeableController.dataControllers.find { it.data.first == pair.first }?.validate()
                }
            }
        }

    val fieldInfluencesController =
        columnsController(
            context.fields.map { it.id to (data.fieldInfluences[it.id] ?: 0f) }, context.fields
        ) { pair, previous ->
            previous ?: FieldChangeController(pair, context.fields) { old, new, _ ->
                if (old != new) {
                    this.data = data.updateFieldInfluence(new.first, new.second)
                }
            }
        }

    val fieldPermeableController:
            MultipleController<Pair<Int, Float>, List<Field>, Columns, Column, FieldChangeController
    > = columnsController(
            context.fields.map { it.id to (data.fieldPermeable[it.id] ?: 1f) }, context.fields
        ) { pair, previous ->
            previous ?: FieldChangeController(pair, context.fields, 0f, 1f,
            { id, value ->
                if ((data.fieldProductions[id]?: 0f) != 0f && value <= 0f)
                    page.i18n("Field permeability will prevent production for %0", context.fieldForId(id)?.name ?: "")
                else null
            },
            { old, new, _ ->
                if (old != new)  this.data = data.updateFieldPermeable(new.first, new.second)
            })
        }


    val boundaryConditionsController = BoundaryConditionsController(
        data.boundaryConditions, page
    ) { _, new -> this.data = this.data.copy(boundaryConditions = new) }

    val boundaryConditionsGroup = boundaryConditionsController.container

    val fieldSeparator = HtmlWrapper(createHr()).apply {
        hidden = !fieldControlsVisible
    }

    val fieldControls = Columns(
        Column(
            Label(page.i18n("Productions")),
            fieldProductionsController,
            size = ColumnSize.Full
        ),
        Column(
            Label(page.i18n("Influences")),
            fieldInfluencesController,
            size = ColumnSize.Full
        ),
        Column(
            Label(page.i18n("Permeability")), fieldPermeableController,
            size = ColumnSize.Full
        ),
        multiline = true
    ).apply { hidden = !fieldControlsVisible }

    /** Trait de séparation entre les sections de l'éditeur, comme dans un comportement. */
    private val sectionSeparator = HtmlWrapper(createHr())

    private fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(description),
    )

    private val help = Section(
        p("Un agent décrit un type d'agent : son apparence, ses propriétés, et deux proxy de comportement : la demi-vie et le déplacement."),
        Table(
            body = listOf(
                helpLine(page.i18n("Half-life"), "Durée de vie exponentielle en pas : chaque pas, l'agent meurt avec la probabilité 1 - 2^(-1/demi-vie). Une demi-vie non nulle engendre un comportement explicite « [From proxy Nom (A,id)] Demi-vie » dans la liste des comportements, qui partage sa probabilité avec les autres comportements de l'agent ; la mettre à 0 le retire."),
                helpLine(page.i18n("Movement"), "Probabilité de déplacement par pas et directions autorisées. Une vitesse non nulle engendre un comportement explicite « [From proxy Nom (A,id)] Déplacement » : permutation de l'agent avec une case vide voisine. La mettre à 0 retire le comportement."),
                helpLine(page.i18n("Properties"), "Les propriétés déclarées sur ce type, en plus de l'âge intégré ; chaque nom est unique et typé dans tout le modèle."),
            ),
            fullWidth = true, striped = true
        ),
        p("Modifier la demi-vie ou la vitesse ici met à jour immédiatement le comportement correspondant ; modifier sa probabilité, ses directions ou ses influences dans l'éditeur de comportement met à jour ces champs ici. Supprimer le comportement engendré remet le proxy correspondant à zéro, et une probabilité mise à 0 dans l'éditeur de comportement supprime la ligne à sa fermeture."),
        p("Ces comportements engendrés sont des comportements ordinaires dans l'explorateur et le moteur : ils peuvent être activés, désactivés, dupliqués (la copie n'est plus liée au proxy) ou édités. Modifier dans l'éditeur de comportement autre chose que les paramètres du proxy (prédicat, formule, action, réaction ou produit, propriété, parois) demande confirmation : couper le lien remet la demi-vie ou la vitesse de l'agent à 0 et conserve le comportement comme comportement ordinaire."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Agent"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    override val container = editorBox(page.i18n("Agent"), entityIcon,
        // 1. Informations : tout ce qui décrit le type, jusqu'à la description incluse
        blockTitle(page.i18n("Informations")),
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}"))),
            BField(Control(helpButton()))
        ),
        HorizontalField(
            Label(page.i18n("Display")),
            BField(
                Control(iconController.container),
                Control(colorController.container),
                addons = true
            ),
            BField(invisibleCheckbox)
        ),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        // 2. ce que fait un agent de ce type, pas à pas, et ses parois
        sectionSeparator,
        blockTitle(page.i18n("Behaviours of the agent")),
        HorizontalField(Label(page.i18n("Half-life")), halfLifeController.container),
        HorizontalField(Label(page.i18n("Movement")),
            BField(Control(Value(page.i18n("Speed"))), speedController.container, grouped = true),
            BField(Control(directionController)),
        ),
        boundaryConditionsGroup,
        fieldSeparator,
        fieldControls,
        // 3. les propriétés : `age` est intégrée, les autres sont déclarées ici
        sectionSeparator,
        blockTitle(page.i18n("Properties")),
        // ligne de la propriété intégrée : même gabarit que les propriétés déclarées
        propertiesController.builtInRow("age", PropertyType.UINT, initialAgeController.container),
        propertiesController.container,
        p(page.i18n("Properties of an agent: age is built in (identifier 0) and gives the birth age of the agents of this type; the other properties take identifiers 1 to n in their declaration order. A name starts with a letter or _, then letters, digits or _; a name has one single type in the whole model."))
    )

    override fun refresh() {
        colorController.refresh()
        nameController.refresh()
        descriptionController.refresh()
        halfLifeController.refresh()
        initialAgeController.refresh()
        propertiesController.refresh()
        speedController.refresh()
        directionController.refresh()
        fieldProductionsController.refresh()
        fieldInfluencesController.refresh()
        fieldPermeableController.refresh()

        fieldSeparator.hidden = !fieldControlsVisible
        fieldControls.hidden = !fieldControlsVisible
    }

}
