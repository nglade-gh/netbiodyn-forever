package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.EquationSystemEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.*
import kotlinx.html.*

/**
 * Tutoriel EDO : un oscillateur harmonique forcé dans chaque agent.
 *
 * Chaque agent porte deux propriétés (`position`, `velocity`) et le même système EDO s'applique à
 * tous. Les valeurs `omega` et `forcing` viennent de l'extérieur de l'agent : ce sont deux
 * variables globales du modèle, partagées par tous les oscillateurs. Le tutoriel fait écrire les
 * deux taux, changer les deux valeurs externes, dessiner des agents puis lancer la simulation.
 */
class OdeTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = "ODE: an oscillator in each agent (expert mode)"

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("With this tutorial you will complete an ODE system that makes every agent oscillate: " +
                "position follows velocity, and velocity is pulled back by omega, damped, and pushed by " +
                "an external forcing.")),
        p(i18n("omega and forcing are global variables of the model: they are external to each agent " +
                "and shared by all of them. The rate of each oscillator reads them by their name.")),
        p(i18n("The model is created with the agent, the two global variables and the ODE system; you " +
                "will write the rates, set the external values, draw oscillators and run the simulation.")),
        p(i18n("The tutorial starts from a fresh model and replaces the one you have open; the Undo " +
                "button brings it back."))
    )

    /** Pas du simulateur au début du tutoriel : la validation du lancement exige une progression. */
    private var startStep = 0

    override fun prepare() {
        val prepared = oscillatorTutorialModel()
        page.model = prepared
        page.mode = ExpertiseMode.Expert
        page.simulationController.simulationViewController.selectedGrain = prepared.model.grains.firstOrNull()
        startStep = page.simulationController.simulator.step
    }

    private fun onModelPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.editionItem

    private fun onVariablesPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.variablesItem

    private fun onSimulationPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem

    private fun system(): EquationSystem? =
        page.model.model.equationSystems.firstOrNull { it.name == "Oscillateur" }

    private fun rate(state: String): String =
        system()?.equations?.firstOrNull { it.state == state }?.rate?.trim() ?: ""

    private fun sameExpression(actual: String, expected: String): Boolean =
        actual.filterNot { it.isWhitespace() } == expected.filterNot { it.isWhitespace() }

    private fun variable(name: String): Double? =
        page.model.model.variables.firstOrNull { it.name == name }?.value?.trim()?.toDoubleOrNull()

    private fun systemEditor(): EquationSystemEditController? =
        page.modelController.editorController.takeInstance<EquationSystemEditController>()

    private fun systemRow() =
        page.modelController.equationSystemsController.dataControllers.firstOrNull()?.root
            ?: page.modelController.addEquationSystemButton.root

    private fun rateInput(state: String) =
        systemEditor()?.rateController(state)?.root ?: systemRow()

    private fun variableInput(name: String) =
        page.modelController.variablesController.valueController(name)?.root
            ?: page.modelController.variablesItem.title.root

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            i18n("Open the model page"),
            listOf(p(i18n("The model is ready: open the Model tab to complete its ODE system."))),
            { page.modelController.editionItem.title.root },
            { onModelPage() }
        ),
        TutorialStep(
            i18n("Open the oscillator system"),
            listOf(p(i18n("In the explorer, click the equation system 'Oscillateur': it targets the " +
                    "two properties of the Oscillator agent."))),
            { systemRow() },
            { systemEditor()?.data?.name == "Oscillateur" }
        ),
        TutorialStep(
            i18n("Write the position equation"),
            listOf(
                p(i18n("In the rate field of position, write: %0", OSCILLATOR_POSITION_RATE)),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("position") },
            { sameExpression(rate("position"), OSCILLATOR_POSITION_RATE) }
        ),
        TutorialStep(
            i18n("Write the velocity equation"),
            listOf(
                p(i18n("In the rate field of velocity, write: %0", OSCILLATOR_VELOCITY_RATE)),
                p(i18n("omega and forcing are the two external values read by every oscillator; " +
                        "0.2 is a damping term.")),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("velocity") },
            { sameExpression(rate("velocity"), OSCILLATOR_VELOCITY_RATE) }
        ),
        TutorialStep(
            i18n("Open the Variables tab"),
            listOf(p(i18n("The two external values are global variables. Open the Variables tab to set them."))),
            { page.modelController.variablesItem.title.root },
            { onVariablesPage() }
        ),
        TutorialStep(
            i18n("Set omega"),
            listOf(p(i18n("Write %0 as the value of omega and press Enter: it sets the oscillator " +
                    "frequency for every agent.", OSCILLATOR_OMEGA))),
            { variableInput("omega") },
            { variable("omega")?.let { kotlin.math.abs(it - OSCILLATOR_OMEGA.toDouble()) < 1e-9 } == true }
        ),
        TutorialStep(
            i18n("Set forcing"),
            listOf(p(i18n("Write %0 as the value of forcing and press Enter: the external forcing is " +
                    "now non-zero and varies with step.", OSCILLATOR_FORCING))),
            { variableInput("forcing") },
            { variable("forcing")?.let { kotlin.math.abs(it - OSCILLATOR_FORCING.toDouble()) < 1e-9 } == true }
        ),
        TutorialStep(
            i18n("Open the Simulation page"),
            listOf(p(i18n("Now let's draw oscillators and run them."))),
            { page.modelController.simulationItem.title.root },
            { onSimulationPage() },
            {
                page.simulationController.simulationViewController.selectedGrain =
                    page.model.model.grains.firstOrNull()
            }
        ),
        TutorialStep(
            i18n("Draw oscillators"),
            listOf(p(i18n("The Oscillator agent is selected: click the spray can once to draw twenty " +
                    "oscillating agents on the grid."))),
            { page.simulationController.simulationViewController.randomAddButton.root },
            { (page.simulationController.simulator.grainsCounts()[0] ?: 0) >= 10 }
        ),
        TutorialStep(
            i18n("Run the simulation"),
            listOf(p(i18n("Click Run: each agent oscillates around position 0, driven by its own " +
                    "velocity and by the shared external omega and forcing."))),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > startStep + 20 },
            { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("You can now write an ODE system on every agent, well done 👍.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Set forcing to 0 to see the free damped oscillation, then to 0.6 to see the forced one.") }
                li { +i18n("Set omega to 1 and forcing to 0: the oscillator swings slowly and fades.") }
                li { +i18n("Give each agent its own initial position and velocity, or target a global variable with another ODE system.") }
                li { +i18n("Try damping 0 (remove - 0.2 * velocity) to see a sustained oscillator.") }
            }
        }
    )

    override val next: Tutorial<ShowPage>? = null
}
