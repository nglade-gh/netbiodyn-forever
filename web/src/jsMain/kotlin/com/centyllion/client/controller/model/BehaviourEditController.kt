package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.ExpertiseMode
import org.w3c.dom.HTMLElement
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.formulaStringController
import com.centyllion.client.controller.utils.blockTitle
import com.centyllion.client.controller.utils.createHr
import com.centyllion.client.controller.utils.editableDoubleController
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import com.centyllion.model.Field
import kotlin.properties.Delegates.observable
import bulma.Field as BField

class BehaviourEditController(
    initialData: Behaviour, model: EntityModel, val page: BulmaPage, initialMode: ExpertiseMode,
    var onUpdate: (old: Behaviour, new: Behaviour, controller: BehaviourEditController) -> Unit =
        { _, _, _ -> }
) : Controller<Behaviour, EntityModel, Div> {

    override var data: Behaviour by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            descriptionController.data = new.description
            probabilityController.data = "${new.probability}"
            agePredicatesController.data = new.agePredicates
            formulaController.data = new.formula
            actionsController.data = new.actions
            mainReactiveController.data = new.mainReactiveId
            mainDirection.context = null to context.entityForId(new.mainReactiveId)?.color
            mainProductController.data = context.entityForId(new.mainProductId)
            // le comportement courant est transmis : une ligne de réaction ajoutée doit
            // apparaître aussitôt dans le menu des réactifs sources des lignes déjà ouvertes
            transferRowsController.update(
                context.entityForId(data.mainProductId)?.indexedProperties ?: emptyList(),
                data.transfers,
                data
            )
            reactionsController.data = new.reaction
            reactionsController.context = new to context
            fieldPredicatesController.data = new.fieldPredicates
            countPredicatesController.data = new.agentCountPredicates
            boundaryConditionsController.data = new.boundaryConditions
            fieldInfluencesController.data = context.fields.map { it.id to (new.fieldInfluences[it.id] ?: 0f) }
            onUpdate(old, new, this@BehaviourEditController)
            refresh()
        }
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) {
            mainReactiveController.data = data.mainReactiveId
            mainReactiveController.context = new.entities
            mainProductController.data = context.entityForId(data.mainProductId)
            mainProductController.context = new.entities
            reactionsController.context = data to context
            fieldPredicatesController.context = context.fields
            countPredicatesController.context = context.entities
            fieldInfluencesController.context = context.fields
            fieldInfluencesController.data = context.fields.map { it.id to (data.fieldInfluences[it.id] ?: 0f) }
            refresh()
        }
    }

    /** True when at least one graphical predicate is configured on this behaviour. */
    fun hasGraphicalPredicates(): Boolean =
        data.agePredicates.isNotEmpty() || data.agentCountPredicates.isNotEmpty() ||
                data.fieldPredicates.isNotEmpty() || !data.hasDefaultAgePredicate

    /** True when those predicates have an exact formula equivalent. */
    fun canConvertPredicates(): Boolean = BehaviourPredicates.convertible(data)

    /** Drops the graphical predicates; an already written formula is left untouched. */
    fun clearGraphicalPredicates() {
        data = data.copy(
            agePredicate = Predicate(Operator.GreaterThanOrEquals, 0),
            agePredicates = emptyList(),
            agentCountPredicates = emptyList(),
            fieldPredicates = emptyList(),
        )
    }

    /** Rewrites the graphical predicates as a formula (ANDed with an existing one), then drops them. */
    fun convertPredicatesToFormula() {
        if (!canConvertPredicates()) return
        val formula = BehaviourPredicates.toFormula(data)
        if (formula.isBlank()) return
        data = data.copy(
            formula = listOf(data.formula.trim(), formula).filter { it.isNotBlank() }.joinToString(" && "),
            agePredicate = Predicate(Operator.GreaterThanOrEquals, 0),
            agePredicates = emptyList(),
            agentCountPredicates = emptyList(),
            fieldPredicates = emptyList(),
        )
    }

    var mode: ExpertiseMode by observable(initialMode) { _, old, new ->
        if (old != new) {
            refresh()
        }
    }

    /** Full syntax (predicate formula, raw actions) is reserved for the Expert mode. */
    private val expert get() = mode == ExpertiseMode.Expert
    /** Field thresholds are graphical predicates that come with the fields (Advanced mode). */
    private val showFieldThresholds get() = mode == ExpertiseMode.Advanced
    /** Field influences come with the fields: hidden in Beginner mode. */
    private val showFieldInfluences get() = mode != ExpertiseMode.Beginner

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            addReactionButton.invisible = new
            addAgePredicateButton.invisible = new
            addFieldPredicateButton.invisible = new
            addCountPredicateButton.invisible = new
            nameController.readOnly = new
            descriptionController.readOnly = new
            probabilityController.readOnly = new
            agePredicatesController.readOnly = new
            formulaController.readOnly = new
            actionsController.readOnly = new
            mainReactiveController.readOnly = new
            mainProductController.readOnly = new
            transferRowsController.readOnly = new
            reactionsController.readOnly = new
            reactionEditTile.hidden = new
            fieldPredicatesController.readOnly = new
            countPredicatesController.readOnly = new
            fieldInfluencesController.readOnly = new
            boundaryConditionsController.readOnly = new
        }
    }

    val nameController = EditableStringController(data.name, page.i18n("Name"))
    { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"))
    { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    val probabilityController = editableDoubleController(
        locale = page.appContext.locale,
        initialData = data.probability,
        placeHolder = page.i18n("Speed"),
        minValue = 0.0,
        maxValue = 1.0,
        onUpdate = { _, new, _ ->
            this.data = this.data.copy(probability = new)
        }
    )

    val formulaController = formulaStringController(
        initialData = data.formula,
        placeHolder = page.i18n("Predicate (e.g. count(1) > 2 && count(2) == 1)"),
        isValid = { value -> if (value.isBlank()) null else validatePredicateFormula(value, context.entities.mapTo(mutableSetOf()) { it.id }, context.variables) },
        onUpdate = { _, new, _ ->
            data = data.copy(formula = new)
        }
    )

    val actionsController = formulaStringController(
        initialData = data.actions,
        placeHolder = page.i18n("Actions (e.g. AddProduct(0, 1, 0); Remove(1, 0, 0))"),
        isValid = { value -> if (value.isBlank()) null else validateActionFormula(value) },
        onUpdate = { _, new, _ ->
            data = data.copy(actions = new)
        }
    )

    // ---- contextual help of the three graphical predicates (normal mode) ----

    private fun helpButton(title: String, sections: List<BulmaElement>) = Button(
        page.i18n("Help"), size = Size.Small, color = ElementColor.Info
    ) {
        page.modalDialog(page.i18n(title), sections, Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    val agePredicateHelp = Section(
        p(page.i18n("Each line is a condition on the age of the agent at the current step: 1 at the agent's first step, 0 for a spontaneous generation (there is no agent yet).")),
        p(page.i18n("All the lines must be true at the same time (AND). They are also ANDed with the field thresholds, with the neighbour counts and, in expert mode, with the predicate formula.")),
        SubTitle(page.i18n("Examples")),
        Table(
            body = listOf(
                helpLine(">= 10", "The agent must have existed for at least 10 steps"),
                helpLine(">= 10 then <= 20", "The behaviour applies only between the 10th and the 20th step of the agent"),
                helpLine("!= 5", "Every age except 5"),
            ),
            fullWidth = true, striped = true
        )
    )

    val fieldThresholdsHelp = Section(
        p(page.i18n("Each line compares the value of a field on the behaviour cell (between 0 and 1, read at the start of the step) with a threshold.")),
        p(page.i18n("All the lines must be true at the same time (AND). They are also ANDed with the simulation age lines, with the neighbour counts and, in expert mode, with the predicate formula.")),
        SubTitle(page.i18n("Example")),
        Table(
            body = listOf(
                helpLine("sugar > 0.3", "The behaviour applies only if the sugar field on the cell is above 0.3"),
            ),
            fullWidth = true, striped = true
        )
    )

    val countPredicatesHelp = Section(
        p(page.i18n("Each line counts the neighbours of the chosen type among the 8 adjacent cells (0 to 8) and compares that count with the value.")),
        p(page.i18n("'All agents' counts every occupied neighbour cell; a chosen agent type counts only that type (same as count(agentId) in a formula).")),
        p(page.i18n("All the lines must be true at the same time (AND), like the simulation age lines and the field thresholds.")),
        SubTitle(page.i18n("Example")),
        Table(
            body = listOf(
                helpLine("Nb A >= 3", "At least 3 neighbours of type A"),
                helpLine("Nb all agents == 0", "No occupied neighbour cell at all"),
            ),
            fullWidth = true, striped = true
        )
    )

    val addAgePredicateButton = iconButton(Icon("plus", Size.Small), ElementColor.Primary, true, size = Size.Small) {
        val predicate = Predicate(Operator.GreaterThanOrEquals, 0)
        this.data = data.copy(agePredicates = data.agePredicates + predicate)
    }

    val agePredicatesController = noContextColumnsController(data.agePredicates) { predicate, previous ->
        previous ?: AgePredicateLineController(
            page.appContext.locale, predicate,
            { old, new, _ -> if (old != new) this.data = data.updateAgePredicate(old, new) },
            { delete, _ -> this.data = data.dropAgePredicate(delete) }
        )
    }

    val agePredicatesGroup = Column(
        Level(
            left = listOf(Label(page.i18n("Simulation age"))),
            right = listOf(helpButton("Simulation age", listOf(agePredicateHelp)), addAgePredicateButton)
        ),
        agePredicatesController,
        size = ColumnSize.Full
    ).apply { hidden = expert }

    fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(page.i18n(description)),
    )

    val formulaHelp = Section(
        p(page.i18n("Evaluated for each agent that could apply the behaviour.")),
        p(page.i18n("The formula must be a logical predicate returning true or false. Any other value (e.g. sin(step)) makes the behaviour never applicable.")),
        p(page.i18n("The graphical predicates entered in normal mode (simulation age lines, field thresholds and neighbour counts) are also evaluated: the behaviour applies only if they are all true AND the formula is true. Remove the graphical lines to let the formula alone decide.")),
        SubTitle(page.i18n("Formula Parameters")),
        Table(
            body = listOf(
                helpLine("step", "Current simulation step"),
                helpLine("age(n)", "Age of reactive n (1 = main agent, 2 to N+1 = neighbours of the reactions, same numbering as age inheritance)"),
                helpLine("age(dx, dy)", "Age of the agent of the neighbour at the offset (dx, dy), -1 to 1, the central cell (0, 0) included; 0 for an empty cell"),
                helpLine("ageAt(x, y)", "Age of the agent of the absolute cell (x, y), wrapped around the grid; 0 for an empty cell"),
                helpLine("x, y, z", "Position of the cell"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Model functions")),
        Table(
            body = listOf(
                helpLine("count(agentId)", "Number of neighbour agents with the given id (8 adjacent cells)"),
                helpLine("field(id)", "Value of field id at the current cell"),
                helpLine("field(id, dx, dy)", "Value of field id at offset (dx, dy) from the current cell (e.g. 1, 0 = east neighbour)"),
                helpLine("agent(x, y)", "Agent id at position (x, y), -1 if none"),
                helpLine("onAgent(id)", "True when at least one of the eight neighbours holds that agent (the cell itself is not counted)"),
                helpLine("onAgent(id, dx, dy)", "True when the single cell at that offset holds that agent: dx and dy are -1, 0 or 1, (0, 0) being the cell itself"),
                helpLine("hasAnyOf({ids})", "True when at least one of the listed agent types is present among the eight neighbours (the cell itself is not counted)"),
                helpLine("hasAllOf({ids})", "True when all the listed agent types are present among the eight neighbours (the cell itself is not counted)"),
                helpLine("hasOnly({ids})", "True when no agent type other than the listed ones is present among the eight neighbours: the listed ones may be absent or present"),
                helpLine("hasExactly({ids})", "True when the eight neighbours hold exactly the listed agent types, neither more nor fewer"),
                helpLine("{0,1,3}", "Agent type list, e.g. {0,1,3}: accepted only as the argument of the four set predicates. The empty list {} is refused and so is an unknown id. At most 30 types (ids 0 to 29)."),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle("Propriétés (lecture)"),
        Table(
            body = listOf(
                helpLine("get(\"masse\", reactive(1))", "Valeur d'une propriété du réactif 1 (l'agent de la case) ; reactive(2..) = les voisines des lignes de réaction"),
                helpLine("get(\"masse\", dx, dy)", "Valeur d'une propriété de la case au décalage (dx, dy), -1 à 1"),
                helpLine("get(P, \"nom\")", "Valeur d'une variable globale déclarée dans l'onglet Variables ; le nom peut être nu : get(P, vitesse)"),
                helpLine("Interdit ici", "product(n) et created(n) : ce sont des cibles d'écriture, elles n'existent que dans les actions ; les tests d'état Is* et GetBoundary* n'ont de sens que dans la condition d'un modificateur"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Operators and functions")),
        Table(
            body = listOf(
                helpLine("+, -, *, /", "Mathematical operators"),
                helpLine("%", "Modulo: returns the remainder of a division, after one number is divided by another"),
                helpLine("^", "Exponentiation: a^b means a raised to the power of b"),
                helpLine("&&, ||, !", "Logical 'and', 'or', 'not' operators"),
                helpLine("==, !=", "Equality operators"),
                helpLine("<, >, <=, >=", "Comparison operators"),
                helpLine("a ? b : c", "If else ternary operator"),
                helpLine("pi, e", "PI and E constants"),
                helpLine("rand()", "Draw uniform in [0,1); rand(a,b) in [a,b]; rand(\"int\",\"uniform\",1,6) with both bounds included"),
                helpLine("rand(type, law, …)", "Draw: law = uniform, gauss(mean,sd), exponential(rate), poisson(mean), binomial(p) or binomial(n,p); type = int, uint, double, positiveDouble, bool, string"),
                helpLine("rand(\"string\", s, \"ACGT\")", "Random string of s symbols, each drawn uniformly in the alphabet"),
                helpLine("abs(x)", "Absolute value"),
                helpLine("cos(x), sin(x), tan(x)", "Trigonometry functions (also asin, acos, atan)"),
                helpLine("floor(x), ceil(x), round(x)", "Floor, ceil and round functions"),
                helpLine("ln(x), log(x, base)", "Logarithmic functions"),
                helpLine("min(a1, ..., an), max(a1, ..., an)", "Min and max functions"),
                helpLine("v * 2, 2 * v, v + w, v - w", "Vector arithmetic: a vector multiplied by a number, added to or subtracted from a vector of the same size. v * w is refused: use dot or cross"),
                helpLine("dot(a, b)", "Scalar product of two vectors: a1*b1 + a2*b2 (+ a3*b3), a number"),
                helpLine("cross(a, b)", "Vector product of two three-component vectors: (a2*b3-a3*b2, a3*b1-a1*b3, a1*b2-a2*b1)"),
                helpLine("m + n, m - n, m * n, m * v, v * m, m * 3, 3 * m", "Matrices : somme et différence de mêmes dimensions, produit matriciel, produit matrice×vecteur ou vecteur×matrice, scalaire dans les deux sens"),
                helpLine("transpose(m), det(m), inverse(m)", "Transposée, déterminant et inverse d'une matrice ; abs(m) donne le déterminant"),
                helpLine("+, add(a, b)", "Numbers: sum. As soon as a string is involved: concatenation — « a » + 1 gives « a1 », add(« a », 1) the same"),
                helpLine("and(a, b), or(a, b), xor(a, b), not(a)", "Logical functions on booleans. The operators && and || exist, but not xor: xor(a, b) is the exclusive or"),
                helpLine("subStr(text, start[, length]), extract(…)", "Extracts a substring. start is 1-based, as in R: subStr(\"abcdef\", 2, 3) gives « bcd »; without length, up to the end"),
                helpLine("insert(text, position, added)", "Inserts added at position, 1-based: insert(\"abc\", 2, \"XY\") gives « aXYbc »"),
                helpLine("length(text)", "Number of characters of the text"),
                helpLine("text[i]", "i-th character of the text, 1-based; out of range gives an empty text. Works on any text expression: get(\"code\", reactive(1))[2], subStr(…)[3]"),
                helpLine("asNumeric(text[, encoding]), as.numeric(…)", "Converts a text to a number. Encodings: \"parse\" (the whole text must be a number, default), \"prefix\" (the leading number, 0 when none), \"hash\" (deterministic value in [0, 1): colour agents by a text property), \"length\" (number of characters)"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Examples")),
        Table(
            body = listOf(
                helpLine("count(0) >= 3", "At least 3 neighbours of agent 0"),
                helpLine("count(0) >= 3 && count(0) < 5", "Between 3 and 4 neighbours of agent 0"),
                helpLine("age(1) >= 10 && count(1) == 0", "Age at least 10 and no neighbour of agent 1"),
                helpLine("count(0) > 3 && field(1) < 0.5", "At least 4 neighbours of agent 0 and field 1 below 0.5 on the cell"),
                helpLine("hasAnyOf({0,1}) && step > 3", "At least one agent of type 0 or 1 around the cell, from step 4 on"),
                helpLine("hasOnly({0}) && count(0) == 3", "No type other than 0 around the cell, and exactly 3 agents of type 0"),
            ),
            fullWidth = true, striped = true
        )
    )

    val formulaLine = HorizontalField(
        Label(page.i18n("Predicate")),
        BField(Control(Button(page.i18n("Help"), size = Size.Small, color = ElementColor.Info) {
            page.modalDialog(
                page.i18n("Predicate"),
                listOf(formulaHelp),
                Button(page.i18n("Close"), color = ElementColor.Primary) {}
            )
        })),
        formulaController.container
    ).apply { hidden = !expert }

    val actionsHelp = Section(
        p(page.i18n("Actions are executed when the behaviour is applied, after the reactions.")),
        p(page.i18n("One command per line, nothing to write at the end; two commands on the same line are separated by a semicolon. A comma no longer separates two commands: it is refused, with the expected form in the message — use « ; ». Only a last comma with nothing after it is ignored.")),
        p(page.i18n("Offsets are relative to the behaviour cell and wrap around the grid (toroidal).")),
        SubTitle(page.i18n("Actions")),
        Table(
            body = listOf(
                helpLine("AddProduct(id, dx, dy) / AddAgent(world, id, N)", "Ajoute un agent id au décalage (dx, dy) — case libre seulement — ou N agents id au hasard dans tout l'environnement"),
                helpLine("Remove(id, dx, dy)", "Removes the agent of type id at offset (dx, dy) from the behaviour cell"),
                helpLine("Move(id, dx1, dy1, dx2, dy2)", "Moves the agent of type id from offset (dx1, dy1) to offset (dx2, dy2) of the behaviour cell (empty target or same type)"),
                helpLine("SetField(id, dx, dy, value)", "Sets the value of field id at offset (dx, dy) to value (clamped between 0 and 1)"),
                helpLine("AddField(id, dx, dy, delta)", "Adds delta to the value of field id at offset (dx, dy) (result clamped between 0 and 1)"),
                helpLine("ClearField(id, dx, dy)", "Sets the value of field id at offset (dx, dy) to 0"),
                // les méta-actions (Pause, RunNStep, formes, sélection) ne sont pas ici : elles
                // appartiennent aux modificateurs de simulation
            ),
            fullWidth = true, striped = true
        ),
        p("Les tests d'état — IsActive, IsBehaviourActive, IsModifierActive, IsVisible, IsToricSelectionOn, IsOverwritingOn, GetBoundaryType, GetBoundaryValue — s'écrivent dans la condition d'un modificateur de simulation, jamais ici : l'analyseur les refuse dans une formule de comportement."),
        SubTitle("Actions sur les propriétés"),
        Table(
            body = listOf(
                helpLine("get(\"poids\", reactive(2))", "Lit le réactif 2 : get ne lit que des réactifs ; get(\"poids\", 1, 0) reste la forme par décalage"),
                helpLine("set(\"poids\", product(1), 5)", "Écrit sur le produit 1 ; le produit 2 est celui de la première ligne de réaction"),
                helpLine("set(P, \"nom\", valeur)", "Écrit une variable globale déclarée dans l'onglet Variables, dans son type déclaré ; un rembobinage rétablit la valeur initiale"),
                helpLine("Propriétés matrice", "Une propriété de type matrix2/matrix3 se lit par get(\"nom\") et s'écrit par set(\"nom\", adresse, valeur) avec [[a, b], [c, d]] ou ((a, b), (c, d))"),
                helpLine("created(1)", "Le premier agent créé par les Add de cette liste d'actions, dans l'ordre d'exécution"),
                helpLine("copy(\"poids\", reactive(2), product(1))", "Le produit 1 reçoit la valeur du réactif 2"),
                helpLine("transfer / add / sub", "Mêmes adresses : la valeur va toujours du réactif vers le produit"),
                helpLine("copy(\"poids\", 1, 0, 0, 1)", "Mêmes opérations en décalages : de (1,0) vers (0,1)"),
                helpLine("Écriture = produit, lecture = réactif", "écrire sur un réactif ou lire un produit est refusé, avec la forme attendue"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Arguments")),
        Table(
            body = listOf(
                helpLine("step", "Current simulation step"),
                helpLine("age(n)", "Age of reactive n (1 = main agent, 2 to N+1 = neighbours of the reactions, same numbering as age inheritance)"),
                helpLine("age(dx, dy)", "Age of the agent of the neighbour at the offset (dx, dy), -1 to 1, the central cell (0, 0) included; 0 for an empty cell"),
                helpLine("ageAt(x, y)", "Age of the agent of the absolute cell (x, y), wrapped around the grid; 0 for an empty cell"),
                helpLine("get(\"masse\", reactive(1))", "Dans une condition : reactive(1) est la case du comportement ; reactive(2..) est lue sur la première voisine qui correspond à la ligne de réaction, comme age(n)"),
                helpLine("countEmpty()", "Nombre de cases vides parmi les huit voisines"),
                helpLine("hasAnyOf({ids}) / hasAllOf({ids}) / hasOnly({ids}) / hasExactly({ids})", "Prédicats d'ensemble sur les huit voisines : au moins un des types, tous, aucun autre, exactement ceux-là"),
                helpLine("onAgent(id) / onAgent(id, dx, dy)", "Vrai si une voisine (ou la case au décalage) porte ce type d'agent"),
                helpLine("x, y, z", "Position of the behaviour cell"),
            ),
            fullWidth = true, striped = true
        ),
        p(page.i18n("Variables, count(agentId) and field(id, dx, dy) can also be used in the arguments.")),
        SubTitle(page.i18n("Order of reactions and actions")).apply {
            // the modal CSS cancels the subtitle's top margin: restore the line break
            root.style.marginTop = "1.5rem"
        },
        p(page.i18n("Within a single behaviour, the reactions are applied first, then the actions. Within the actions, the order matters: successive actions are applied one after the other, each seeing the effect of the previous ones. Note that count(id) is evaluated on the state at the beginning of the step, before the reactions and the actions are applied.")),
        p(page.i18n("Example: behaviour with an empty central cell and a B neighbour to the left at (-1,0):")),
        Table(
            body = listOf(
                helpLine("None -> A", page.i18n("main reaction, on the empty central cell")),
                helpLine("B -> B", page.i18n("reaction, B allowed only to the left at (-1,0)")),
                helpLine("Remove(0,0,0), Remove(1,-1,0), AddProduct(0,0,0)", page.i18n("actions, in this order")),
            ),
            fullWidth = true, striped = true
        ),
        p(page.i18n("Application (if the behaviour is selected):")),
        Table(
            body = listOf(
                helpLine("1. None -> A", page.i18n("centre becomes A (main reaction)")),
                helpLine("2. B -> B", page.i18n("B at (-1,0) stays B (identity)")),
                helpLine("3. Remove(0,0,0)", page.i18n("removes the A from the centre (placed by the main reaction) -> empty cell")),
                helpLine("4. Remove(1,-1,0)", page.i18n("removes the B at (-1,0) -> empty")),
                helpLine("5. AddProduct(0,0,0)", page.i18n("places A in the centre (empty) -> A")),
            ),
            fullWidth = true, striped = true
        ),
        p(page.i18n("Net result: centre = A, B on the left removed. Remove(0,0,0) has an effect only because it runs after the main reaction (which places the A) and before the Add: if the Add had come before the Remove, the centre would end up empty.")),
    )

    val actionsLine = HorizontalField(
        Label(page.i18n("Action list")),
        BField(Control(Button(page.i18n("Help"), size = Size.Small, color = ElementColor.Info) {
            page.modalDialog(
                page.i18n("Actions"),
                listOf(actionsHelp),
                Button(page.i18n("Close"), color = ElementColor.Primary) {}
            )
        })),
        actionsController.container
    ).apply {
        hidden = !expert
        // la liste d'actions touchait le bloc des réactions : on l'aère, et on écarte la zone de
        // saisie du bouton d'aide
        root.style.setProperty("margin-top", "1.1rem")
        val bodies = root.querySelectorAll(".field-body")
        for (i in 0 until bodies.length) {
            (bodies.item(i) as? HTMLElement)?.style?.let { style ->
                style.setProperty("gap", "0.5rem")
            }
        }
    }


    /**
     * Contextual help of the reaction lines, including the reactive column: the only place where
     * "any agent" appears, and why it never appears on the product side.
     */
    val reactionsHelp = Section(
        p(page.i18n("Each line adds a neighbour to the behaviour: the reactive column names the neighbour cell to look at, the directions column the directions where it is looked for, and the product column the agent left in that cell.")),
        p(page.i18n("The reactive column proposes, in this order: none (an empty neighbour cell, where the product is then created), Any (any occupied neighbour cell, whatever its agent, which the product replaces in place), then the agents of the model. The main reactive accepts Any too: the behaviour then applies to every agent. The directions, the age source and the product never offer Any.")),
        p(page.i18n("As the main reactive, Any means every agent: one definition covers all species, and the agent in the cell is the one transformed. As a reaction-line reactive, it names the neighbour to transform. None keeps its own meaning: an empty cell, for a generation. A product, on the contrary, is always one precise agent: Any would mean 'any of them at random', which has no meaning in a grid cell.")),
        p(page.i18n("Age inheritance is unchanged: the source column designates the main agent (1) or the neighbour of a reaction line (2 to N+1), whatever its agent. With Any agent, the inherited age is the one of the neighbour actually chosen.")),
    )

    // le réactif principal accepte « Any » comme les lignes de réaction : le comportement
    // s'applique alors à tout agent, quel que soit son type
    val mainReactiveController = ReactiveSelectController(
        data.mainReactiveId, context.entities, page, reactiveNumber = 1
    ) { _, new, _ -> this.data = this.data.copy(mainReactiveId = new) }

    // le produit principal porte le numéro 1 : c'est celui de product(1) et la cible par défaut
    val mainProductController = EntitySelectController(
        context.entityForId(data.mainProductId), context.entities, page, numberLabel = 1
    )
    { _, new, _ ->
        this.data = this.data.copy(mainProductId = new?.id ?: -1)
    }

    /** Lignes « Propriétés » du produit principal : autant de lignes que d'héritages voulus. */
    val transferRowsController = PropertyTransferRowsController(
        page = page,
        initialBehaviour = data,
        model = context,
        initial = data.transfers,
        initialProperties = context.entityForId(data.mainProductId)?.indexedProperties ?: emptyList()
    ) { transfers ->
        this.data = this.data.copy(transfers = transfers)
    }

    val addReactionButton = iconButton(Icon("plus", Size.Small), ElementColor.Primary, true, size = Size.Small) {
        // la réaction par défaut part de l'agent déjà choisi pour le comportement : on n'a plus
        // à le resélectionner à la main dans la colonne « Réactifs »
        val newReaction = Reaction(reactiveId = data.mainReactiveId)
        this.data = data.copy(reaction = data.reaction + newReaction)
    }

    val mainDirection = DirectionController(
        initial = emptySet(),
        initialContext = null to context.entityForId(data.mainReactiveId)?.color,
        readOnly = true
    )

    /**
     * En-tête de la colonne « Propriétés » : le titre, puis « provenant de » au-dessus du menu du
     * réactif source, qui est le troisième contrôle de la ligne. Le premier bloc est deux fois
     * plus large, parce qu'il couvre les deux premiers menus (propriété et opération).
     */
    val sourceHeader = Div(
        Help(page.i18n("Properties")),
        p(page.i18n("from"), classes = "has-text-grey is-size-7"),
        classes = "is-flex is-align-items-center"
    ).apply {
        root.style.setProperty("gap", "0.4rem")
        (root.firstChild as? HTMLElement)?.style?.let { it.flex = "2 1 0" }
        (root.lastChild as? HTMLElement)?.style?.let {
            it.flex = "1 1 0"
            it.whiteSpace = "nowrap"
        }
    }
    val transferHelp = p(page.i18n("Each Properties line chooses a property, an operation (copy, transfer, add, sub) and the reactive the value comes from: it always goes to the product of the line. The operation applies only when both agents declare the same property with the same type."))

    val reactionHeader = listOf(
        // Header
        Column(
            Columns(
                ReactionRow.column(p(page.i18n("Reactives")), 0),
                ReactionRow.column(p(page.i18n("Directions")), 1).apply {
                    root.classList.add("has-text-centered")
                    // colonne d'un douzième : « Directions » n'y tient qu'à 0,85 rem, sans retour
                    // à la ligne, et avec un padding réduit
                    root.style.padding = "0"
                    root.style.fontSize = "0.8rem"
                    root.style.whiteSpace = "nowrap"
                },
                ReactionRow.column(p(page.i18n("Products")), 2),
                ReactionRow.column(sourceHeader, 3),
                ReactionRow.column(Div(), 4),
                ReactionRow.column(Div(), 5)
            ),
            size = ColumnSize.Full
        ),
        // Main reactive
        Column(
            Columns(
                ReactionRow.column(mainReactiveController, 0),
                ReactionRow.column(mainDirection, 1).apply { root.classList.add("has-text-centered") },
                ReactionRow.column(mainProductController, 2),
                ReactionRow.column(transferRowsController.container, 3),
                // plus de liste « réactif » ici : chaque ligne « Propriétés » porte la sienne
                ReactionRow.column(Div(), 4),
                ReactionRow.column(addReactionButton, 5).apply { root.classList.add("has-text-right") }
            ),
            size = ColumnSize.Full
        )
    )

    val reactionEditTile = TileParent(size = TileSize.S1, vertical = true)


    val reactionsController = columnsController(
        initialList = data.reaction,
        initialContext = data to context,
        header = reactionHeader,
        footer = emptyList(),
        controllerBuilder = { reaction, previous ->
            previous ?: ReactionEditController(reaction, data, context, page).also {
                it.onUpdate = { old, new, _ ->
                    data = data.updateReaction(old, new)
                }
                it.onDelete = { delete, _ ->
                    data = data.dropReaction(delete)
                }
            }
        },
    )
    /*
    val reactionsController = MultipleController<Reaction, Pair<Behaviour, EntityModel>, TileAncestor, TileParent, ReactionEditController>(
        initialList = data.reaction,
        initialContext = data to context,
        header = reactionHeader,
        footer = emptyList(),
        container = TileAncestor( *Array(5) { if (it == 4) reactionEditTile else TileParent(vertical = true) } ),
        onClick = null,
        controllerBuilder = { reaction, previous ->
            previous ?: ReactionEditController(reaction, data, context, page).also {
                it.onUpdate = { old, new, _ ->
                    data = data.updateReaction(old, new)
                }
                it.onDelete = { delete, _ ->
                    data = data.dropReaction(delete)
                }
            }
        },
        updateParent = { parent, items ->
            parent.body.forEachIndexed { index, tileInner ->
                (tileInner as TileParent).body = items.map { it.body[index] }
            }
        }
    )
    */

    val addFieldPredicateButton = iconButton(Icon("plus", Size.Small), ElementColor.Primary, true, size = Size.Small) {
        // sans champ dans le modèle, il n'y a rien à tester : on n'ajoute rien
        context.fields.firstOrNull()?.let { field ->
            this.data = data.copy(fieldPredicates = data.fieldPredicates + (field.id to Predicate(Operator.GreaterThan, 0f)))
        }
    }

    val fieldPredicatesController: MultipleController<
            Pair<Int, Predicate<Float>>, List<Field>, Columns, Column, FieldPredicateController
    > = columnsController(data.fieldPredicates, context.fields) { pair, previous ->
            previous ?: FieldPredicateController(page.appContext.locale, pair, context.fields,
            { old, new, _ -> if (old != new) this.data = data.updateFieldPredicate(old, new) },
            { delete, _ -> this.data = data.dropFieldPredicate(delete) })
        }

    val fieldInfluencesController =
        columnsController(context.fields.map { it.id to (data.fieldInfluences[it.id] ?: 0f) }, context.fields) { pair, previous ->
            previous ?: FieldChangeController(pair, context.fields) { old, new, _ ->
                if (old != new) {
                    this.data = data.updateFieldInfluence(new.first, new.second)
                }
            }
        }

    val addCountPredicateButton = iconButton(Icon("plus", Size.Small), ElementColor.Primary, true, size = Size.Small) {
        val predicate = AgentCountPredicate(entityId = -1, op = Operator.GreaterThan, count = 0)
        this.data = data.copy(agentCountPredicates = data.agentCountPredicates + predicate)
    }

    val countPredicatesController: MultipleController<AgentCountPredicate, List<Entity>, Columns, Column, CountPredicateController> =
        columnsController(data.agentCountPredicates, context.entities) { predicate, previous ->
            previous ?: CountPredicateController(
                page.appContext.locale, predicate, context.entities,
                { old, new, _ -> if (old != new) this.data = data.updateAgentCountPredicate(old, new) },
                { delete, _ -> this.data = data.dropAgentCountPredicate(delete) }
            )
        }

    val countPredicatesGroup = Column(
        Level(
            left = listOf(Label(page.i18n("Nb Neighbours"))),
            right = listOf(helpButton("Nb Neighbours", listOf(countPredicatesHelp)), addCountPredicateButton)
        ),
        countPredicatesController,
        size = ColumnSize.Full
    ).apply { hidden = expert }

    val fieldThresholdsGroup = Column(
        Level(
            left = listOf(Label(page.i18n("Field thresholds"))),
            right = listOf(helpButton("Field thresholds", listOf(fieldThresholdsHelp)), addFieldPredicateButton)
        ),
        fieldPredicatesController,
        size = ColumnSize.Full
    ).apply { hidden = !showFieldThresholds || context.fields.isEmpty() }

    val fieldInfluencesGroup = Column(
        Label(page.i18n("Field influences")),
        fieldInfluencesController,
        size = ColumnSize.Full
    ).apply { hidden = !showFieldInfluences || context.fields.isEmpty() }

    /** Walls of the neighbourhood this behaviour can see (same control as in the entity editor). */
    val boundaryConditionsController = BoundaryConditionsController(
        data.boundaryConditions, page
    ) { _, new -> this.data = this.data.copy(boundaryConditions = new) }

    val boundaryConditionsGroup = boundaryConditionsController.container

    override val container = editorBox(page.i18n("Behaviour"), behaviourIcon,
        // top block: information
        blockTitle(page.i18n("Misc")),
        HorizontalField(Label(page.i18n("Name")), nameController.container),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        // middle block: conditions (graphical predicates in normal mode, formula in expert
        // mode) and the walls of the visible neighbourhood
        HtmlWrapper(createHr().also { it.classList.add("centy-block-separator") }),
        blockTitle(page.i18n("Predicates")),
        agePredicatesGroup,
        fieldThresholdsGroup,
        countPredicatesGroup,
        formulaLine,
        boundaryConditionsGroup,
        // bottom block: speed, field influences, reactions and actions (expert mode)
        HtmlWrapper(createHr().also { it.classList.add("centy-block-separator") }),
        blockTitle("Reactions"),
        HorizontalField(Label(page.i18n("Speed")), probabilityController.container),
        fieldInfluencesGroup,
        Level(
            left = listOf(Label(page.i18n("Reactions"))),
            right = listOf(helpButton("Reactions", listOf(reactionsHelp)))
        ),
        transferHelp,
        reactionsController,
        transferHelp,
        actionsLine
    )

    init {
        // A single age predicate written by an older version becomes the first
        // line of the "simulation age" list, so every line is stored and edited
        // the same way. Idempotent: nothing happens once migrated.
        val migrated = data.migrateLegacyAgePredicate()
        if (migrated != data) this.data = migrated
    }

    override fun refresh() {
        addReactionButton.disabled = data.reaction.size >= 8

        nameController.refresh()
        descriptionController.refresh()
        probabilityController.refresh()
        agePredicatesController.refresh()
        formulaController.refresh()
        actionsController.refresh()
        mainReactiveController.refresh()
        mainProductController.refresh()
        reactionsController.refresh()

        fieldPredicatesController.refresh()
        fieldInfluencesController.refresh()
        countPredicatesController.refresh()

        // mode-dependent visibility
        agePredicatesGroup.hidden = expert
        formulaLine.hidden = !expert
        actionsLine.hidden = !expert
        countPredicatesGroup.hidden = expert
        fieldThresholdsGroup.hidden = !showFieldThresholds || context.fields.isEmpty()
        fieldInfluencesGroup.hidden = !showFieldInfluences || context.fields.isEmpty()
    }

}
