package com.centyllion.client.controller.model

import bulma.*
import bulma.extension.Switch
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.utils.EditableStringController
import com.centyllion.client.controller.utils.blockSeparator
import com.centyllion.client.controller.utils.blockTitle
import com.centyllion.client.controller.utils.editorBox
import com.centyllion.client.page.BulmaPage
import com.centyllion.model.*
import kotlinx.browser.window
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable
import bulma.Field as BField

/**
 * Éditeur d'un export de données (onglet Modèle) : blocs **Informations** (nom, fichier,
 * description, activation, séparateurs, aide), **Construction des colonnes** (prédicat global
 * et liste ordonnée de colonnes) et **Aperçu** (nom des colonnes et quelques lignes types).
 *
 * Comme les autres éditeurs, les lignes ne sont reconstruites qu'à l'ajout, à la suppression, au
 * changement de source/type ou de mode ; une saisie relit la colonne courante dans le modèle.
 */
class ExportEditController(
    initialData: Export,
    initialContext: EntityModel,
    val page: BulmaPage,
    initialMode: ExpertiseMode = ExpertiseMode.Expert,
    val previewHistory: () -> List<ExportHistoryEntry> = { emptyList() },
    var onUpdate: (old: Export, new: Export, controller: ExportEditController) -> Unit = { _, _, _ -> }
) : Controller<Export, EntityModel, Div> {

    /** Niveau d'expertise : prédicat graphique en Avancé, formule en Expert. */
    var mode: ExpertiseMode by observable(initialMode) { _, old, new ->
        if (old != new) renderPredicate()
    }

    override var data: Export by observable(initialData) { _, old, new ->
        if (old != new) {
            nameController.data = new.name
            fileNameController.data = new.fileName
            descriptionController.data = new.description
            enabledSwitch.checked = new.enabled
            syncSelect(separatorSelect, ExportSeparator.entries.indexOf(new.separator))
            syncSelect(decimalSelect, ExportDecimalSeparator.entries.indexOf(new.decimalSeparator))
            onUpdate(old, new, this@ExportEditController)
        }
        refresh()
    }

    override var context: EntityModel by observable(initialContext) { _, old, new ->
        if (old != new) refresh()
    }

    override var readOnly: Boolean by observable(false) { _, _, new ->
        nameController.readOnly = new
        fileNameController.readOnly = new
        descriptionController.readOnly = new
        enabledSwitch.disabled = new
        separatorSelect.disabled = new
        decimalSelect.disabled = new
        addColumnButton.disabled = new
        renderColumns()
        renderPredicate()
    }

    // ------------------------------------------------------------------ informations

    val enabledSwitch = Switch(
        page.i18n("Active"), checked = data.enabled, rounded = true, outlined = true
    ) { _, checked -> this.data = this.data.copy(enabled = checked) }

    val nameController = EditableStringController(data.name, page.i18n("Name")) { _, new, _ ->
        this.data = this.data.copy(name = new)
    }

    val fileNameController = EditableStringController(
        data.fileName, page.i18n("File name"), columns = 20,
        isValid = { value ->
            val name = value.trim()
            when {
                name.isEmpty() -> page.i18n("An export needs a file name")
                !isExportFileName(name) -> page.i18n("A file name starts with a letter or _, then letters, digits, '.' or '-' (no space)")
                else -> null
            }
        }
    ) { _, new, _ ->
        val name = new.trim()
        if (isExportFileName(name)) this.data = this.data.copy(fileName = name)
    }

    val descriptionController = EditableStringController(data.description, page.i18n("Description"), columns = 40) { _, new, _ ->
        this.data = this.data.copy(description = new)
    }

    private fun separatorLabel(separator: ExportSeparator): String = when (separator) {
        ExportSeparator.Tab -> page.i18n("Tabulation")
        ExportSeparator.Comma -> page.i18n("Comma")
        ExportSeparator.Semicolon -> page.i18n("Semicolon")
        ExportSeparator.Pipe -> page.i18n("Vertical bar")
        ExportSeparator.Slash -> page.i18n("Slash")
    }

    private fun decimalLabel(decimal: ExportDecimalSeparator): String = when (decimal) {
        ExportDecimalSeparator.Dot -> "."
        ExportDecimalSeparator.Comma -> ","
    }

    val separatorSelect = Select(
        ExportSeparator.entries.map { Option(separatorLabel(it), it.id) },
        rounded = true,
        selectedIndex = ExportSeparator.entries.indexOf(data.separator)
    ) { _: Event, selected: List<Option> ->
        val id = selected.firstOrNull()?.value
        val chosen = ExportSeparator.entries.firstOrNull { it.id == id } ?: return@Select
        if (chosen != data.separator) this.data = this.data.copy(separator = chosen)
    }

    val decimalSelect = Select(
        ExportDecimalSeparator.entries.map { Option(decimalLabel(it), it.id) },
        rounded = true,
        selectedIndex = ExportDecimalSeparator.entries.indexOf(data.decimalSeparator)
    ) { _: Event, selected: List<Option> ->
        val id = selected.firstOrNull()?.value
        val chosen = ExportDecimalSeparator.entries.firstOrNull { it.id == id } ?: return@Select
        if (chosen != data.decimalSeparator) this.data = this.data.copy(decimalSeparator = chosen)
    }

    private fun syncSelect(select: Select, index: Int) {
        if (index < 0) return
        select.selectedIndex = index
        window.setTimeout({ select.selectedIndex = index }, 0)
    }

    // ------------------------------------------------------------------ colonnes

    private val columnsRows = Div()

    private val addColumnButton = Button(
        page.i18n("Add a column"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small
    ) {
        val column = ExportColumn(
            name = freeColumnName(),
            type = ExportColumnType.NUMBER,
            source = ExportSource.FORMULA,
            formula = ""
        )
        update(data.copy(columns = data.columns + column), renderColumns = true)
    }

    private fun freeColumnName(): String {
        var index = data.columns.size + 1
        while (data.columns.any { it.name == "col$index" }) index += 1
        return "col$index"
    }

    private fun renderColumns() {
        columnsRows.body = data.columns.mapIndexed { index, column -> columnRow(index, column) }
    }

    private fun typeLabel(type: ExportColumnType): String = when (type) {
        ExportColumnType.NUMBER -> page.i18n("Number")
        ExportColumnType.BOOLEAN -> page.i18n("Boolean")
        ExportColumnType.STRING -> page.i18n("String")
    }

    private fun sourceLabel(source: ExportSource): String = when (source) {
        ExportSource.FORMULA -> page.i18n("Formula")
        ExportSource.STEP -> page.i18n("Step")
        ExportSource.AGENT_COUNT -> page.i18n("Agent count")
        ExportSource.TOTAL_AGENTS -> page.i18n("Total agents")
        ExportSource.AGENT_POSITION_X -> page.i18n("Mean X of agents")
        ExportSource.AGENT_POSITION_Y -> page.i18n("Mean Y of agents")
        ExportSource.AGENT_PROPERTY -> page.i18n("Agent property")
        ExportSource.MEASURE -> page.i18n("Sensor property")
        ExportSource.FIELD -> page.i18n("Field aggregate")
    }

    private fun aggregateLabel(operation: MeasureOperation): String = page.i18n(
        when (operation) {
            MeasureOperation.SUM -> "sum"
            MeasureOperation.MEAN -> "mean"
            MeasureOperation.MIN -> "minimum"
            MeasureOperation.MAX -> "maximum"
            else -> "sum"
        }
    )

    private fun aggregateSelect(current: MeasureOperation?, onChange: (MeasureOperation) -> Unit): FieldElement {
        val aggregates = listOf(MeasureOperation.SUM, MeasureOperation.MEAN, MeasureOperation.MIN, MeasureOperation.MAX)
        val chosen = current?.takeIf { it in aggregates } ?: MeasureOperation.SUM
        val ordered = listOf(chosen) + aggregates.filter { it != chosen }
        val select = Select(ordered.map { Option(aggregateLabel(it), it.name) }, rounded = true) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value
            MeasureOperation.entries.firstOrNull { it.name == value && it in aggregates }?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun entitySelect(current: Int?, includeAll: Boolean, onChange: (Int?) -> Unit): FieldElement {
        val entities = context.entities
        if (entities.isEmpty() && !includeAll) {
            return BField(Label(page.i18n("No agent type")).apply { root.classList.add("has-text-danger") })
        }
        val allOption = Option(page.i18n("All agents"), "")
        val entityOptions = entities.map { Option("${it.label()} (${it.id})", "${it.id}") }
        val currentOption = if (current == null) allOption else entityOptions.firstOrNull { it.value == "${current}" } ?: allOption
        val others = if (current == null) entityOptions else listOf(allOption) + entityOptions.filter { it.value != "${current}" }
        val options = if (includeAll) listOf(currentOption) + others else {
            val onlyEntities = entityOptions
            val currentEntity = if (current == null) onlyEntities.firstOrNull() else onlyEntities.firstOrNull { it.value == "${current}" } ?: onlyEntities.firstOrNull()
            if (currentEntity == null) return BField(Label(page.i18n("No agent type")).apply { root.classList.add("has-text-danger") })
            listOf(currentEntity) + onlyEntities.filter { it.value != currentEntity.value }
        }
        val select = Select(options, rounded = true) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value ?: return@Select
            onChange(value.toIntOrNull())
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun propertySelect(current: String?, onChange: (String) -> Unit): FieldElement {
        val names = (context.entities.flatMap { entity -> entity.properties.map { it.name } }.distinct() + AGE_PROPERTY).distinct()
        val chosen = current?.takeIf { it in names } ?: names.firstOrNull()
            ?: return BField(Label(page.i18n("No agent property")).apply { root.classList.add("has-text-danger") })
        val ordered = listOf(chosen) + names.filter { it != chosen }
        val select = Select(ordered.map { Option(it, it) }, rounded = true) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun measureSelect(current: Int?, onChange: (Int) -> Unit): FieldElement {
        val measures = context.measures
        if (measures.isEmpty()) {
            return BField(Label(page.i18n("No sensor")).apply { root.classList.add("has-text-danger") })
        }
        val chosen = measures.firstOrNull { it.id == current } ?: measures.first()
        val ordered = listOf(chosen) + measures.filter { it.id != chosen.id }
        val select = Select(
            ordered.map { Option("${it.label} (${it.id})", "${it.id}") }, rounded = true
        ) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.toIntOrNull()?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun measurePropertySelect(measureId: Int?, current: String?, onChange: (String) -> Unit): FieldElement {
        val measure = context.measures.firstOrNull { it.id == measureId } ?: context.measures.firstOrNull()
            ?: return BField(Label(page.i18n("No sensor")).apply { root.classList.add("has-text-danger") })
        val names = measure.properties.map { it.name }
        val chosen = current?.takeIf { it in names } ?: names.firstOrNull()
            ?: return BField(Label(page.i18n("No sensor property")).apply { root.classList.add("has-text-danger") })
        val ordered = listOf(chosen) + names.filter { it != chosen }
        val select = Select(ordered.map { Option(it, it) }, rounded = true) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun fieldSelect(current: Int?, onChange: (Int) -> Unit): FieldElement {
        val fields = context.fields
        if (fields.isEmpty()) {
            return BField(Label(page.i18n("No field")).apply { root.classList.add("has-text-danger") })
        }
        val chosen = fields.firstOrNull { it.id == current } ?: fields.first()
        val ordered = listOf(chosen) + fields.filter { it.id != chosen.id }
        val select = Select(
            ordered.map { Option("${it.label()} (${it.id})", "${it.id}") }, rounded = true
        ) { _: Event, selected: List<Option> ->
            selected.firstOrNull()?.value?.toIntOrNull()?.let(onChange)
        }
        select.disabled = readOnly
        return BField(Control(select))
    }

    private fun defaultsForSource(column: ExportColumn, source: ExportSource): ExportColumn = when (source) {
        ExportSource.FORMULA -> column
        ExportSource.STEP, ExportSource.TOTAL_AGENTS -> column.copy(type = ExportColumnType.NUMBER)
        ExportSource.AGENT_COUNT -> column.copy(
            type = ExportColumnType.NUMBER,
            entity = column.entity ?: context.entities.firstOrNull()?.id
        )
        ExportSource.AGENT_POSITION_X, ExportSource.AGENT_POSITION_Y -> column.copy(type = ExportColumnType.NUMBER)
        ExportSource.AGENT_PROPERTY -> column.copy(
            type = ExportColumnType.NUMBER,
            aggregate = column.aggregate ?: MeasureOperation.SUM,
            property = column.property ?: (context.entities.flatMap { g -> g.properties.map { it.name } }.firstOrNull() ?: AGE_PROPERTY)
        )
        ExportSource.MEASURE -> {
            val measure = context.measures.firstOrNull { it.id == column.measure } ?: context.measures.firstOrNull()
            column.copy(
                type = ExportColumnType.NUMBER,
                measure = measure?.id,
                measureProperty = column.measureProperty?.takeIf { name -> measure?.properties?.any { it.name == name } == true }
                    ?: measure?.properties?.firstOrNull()?.name
            )
        }
        ExportSource.FIELD -> column.copy(
            type = ExportColumnType.NUMBER,
            field = column.field ?: context.fields.firstOrNull()?.id,
            aggregate = column.aggregate ?: MeasureOperation.SUM
        )
    }

    private fun columnRow(index: Int, column: ExportColumn): BulmaElement {
        val nameField = EditableStringController(
            column.name, page.i18n("Name"), columns = 10,
            isValid = { value ->
                val name = value.trim()
                when {
                    name.isEmpty() -> page.i18n("An export column has no name")
                    !isExportColumnName(name) -> page.i18n("A column name starts with a letter or _, then letters, digits, '.' or '-' (no space)")
                    else -> null
                }
            }
        ) { _, new, _ ->
            val name = new.trim()
            if (isExportColumnName(name)) editColumn(index) { it.copy(name = name) }
        }
        nameField.readOnly = readOnly

        val typeSelect = Select(
            (listOf(column.type) + ExportColumnType.entries.filter { it != column.type })
                .map { Option(typeLabel(it), it.name) },
            rounded = true
        ) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value
            val chosen = ExportColumnType.entries.firstOrNull { it.name == value } ?: return@Select
            editColumn(index) { it.copy(type = chosen) }
        }
        typeSelect.disabled = readOnly || column.source != ExportSource.FORMULA

        val sourceOptions = listOf(
            Option(sourceLabel(ExportSource.FORMULA), ExportSource.FORMULA.name),
            Option(sourceLabel(ExportSource.STEP), ExportSource.STEP.name),
            Option(sourceLabel(ExportSource.AGENT_COUNT), ExportSource.AGENT_COUNT.name),
            Option(sourceLabel(ExportSource.TOTAL_AGENTS), ExportSource.TOTAL_AGENTS.name),
            Option(sourceLabel(ExportSource.AGENT_POSITION_X), ExportSource.AGENT_POSITION_X.name),
            Option(sourceLabel(ExportSource.AGENT_POSITION_Y), ExportSource.AGENT_POSITION_Y.name),
            Option(sourceLabel(ExportSource.AGENT_PROPERTY), ExportSource.AGENT_PROPERTY.name),
            Option(sourceLabel(ExportSource.MEASURE), ExportSource.MEASURE.name),
            Option(sourceLabel(ExportSource.FIELD), ExportSource.FIELD.name),
        )
        val sourceSelect = Select(
            sourceOptions, rounded = true, selectedIndex = ExportSource.entries.indexOf(column.source)
        ) { _: Event, selected: List<Option> ->
            val value = selected.firstOrNull()?.value
            val chosen = ExportSource.entries.firstOrNull { it.name == value } ?: return@Select
            if (chosen != column.source) {
                editColumn(index, renderColumns = true) { defaultsForSource(it.copy(source = chosen), chosen) }
            }
        }
        sourceSelect.disabled = readOnly

        val arguments: List<FieldElement> = when (column.source) {
            ExportSource.FORMULA -> {
                val formula = EditableStringController(
                    column.formula, page.i18n("Formula"), columns = 18,
                    isValid = { value ->
                        if (value.isBlank()) page.i18n("The formula is empty")
                        else validateExportFormula(value, column.type, context)
                    }
                ) { _, new, _ ->
                    editColumn(index) { it.copy(formula = new) }
                }
                formula.readOnly = readOnly
                listOf(formula.container)
            }

            ExportSource.STEP, ExportSource.TOTAL_AGENTS -> listOf(
                BField(Label("—").apply { root.classList.add("has-text-grey") })
            )

            ExportSource.AGENT_COUNT -> listOf(
                entitySelect(column.entity, includeAll = false) { entity -> editColumn(index) { it.copy(entity = entity) } }
            )

            ExportSource.AGENT_POSITION_X, ExportSource.AGENT_POSITION_Y -> listOf(
                entitySelect(column.entity, includeAll = true) { entity -> editColumn(index) { it.copy(entity = entity) } }
            )

            ExportSource.AGENT_PROPERTY -> listOf(
                entitySelect(column.entity, includeAll = true) { entity -> editColumn(index) { it.copy(entity = entity) } },
                aggregateSelect(column.aggregate) { op -> editColumn(index) { it.copy(aggregate = op) } },
                propertySelect(column.property) { property -> editColumn(index) { it.copy(property = property) } },
            )

            ExportSource.MEASURE -> listOf(
                measureSelect(column.measure) { measureId ->
                    val measure = context.measures.firstOrNull { it.id == measureId }
                    editColumn(index, renderColumns = true) {
                        it.copy(measure = measureId, measureProperty = measure?.properties?.firstOrNull()?.name)
                    }
                },
                measurePropertySelect(column.measure, column.measureProperty) { property ->
                    editColumn(index) { it.copy(measureProperty = property) }
                },
            )

            ExportSource.FIELD -> listOf(
                fieldSelect(column.field) { fieldId -> editColumn(index) { it.copy(field = fieldId) } },
                aggregateSelect(column.aggregate) { op -> editColumn(index) { it.copy(aggregate = op) } },
            )
        }

        val moveUp = iconButton(Icon("arrow-up", Size.Small), ElementColor.Info, true, size = Size.Small) {
            moveColumn(index, -1)
        }
        moveUp.disabled = readOnly || index == 0
        val moveDown = iconButton(Icon("arrow-down", Size.Small), ElementColor.Info, true, size = Size.Small) {
            moveColumn(index, 1)
        }
        moveDown.disabled = readOnly || index == data.columns.lastIndex
        val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
            update(data.copy(columns = data.columns.filterIndexed { i, _ -> i != index }), renderColumns = true)
        }
        delete.disabled = readOnly

        val fields: List<FieldElement> = listOf<FieldElement>(
            nameField.container, Control(typeSelect), Control(sourceSelect)
        ) + arguments
        return Level(
            center = listOf(BField(*fields.toTypedArray(), grouped = true)),
            right = listOf(moveUp, moveDown, delete),
            mobile = true
        )
    }

    private fun moveColumn(index: Int, step: Int) {
        val target = index + step
        if (index !in data.columns.indices || target !in data.columns.indices) return
        val columns = data.columns.toMutableList()
        val moved = columns[index]
        columns[index] = columns[target]
        columns[target] = moved
        update(data.copy(columns = columns), renderColumns = true)
    }

    private fun editColumn(index: Int, renderColumns: Boolean = false, transform: (ExportColumn) -> ExportColumn) {
        val columns = data.columns.toMutableList()
        val current = columns.getOrNull(index) ?: return
        val updated = transform(current)
        if (updated == current) return
        columns[index] = updated
        update(data.copy(columns = columns), renderColumns = renderColumns)
    }

    // ------------------------------------------------------------------ prédicat global

    private val predicateRows = Div()

    private fun renderPredicate() {
        val block = Div().apply { root.style.marginBottom = "0.75rem" }
        if (mode == ExpertiseMode.Expert) {
            val formula = EditableStringController(
                data.predicate, page.i18n("Predicate"), columns = 36,
                isValid = { value -> if (value.isBlank()) null else validateExportPredicate(value, context) }
            ) { _, new, _ -> this.data = this.data.copy(predicate = new) }
            formula.readOnly = readOnly
            block.body = listOf(
                HorizontalField(Label(page.i18n("Add-row predicate")), formula.container),
                p(page.i18n("Empty predicate: one row is added at every step. The formula is evaluated at the end of the step, outside any cell."))
            )
            predicateRows.body = listOf(block)
            return
        }
        val atoms = ExportPredicates.fromFormula(data.predicate)
        if (atoms == null) {
            val note = p(page.i18n("This predicate is not a conjunction of lines (||, !, arithmetic or another call): it can be edited in expert mode only."))
            note.root.classList.add("is-size-7", "has-text-grey")
            predicateRows.body = listOf(
                HorizontalField(Label(page.i18n("Add-row predicate")), BField(Label(data.predicate).apply { root.style.whiteSpace = "pre-line" })),
                note
            )
            return
        }
        val rows = Div()
        val add = Button(page.i18n("Add predicate"), Icon("plus"), color = ElementColor.Info, rounded = true, size = Size.Small) {
            val entity = context.entities.firstOrNull()?.id
            val atom = if (entity != null) ExportAtom(ExportAtomKind.POPULATION, entity = entity, op = Operator.GreaterThanOrEquals, constant = 0.0)
            else ExportAtom(ExportAtomKind.STEP, op = Operator.GreaterThanOrEquals, constant = 0.0)
            setPredicate(atoms + atom)
        }
        add.disabled = readOnly

        fun operatorSelect(current: Operator, onChange: (Operator) -> Unit): Select {
            val all = listOf(
                Operator.LessThan to "<", Operator.LessThanOrEquals to "<=",
                Operator.Equals to "==", Operator.NotEquals to "!=",
                Operator.GreaterThan to ">", Operator.GreaterThanOrEquals to ">=",
            )
            val ordered = listOf(all.first { it.first == current }) + all.filter { it.first != current }
            val select = Select(ordered.map { (_, label) -> Option(label, label) }, rounded = true) { _: Event, selected: List<Option> ->
                val label = selected.firstOrNull()?.value ?: return@Select
                all.firstOrNull { it.second == label }?.first?.let(onChange)
            }
            select.disabled = readOnly
            return select
        }

        fun atomRow(index: Int, atom: ExportAtom): BulmaElement {
            fun change(transform: (ExportAtom) -> ExportAtom) {
                val list = atoms.toMutableList()
                list[index] = transform(list[index])
                setPredicate(list)
            }
            val kindSelect = Select(
                ExportAtomKind.entries.map { kind ->
                    Option(page.i18n(when (kind) {
                        ExportAtomKind.STEP -> "Step"
                        ExportAtomKind.POPULATION -> "Agent count"
                        ExportAtomKind.TOTAL_AGENTS -> "Total agents"
                        ExportAtomKind.MEASURE -> "Sensor property"
                    }), kind.name)
                },
                rounded = true,
                selectedIndex = ExportAtomKind.entries.indexOf(atom.kind)
            ) { _: Event, selected: List<Option> ->
                val chosen = ExportAtomKind.entries.firstOrNull { it.name == selected.firstOrNull()?.value } ?: return@Select
                when (chosen) {
                    ExportAtomKind.STEP -> change { ExportAtom(ExportAtomKind.STEP, op = it.op, constant = it.constant) }
                    ExportAtomKind.POPULATION -> {
                        val entity = context.entities.firstOrNull()?.id ?: 0
                        change { ExportAtom(ExportAtomKind.POPULATION, entity = entity, op = it.op, constant = it.constant) }
                    }
                    ExportAtomKind.TOTAL_AGENTS -> change { ExportAtom(ExportAtomKind.TOTAL_AGENTS, op = it.op, constant = it.constant) }
                    ExportAtomKind.MEASURE -> {
                        val measure = context.measures.firstOrNull()
                        change {
                            ExportAtom(
                                ExportAtomKind.MEASURE, measure = measure?.id,
                                property = measure?.properties?.firstOrNull()?.name, op = it.op, constant = it.constant
                            )
                        }
                    }
                }
                renderPredicate()
            }
            kindSelect.disabled = readOnly

            val arguments: List<FieldElement> = when (atom.kind) {
                ExportAtomKind.STEP, ExportAtomKind.TOTAL_AGENTS -> emptyList()
                ExportAtomKind.POPULATION -> listOf(
                    entitySelect(atom.entity, includeAll = false) { entity -> change { it.copy(entity = entity) } }
                )
                ExportAtomKind.MEASURE -> listOf(
                    measureSelect(atom.measure) { measureId ->
                        val measure = context.measures.firstOrNull { it.id == measureId }
                        change { it.copy(measure = measureId, property = measure?.properties?.firstOrNull()?.name) }
                        renderPredicate()
                    },
                    measurePropertySelect(atom.measure, atom.property) { property -> change { it.copy(property = property) } }
                )
            }
            val opSelect = operatorSelect(atom.op) { op -> change { it.copy(op = op) } }
            val valueField = EditableStringController(
                if (atom.constant % 1.0 == 0.0) atom.constant.toLong().toString() else atom.constant.toString(),
                page.i18n("Value"), columns = 4,
                isValid = { text -> if (text.trim().replace(',', '.').toDoubleOrNull() == null) page.i18n("A number is expected") else null }
            ) { _, new, _ ->
                new.trim().replace(',', '.').toDoubleOrNull()?.let { value -> change { it.copy(constant = value) } }
            }
            valueField.readOnly = readOnly
            val erase = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small) {
                setPredicate(atoms.filterIndexed { i, _ -> i != index })
            }
            erase.disabled = readOnly
            return Level(
                center = listOf(BField(Control(kindSelect), *arguments.toTypedArray(), Control(opSelect), valueField.container, grouped = true)),
                right = listOf(erase),
                mobile = true
            )
        }
        rows.body = atoms.mapIndexed { index, atom -> atomRow(index, atom) }
        block.body = listOf(
            Level(left = listOf(Label(page.i18n("Add-row predicate")).apply { root.classList.add("has-text-weight-bold") }), right = listOf(add), mobile = true),
            rows
        )
        predicateRows.body = listOf(block)
    }

    private fun setPredicate(atoms: List<ExportAtom>) {
        this.data = this.data.copy(predicate = ExportPredicates.toFormula(atoms))
        renderPredicate()
    }

    // ------------------------------------------------------------------ aperçu

    private val previewCaption = Label("").apply {
        root.classList.add("is-size-7", "has-text-grey")
    }

    private val previewContainer = Div()

    private fun renderPreview() {
        val columns = data.columns
        if (columns.isEmpty()) {
            previewCaption.text = page.i18n("No column yet")
            previewContainer.body = listOf(Label(page.i18n("Add a column to see the preview")).apply {
                root.classList.add("has-text-grey")
            })
            return
        }
        val header = TableRow(
            TableCell("step").apply { root.classList.add("has-text-weight-bold") },
            *columns.map {
                TableCell(it.name.ifBlank { "?" }).apply { root.classList.add("has-text-weight-bold") }
            }.toTypedArray()
        )
        val history = previewHistory().take(3)
        val body = if (history.isNotEmpty()) {
            history.map { entry ->
                TableRow(
                    TableCell(entry.step.toString()),
                    *columns.mapIndexed { index, _ ->
                        TableCell(formatExportValue(entry.values.getOrNull(index), data.decimalSeparator))
                    }.toTypedArray()
                )
            }
        } else {
            // quelques lignes types quand aucune donnée n'a encore été collectée
            (0 until 3).map { row ->
                TableRow(
                    TableCell("${row + 1}"),
                    *columns.map { column ->
                        TableCell(when (column.type) {
                            ExportColumnType.NUMBER -> "$row"
                            ExportColumnType.BOOLEAN -> if (row % 2 == 0) "TRUE" else "FALSE"
                            ExportColumnType.STRING -> "text ${row + 1}"
                        })
                    }.toTypedArray()
                )
            }
        }
        previewCaption.text = if (history.isNotEmpty())
            page.i18n("First %0 rows collected", history.size)
        else page.i18n("Column names and type examples (no row collected yet)")
        previewContainer.body = listOf(Table(body = listOf(header) + body, fullWidth = true, striped = true))
    }

    // ------------------------------------------------------------------ aide

    private fun helpLine(name: String, description: String) = TableRow(
        TableCell(name).apply { root.classList.add("has-text-weight-bold") },
        TableCell(description),
    )

    private val help = Section(
        p("Un export de données décrit un tableau (dataframe) : une ligne par pas où le prédicat global est vrai, une colonne par valeur calculée. Il n'agit jamais sur la simulation."),
        Table(
            body = listOf(
                helpLine(page.i18n("Name"), "Nom affiché dans l'explorateur et l'éditeur"),
                helpLine(page.i18n("File name"), "Nom du fichier CSV écrit (sans espace : une lettre ou _, puis lettres, chiffres, '.' ou '-') ; l'extension .csv est ajoutée si elle manque. Un fichier existant est écrasé"),
                helpLine(page.i18n("Active"), "Allume ou éteint l'échantillonnage des lignes (même rôle que le témoin radio de l'explorateur et que Set(X, id, ON|OFF))"),
                helpLine(page.i18n("Column separator"), "Séparateur écrit entre les colonnes : tabulation (défaut), virgule, point-virgule, barre verticale ou barre oblique"),
                helpLine(page.i18n("Decimal mark"), "Marque décimale des nombres écrits dans le CSV : point (défaut) ou virgule"),
                helpLine(page.i18n("Add-row predicate"), "Facultatif. Une ligne est ajoutée au pas courant si le prédicat est vrai ; vide = tous les pas. En mode Avancé : lignes graphiques en conjonction (pas, nombre d'agents d'un type, total des agents, propriété de mesure) ; en mode Expert : formule booléenne libre, rand() autorisé"),
            ),
            fullWidth = true, striped = true
        ),
        SubTitle(page.i18n("Columns")),
        Table(
            body = listOf(
                helpLine(page.i18n("Name"), "Obligatoire : une lettre ou _, puis lettres, chiffres, '.' ou '-' (pas d'espace ni d'autre symbole)"),
                helpLine(page.i18n("Type"), "Un seul type par colonne : Number, Boolean (TRUE/FALSE) ou String"),
                helpLine(page.i18n("Formula"), "Première entrée de la liste des sources : une formule libre, typée par le type de la colonne. Les opérations (+, -, *, sin, …), measure(...), count(id) (agents du type id dans la grille entière), count(-1) (tous les agents), count(-2) (cases vides), count(id, x, y) (voisins autour de la case absolue), field(id, x, y), agent(x, y), ageAt(x, y), rand(...), get(P, nom) et les tests d'état Is... y sont disponibles ; get(...) et age(n) sont refusés (pas de case courante)"),
                helpLine(page.i18n("Step"), "Numéro du pas courant"),
                helpLine(page.i18n("Agent count"), "Nombre d'agents d'un type dans la grille entière"),
                helpLine(page.i18n("Total agents"), "Nombre total d'agents dans la grille"),
                helpLine(page.i18n("Mean X of agents") + " / " + page.i18n("Mean Y of agents"), "Position moyenne (x ou y) des agents, de tous les types ou d'un type"),
                helpLine(page.i18n("Agent property"), "Somme, moyenne, minimum ou maximum d'une propriété d'agent (age comprise) sur tous les agents ou un type"),
                helpLine(page.i18n("Sensor property"), "Dernière valeur échantillonnée d'une propriété de mesure (respecte la cadence de la mesure)"),
                helpLine(page.i18n("Field aggregate"), "Somme, moyenne, minimum ou maximum d'un champ sur toute la grille"),
            ),
            fullWidth = true, striped = true
        ),
        p("Les colonnes sont échantillonnées en fin de pas, après les mesures : une colonne measure(...) lit donc l'échantillon consolidé du pas courant. L'ordre des colonnes est celui de la liste (boutons monter/descendre) ; le CSV ajoute une colonne step en premier."),
        SubTitle(page.i18n("CSV and meta-actions")),
        p("Le bouton CSV de la ligne (icône fichier CSV) ou la méta-action WriteExport(id) d'un modificateur écrit l'historique collecté depuis le début de la course dans exports/<fichier> du dossier de travail (le fichier existant est écrasé), ou le télécharge sans dossier. Set(X, id, ON|OFF) allume ou éteint l'export ; IsActive(X, id) lit son état. Le rewind vide l'historique et restaure l'état d'activation."),
    )

    private fun helpButton() = Button(page.i18n("Help"), Icon("question-circle"), size = Size.Small, color = ElementColor.Info) {
        page.modalDialog(page.i18n("Data export"), listOf(help), Button(page.i18n("Close"), color = ElementColor.Primary) {})
    }

    // ------------------------------------------------------------------ diagnostic

    private val problemsLabel = Label("").apply {
        root.style.color = "#f14668"
        root.style.whiteSpace = "pre-line"
    }

    private fun problems(): String = buildList {
        data.diagnose(context, page.appContext.locale, this)
    }.joinToString("\n") { it.message }

    // ------------------------------------------------------------------ mise à jour

    private fun update(
        export: Export,
        renderColumns: Boolean = false
    ) {
        val changed = export != data
        data = export
        if (renderColumns && changed) this.renderColumns()
        if (changed) {
            renderPredicate()
            renderPreview()
        }
    }

    init {
        renderColumns()
        renderPredicate()
        renderPreview()
    }

    override val container = editorBox(
        page.i18n("Data export"), "file-csv",
        blockTitle(page.i18n("Informations")),
        HorizontalField(
            Label(page.i18n("Name")),
            nameController.container,
            BField(Control(Label("ID = ${data.id}"))),
            BField(Control(helpButton()))
        ),
        HorizontalField(Label(page.i18n("File name")), fileNameController.container),
        HorizontalField(Label(page.i18n("Description")), descriptionController.container),
        HorizontalField(Label(page.i18n("Active")), BField(enabledSwitch)),
        HorizontalField(Label(page.i18n("Column separator")), BField(Control(separatorSelect))),
        HorizontalField(Label(page.i18n("Decimal mark")), BField(Control(decimalSelect))),
        blockSeparator(),
        blockTitle(page.i18n("Columns")),
        Level(right = listOf(addColumnButton), mobile = true),
        predicateRows,
        columnsRows,
        blockSeparator(),
        blockTitle(page.i18n("Preview")),
        previewCaption,
        previewContainer,
        problemsLabel
    )

    override fun refresh() {
        nameController.refresh()
        fileNameController.refresh()
        descriptionController.refresh()
        val text = problems()
        problemsLabel.text = text
        problemsLabel.root.style.display = if (text.isEmpty()) "none" else ""
        renderPreview()
    }
}
