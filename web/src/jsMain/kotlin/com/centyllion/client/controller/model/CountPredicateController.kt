package com.centyllion.client.controller.model

import com.centyllion.model.colorToCss
import bulma.*
import com.centyllion.i18n.Locale
import com.centyllion.model.AgentCountPredicate
import com.centyllion.model.COUNT_ALL_AGENTS
import com.centyllion.model.COUNT_EMPTY_CELLS
import com.centyllion.model.Entity
import com.centyllion.model.Operator
import kotlinx.browser.window
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

/**
 * One "number of neighbours" predicate line: [Nb] [entity] [relation] [value 0..8] [delete].
 *
 * The predicate counts neighbour cells (8 directions). The entity drop-down selects
 * which agents are counted: "all agents" ([AgentCountPredicate.entityId] < 0) or one
 * entity only (the equivalent of `count(entityId)` in a predicate formula).
 * The value is bounded between 0 and 8.
 */
class CountPredicateController(
    private val locale: Locale, value: AgentCountPredicate, entities: List<Entity>,
    var onUpdate: (old: AgentCountPredicate, new: AgentCountPredicate, controller: CountPredicateController) -> Unit =
        { _, _, _ -> },
    var onDelete: (AgentCountPredicate, controller: CountPredicateController) -> Unit = { _, _ -> }
) : Controller<AgentCountPredicate, List<Entity>, Column> {

    /** label used when every entity is counted (entityId = -1) */
    private val allAgentsLabel: String = locale.i18n("All agents")

    /** label used when the empty neighbour cells are counted (entityId = -2) */
    private val noAgentLabel: String = locale.i18n("None")

    override var data: AgentCountPredicate by observable(value) { _, old, new ->
        if (old != new) {
            onUpdate(old, new, this@CountPredicateController)
            refresh()
        }
    }

    override var context: List<Entity> by observable(entities) { _, old, new ->
        if (old != new) {
            entityDropdown.items = entityItems()
            refresh()
        }
    }

    override var readOnly: Boolean by observable(false) { _, old, new ->
        if (old != new) {
            entityDropdown.disabled = new
            opSelect.disabled = new
            valueSelect.disabled = new
            delete.invisible = new
        }
    }

    val label = Label(locale.i18n("Nb"))

    val entityIcon = Icon(entityIconName(data.entityId)).apply {
        root.style.color = colorToCss(entityColor(data.entityId))
    }

    val entityDropdown: Dropdown = Dropdown(
        text = entityLabel(data.entityId), icon = entityIcon, rounded = true
    ).apply { items = entityItems() }

    val opSelect = Select(Operator.entries.map { Option(it.label, it.name) }, rounded = true) { _: Event, value: List<Option> ->
        value.firstOrNull()?.value?.let {
            data = data.copy(op = Operator.valueOf(it))
        }
    }

    val valueSelect = Select((0..8).map { Option("$it", "$it") }, rounded = true) { _: Event, value: List<Option> ->
        value.firstOrNull()?.value?.toIntOrNull()?.let {
            data = data.copy(count = it)
        }
    }

    val delete = iconButton(Icon("times", Size.Small), ElementColor.Danger, true, size = Size.Small)
    {
        onDelete(this.data, this@CountPredicateController)
    }

    override val container = Column(
        Level(
            left = listOf(label),
            center = listOf(Field(Control(entityDropdown), Control(opSelect), Control(valueSelect), addons = true)),
            right = listOf(delete)
        ),
        size = ColumnSize.Full
    )

    private fun entityFor(entityId: Int): Entity? = context.find { it.id == entityId }

    private fun entityLabel(entityId: Int): String = when {
        entityId == COUNT_EMPTY_CELLS -> noAgentLabel
        entityId < 0 -> allAgentsLabel
        else -> entityFor(entityId)?.label() ?: allAgentsLabel
    }

    private fun entityIconName(entityId: Int): String = when {
        entityId == COUNT_EMPTY_CELLS -> "times-circle"
        entityId < 0 -> "users"
        else -> entityFor(entityId)?.icon ?: "users"
    }

    private fun entityColor(entityId: Int): String =
        if (entityId < 0) "" else entityFor(entityId)?.color ?: ""

    private fun item(entityId: Int, label: String, icon: String, color: String): DropdownSimpleItem {
        val dropdownIcon = Icon(icon)
        dropdownIcon.root.style.color = colorToCss(color)
        return DropdownSimpleItem(label, dropdownIcon) {
            this.data = data.copy(entityId = entityId)
            this.entityDropdown.toggleDropdown()
        }
    }

    private fun entityItems(): List<DropdownSimpleItem> =
        listOf(
            item(COUNT_ALL_AGENTS, allAgentsLabel, "users", ""),
            item(COUNT_EMPTY_CELLS, noAgentLabel, "times-circle", ""),
        ) + context.map { item(it.id, it.label(), it.icon, it.color) }

    init {
        refresh()
    }

    override fun refresh() {
        entityDropdown.text = entityLabel(data.entityId)
        entityIcon.icon = entityIconName(data.entityId)
        entityIcon.root.style.color = colorToCss(entityColor(data.entityId))
        window.setTimeout({
            opSelect.selectedIndex = Operator.entries.indexOf(data.op)
            valueSelect.selectedIndex = data.count.coerceIn(0, 8)
        }, 0)
    }

}
