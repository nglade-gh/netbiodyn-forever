package com.centyllion.client.controller.model

import bulma.*
import com.centyllion.model.colorToCss
import com.centyllion.client.controller.utils.DeleteCallbackProperty
import com.centyllion.client.page.BulmaPage
import com.centyllion.client.toFixed
import com.centyllion.model.ANY_AGENT
import com.centyllion.model.Behaviour
import com.centyllion.model.EntityModel
import com.centyllion.model.diagnose
import com.centyllion.model.hasNoError
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLLabelElement
import org.w3c.dom.events.Event
import kotlin.properties.Delegates.observable

class BehaviourDisplayController(val page: BulmaPage, behaviour: Behaviour, model: EntityModel) : Controller<Behaviour, EntityModel, Box> {

    override var data: Behaviour by observable(behaviour) { _, old, new ->
        if (old != new) {
            updateErrorIcon()
            refresh()
        }
    }

    override var context: EntityModel by observable(model) { _, old, new ->
        if (old != new) {
            updateErrorIcon()
            refresh()
        }
    }


    /** Called when the copy button of the row is clicked (the controller creates the copy). */
    var onDuplicate: () -> Unit = { }

    val duplicateButton = iconButton(Icon("copy", Size.Small), ElementColor.Info, true, size = Size.Small) {
        onDuplicate()
    }.apply { root.title = page.i18n("Duplicate") }

    override var readOnly by observable(false) { _, old, new ->
        if (old != new) {
            deleteCallbackProperty.readOnly = new
            duplicateButton.disabled = new
        }
    }

    val deleteCallbackProperty = DeleteCallbackProperty(null, this) { old, new ->
        old?.let { header.right -= it }
        new?.let { header.right += it }
    }
    var onDelete by deleteCallbackProperty

    val errorIcon = Icon("exclamation-triangle", color = TextColor.Danger).apply {
        hidden = data.hasNoError(context, page.appContext.locale)
    }

    /** Problems of the behaviour, so the triangle can explain itself on hover. */
    private fun updateErrorIcon() {
        val problems = mutableListOf<com.centyllion.model.Problem>()
        data.diagnose(context, page.appContext.locale, problems)
        errorIcon.hidden = problems.isEmpty()
        // native tooltip: one line per message (errors first, then the warnings)
        val text = problems.sortedBy { it.warning }.joinToString("\n") { it.message }
        if (text.isEmpty()) {
            errorIcon.root.removeAttribute("title")
            errorIcon.root.style.cursor = ""
        } else {
            errorIcon.root.setAttribute("title", text)
            errorIcon.root.style.cursor = "help"
        }
    }

    init {
        // the icon must explain itself from the start, not only after an edition
        updateErrorIcon()
    }

    val titleLabel = Label("${behaviour.name} (B,${behaviour.id})")

    /** Called when the On/Off radio of the row is clicked. */
    var onToggleEnabled: (Boolean) -> Unit = { }

    /**
     * On/Off radio of the behaviour, in the explorer. Built by hand because Bulma's Radio
     * cannot be toggled back, and clicking a checked radio must be able to switch it off.
     */
    private val enabledInput: HTMLInputElement =
        (document.createElement("input") as HTMLInputElement).apply {
            type = "radio"
            name = "behaviour-enabled-${behaviour.uuid}"
            checked = behaviour.enabled
            setAttribute("data-behaviour-id", "${behaviour.id}")
        }

    private val enabledToggle = HtmlWrapper(
        (document.createElement("label") as HTMLLabelElement).apply {
            classList.add("radio")
            appendChild(enabledInput)
        }
    )

    init {
        enabledInput.addEventListener("click", {
            val target = !data.enabled
            enabledInput.checked = target
            onToggleEnabled(target)
        })
        duplicateButton.root.addEventListener("click", { event: Event -> event.stopPropagation() })
    }

    val entities = Level(center = entities(), mobile = true)

    val speedValue: Button = textButton(
        data.probability.toString(), rounded = true,
        color = ElementColor.Success, size = Size.Small
    )


    val header = Level(
        left = listOf(enabledToggle, errorIcon, titleLabel),
        right = listOf(speedValue, duplicateButton),
        mobile = true
     )

    override val container = Box(header, entities)

    fun entityIcon(id: Int) = when {
        // a wildcard reactive has no entity: show it distinctly from an empty cell
        id == ANY_AGENT -> Icon("asterisk").apply {
            root.style.color = "#7a7a7a"
            root.title = page.i18n("Any agent")
        }
        else -> context.entityForId(id).let {
            if (it != null) Icon(it.icon).apply { root.style.color = colorToCss(it.color) } else Icon("times-circle")
        }
    }

    fun entityIcons(mainId: Int, reactionIds: List<Int>) = (listOf(mainId) + reactionIds)
        .map { entityIcon(it) }.fold(emptyList<Icon>()) { a, e ->
            if (a.isNotEmpty()) a + Icon("plus", color = TextColor.GreyLight) + e else a + e
        }

    private fun entities(): List<BulmaElement> {
        val reactives = entityIcons(data.mainReactiveId, data.reaction.map { it.reactiveId }).toTypedArray()
        val products = entityIcons(data.mainProductId, data.reaction.map { it.productId }).toTypedArray()
        return listOf(Div(*reactives)) + Icon("arrow-right", color = TextColor.Primary) + Div(*products)
    }

    override fun refresh() {
        titleLabel.text = "${data.name} (B,${data.id})"
        enabledInput.checked = data.enabled
        val speed = data.probability
        speedValue.text = speed.toFixed()
        speedValue.disabled = speed == data.probability
        speedValue.color = if (speed == data.probability) ElementColor.Success else ElementColor.Warning
        entities.center = entities()
    }

}
