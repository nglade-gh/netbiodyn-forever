package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.client.controller.utils.*
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.GlobalVariable
import com.centyllion.model.PropertyType
import com.centyllion.model.isPropertyName
import org.w3c.dom.events.Event

/**
 * Éditeur de l'onglet Variables : une ligne par variable globale (nom, type, valeur initiale,
 * suppression), sur le même gabarit que les propriétés d'agent.
 */
class VariablesController(
    initial: List<GlobalVariable>,
    val page: BulmaPage,
    var onChange: (List<GlobalVariable>) -> Unit = { }
) {

    var variables: List<GlobalVariable> = initial
        private set

    var readOnly: Boolean = false
        set(value) {
            field = value
            render()
        }

    private val rows = Div()

    /** Contrôleurs des valeurs, exposés aux tutoriels (champ à guide). */
    private val valueControllers = mutableMapOf<String, EditableStringController>()

    fun valueController(name: String): EditableStringController? = valueControllers[name]

    private val addButton = Button(
        page.i18n("Add a variable"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        update(variables + freeVariable(), rerender = true)
    }

    private val helpButton = Button(
        page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info
    ) {
        val body = Section(
            p(page.i18n("A global variable has a name, a type and an initial value. The Variables tab is between Model and Settings; its value can be read everywhere in formulas with get(P, name) and changed during the run with set(P, name, value).")),
            Table(
                body = listOf(
                    helpLine("get(P, \"nom\")", "Lit la valeur courante de la variable ; le nom peut être entre guillemets ou nu : get(P, vitesse)."),
                    helpLine("set(P, \"nom\", valeur)", "Écrit la variable dans son type déclaré ; autorisé dans les actions d'un comportement et dans les méta-actions d'un modificateur. Un rembobinage remet la valeur initiale."),
                    helpLine("Types", "unsigned int, int, bool, double, positive double, string, vector2<double>, vector3<double>, matrix2<double>, matrix3<double>."),
                    helpLine("Vecteurs", "[1, 2] ou (1, 2), [1, 2, 3] ou (1, 2, 3) — vec2(...) et vec3(...) restent acceptés."),
                    helpLine("Matrices", "[[1, 2], [3, 4]] ou ((1, 2), (3, 4)) pour une 2×2 ; [[a, b, c], [d, e, f], [g, h, i]] ou ((a, b, c), (d, e, f), (g, h, i)) pour une 3×3."),
                    helpLine("Calcul matriciel", "m + n, m - n, m * n, m * v, v * m, m * 3, 3 * m, m / 3 ; transpose(m), det(m), inverse(m) ; abs(m) donne le déterminant."),
                    helpLine("Propriétés", "Les mêmes types, matrices comprises, sont disponibles pour les propriétés d'agent ; on les lit par get(\"nom\") et on y écrit par set(\"nom\", adresse, valeur).")
                ),
                fullWidth = true, striped = true
            )
        )
        page.modalDialog(page.i18n("Variables"), listOf(body), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    private fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(description)
    )

    val container: Div = Div(
        Level(
            left = listOf(p(page.i18n("Global variables are read with get(P, \"name\") in predicates and actions, and written with set(P, \"name\", value) in actions and meta-actions."))),
            right = listOf(helpButton)
        ),
        rows,
        Div(addButton)
    )

    init {
        render()
    }

    /** Reprend la liste du modèle sans la réécrire. */
    fun update(list: List<GlobalVariable>, rerender: Boolean = false) {
        if (list == variables) return
        variables = list
        if (rerender) render()
        onChange(list)
    }

    fun refresh() = render()

    private fun freeVariable(): GlobalVariable {
        var index = variables.size + 1
        while (variables.any { it.name == "v$index" }) index += 1
        return GlobalVariable(name = "v$index", type = PropertyType.DOUBLE, value = "0")
    }

    private fun render() {
        valueControllers.clear()
        rows.body = variables.mapIndexed { index, variable -> row(index, variable) }
        addButton.disabled = readOnly
    }

    private fun replace(index: Int, variable: GlobalVariable) {
        val list = variables.toMutableList()
        if (index !in list.indices) return
        list[index] = variable
        update(list)
    }

    private fun row(index: Int, variable: GlobalVariable): BulmaElement {
        val name = EditableStringController(variable.name, page.i18n("Name"), columns = 10) { _, new, _ ->
            replace(index, variable.copy(name = new))
        }
        name.readOnly = readOnly

        val type = Select(typeOptions(variable.type), rounded = true) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value
            val chosen = PropertyType.entries.firstOrNull { it.name == value } ?: variable.type
            replace(index, variable.copy(type = chosen))
        }
        type.disabled = readOnly

        val value = EditableStringController(variable.value, page.i18n("Value"), columns = 14) { _, new, _ ->
            replace(index, variable.copy(value = new))
        }
        value.readOnly = readOnly
        valueControllers[variable.name] = value

        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(variables.filterIndexed { i, _ -> i != index }, rerender = true)
        }
        delete.disabled = readOnly

        return Column(
            Level(
                left = listOf(numberLabel("${index + 1}")),
                center = listOf(variableField(name.container, type, value.container)),
                right = listOf(delete)
            ),
            message(variable)
        )
    }

    private fun numberLabel(text: String) = Label(text).apply {
        root.style.width = "1.75rem"
        root.style.minWidth = "1.75rem"
        root.style.textAlign = "right"
        root.style.marginRight = "0.75rem"
        root.classList.add("has-text-grey")
    }

    private fun message(variable: GlobalVariable): BulmaElement {
        val text = when {
            variable.name.isBlank() -> page.i18n("A variable has no name")
            !isPropertyName(variable.name) ->
                page.i18n("A name starts with a letter or _, then letters, digits or _: no space, no other character")
            variables.count { it.name == variable.name } > 1 ->
                page.i18n("The variable '%0' is declared twice", variable.name)
            else -> variable.valueProblem
        }
        return Value(text ?: "")
    }

    private fun variableField(nameField: Field, typeCell: ControlElement, valueField: Field): Field {
        nameField.root.style.flex = "none"
        nameField.root.style.width = "11rem"
        nameField.root.style.minWidth = "0"
        valueField.root.style.flex = "1 1 auto"
        valueField.root.style.minWidth = "0"
        val typeControl = Control(typeCell).apply {
            root.style.flex = "none"
            root.style.width = "9rem"
        }
        val field = Field(nameField, typeControl, valueField, addons = true)
        field.root.style.width = "100%"
        return field
    }

    private fun typeOptions(current: PropertyType): List<Option> =
        (listOf(current) + PropertyType.entries.filter { it != current })
            .map { Option(typeLabel(it), it.name) }

    private fun typeLabel(type: PropertyType): String = page.i18n(
        when (type) {
            PropertyType.UINT -> "unsigned int"
            PropertyType.INT -> "int"
            PropertyType.BOOL -> "bool"
            PropertyType.DOUBLE -> "double"
            PropertyType.POSITIVE_DOUBLE -> "positive double"
            PropertyType.VECTOR2 -> "vector2<double>"
            PropertyType.VECTOR3 -> "vector3<double>"
            PropertyType.MATRIX2 -> "matrix2<double>"
            PropertyType.MATRIX3 -> "matrix3<double>"
            PropertyType.STRING -> "string"
        }
    )
}
