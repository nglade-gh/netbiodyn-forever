package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.controller.model.EquationSystemEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.*
import com.centyllion.model.Field
import kotlinx.html.*

/**
 * Expert tutorial: a field driven by a Champ (field formula) equation system.
 *
 * The historical field formula is now a rate in a system of kind `formula`: this rate is
 * added to the field's built-in diffusion, production and half-life. Writing
 * `0.5 + 0.5 * sin(x / 10 + step / 5) - current` with dt = 1 gives the field that value at
 * every step, as the old field formula did.
 */
class FieldFormulaTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("Field formula: a moving gradient (expert mode)")

    private val valueExpression = "0.5 + 0.5 * sin(x / 10 + step / 5)"
    private val formula = "$valueExpression - current"

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("With this tutorial you will drive a field with a Champ equation: its rate is added to the field's diffusion, production and half-life.")),
        p(i18n("The rate can use x and y (the cell coordinates), step (the simulation step), current (the field value before the rate), count(id) (the number of agents of type id around the cell) and field(id).")),
        p(i18n("The model already contains an agent, a field and a Champ equation system: you only have to write the rate and run the simulation."))
    )

    override fun prepare() {
        val seed = Grain(id = 0, name = "seed", color = "Lime", icon = "square-full", movementProbability = 0.0)
        val wave = Field(id = 0, name = "wave", color = "SkyBlue", speed = 0.2f, halfLife = 10)
        val system = EquationSystem(
            id = 0,
            name = "Formule du champ",
            kind = SYSTEM_KIND_FORMULA,
            target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
            equations = listOf(SystemEquation(state = "wave", rate = "")),
            dt = 1.0,
        )
        val model = GrainModel(
            name = "Moving gradient",
            description = "A field driven by a Champ equation",
            grains = listOf(seed),
            fields = listOf(wave),
            equationSystems = listOf(system),
        )
        page.model = ModelAndSimulation(model, createSimulation("Moving gradient", size = 100))
    }

    private fun isFieldFormulaOpen(): Boolean =
        page.modelController.editorController is EquationSystemEditController

    private fun systemRow() =
        page.modelController.equationSystemsController.dataControllers.firstOrNull()?.root
            ?: page.modelController.addEquationSystemButton.root

    private fun rate(): String =
        page.modelController.editorController.takeInstance<EquationSystemEditController>()
            ?.data?.equations?.firstOrNull { it.state == "wave" }?.rate ?: ""

    private fun rateInput() =
        page.modelController.editorController.takeInstance<EquationSystemEditController>()
            ?.rateController("wave")?.root
            ?: page.modelController.addEquationSystemButton.root

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            i18n("Open the model page"),
            listOf(p(i18n("The model is created: go to the model page to write the Champ equation."))),
            { page.modelController.editionItem.title.root },
            { page.modelController.editionTabPages.selectedPage == page.modelController.editionItem }
        ),
        TutorialStep(
            i18n("Open the equation system"),
            listOf(p(i18n("Select the 'Formule du champ' equation system to edit it."))),
            { systemRow() },
            { isFieldFormulaOpen() }
        ),
        TutorialStep(
            i18n("Write the rate"),
            listOf(
                p(i18n("In the rate field, write: %0", formula)),
                p(i18n("x is the column, step the simulation step: the field becomes a wave that travels from left to right.")),
                p(i18n("The rate is added to diffusion; subtracting current with dt = 1 gives the field this value at every step, as the old field formula did."))
            ),
            { rateInput() },
            { isMovingGradient(rate()) }
        ),
        TutorialStep(
            i18n("Open the simulation page"),
            listOf(p(i18n("Let's see the field moving."))),
            { page.modelController.simulationItem.title.root },
            { page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem }
        ),
        TutorialStep(
            i18n("Run the simulation"),
            listOf(p(i18n("The field is now a gradient coloured by the agent's field: watch the bands move as the simulation runs."))),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > 20 },
            { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("You can now drive a field with a Champ equation, well done 👍.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Write x / 100 - current for a static gradient from left to right (dt 1).") }
                li { +i18n("Write -0.02 * current for a field that slowly fades without moving.") }
                li { +i18n("Write min(1, count(0) / 8) for a rate that paints the field where the agents are dense.") }
                li { +i18n("Write 0.5 + 0.5 * sin((x - y) / 8 - step / 4) - current for a diagonal wave.") }
            }
        }
    )

    override val next: Tutorial<ShowPage>? = null
}
