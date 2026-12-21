package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.EquationSystemEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.*
import kotlinx.html.*

/**
 * Tutoriel EDP : motifs de Turing (Schnakenberg normalisé) sur deux champs U et V.
 *
 * L'utilisateur écrit les deux taux de réaction-diffusion, puis les deux conditions initiales
 * aléatoires (`rand()`), case par case et sur toute la grille — un bruit de fond partout plutôt
 * qu'un motif régulier — avant de lancer la simulation. Le pas 1 installe le bruit, les pas
 * suivants laissent l'instabilité de réaction-diffusion organiser les taches.
 */
class PdeTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("PDE: Turing patterns from random noise (expert mode)")

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("With this tutorial you will write a two-field reaction-diffusion system (the " +
                "Schnakenberg model) that turns random noise into stationary spots.")),
        p(i18n("Fields U and V each have a PDE equation: a diffusion term with laplacian(name) and " +
                "a reaction term coupling U and V. The two fields start with random values everywhere, " +
                "so the pattern is not imposed by a regular seed.")),
        p(i18n("The model is created with the support agent, the two fields and the PDE system; you " +
                "will write both rates, both random initial conditions and run the simulation.")),
        p(i18n("The tutorial starts from a fresh model and replaces the one you have open; the Undo " +
                "button brings it back."))
    )

    /** Pas du simulateur au début du tutoriel : la validation du lancement exige une progression. */
    private var startStep = 0

    override fun prepare() {
        page.model = turingTutorialModel()
        page.mode = ExpertiseMode.Expert
        startStep = page.simulationController.simulator.step
    }

    private fun onModelPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.editionItem

    private fun onSimulationPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem

    private fun system(): EquationSystem? =
        page.model.model.equationSystems.firstOrNull { it.name == "Turing" }

    private fun rate(state: String): String =
        system()?.equations?.firstOrNull { it.state == state }?.rate?.trim() ?: ""

    private fun initial(state: String): String =
        system()?.initial?.get(state)?.trim() ?: ""

    private fun sameExpression(actual: String, expected: String): Boolean =
        actual.filterNot { it.isWhitespace() } == expected.filterNot { it.isWhitespace() }

    private fun systemEditor(): EquationSystemEditController? =
        page.modelController.editorController.takeInstance<EquationSystemEditController>()

    private fun systemRow() =
        page.modelController.equationSystemsController.dataControllers.firstOrNull()?.root
            ?: page.modelController.addEquationSystemButton.root

    private fun rateInput(state: String) =
        systemEditor()?.rateController(state)?.root ?: systemRow()

    private fun initialInput(state: String) =
        systemEditor()?.initialController(state)?.root ?: systemRow()

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            i18n("Open the model page"),
            listOf(p(i18n("The model is ready: open the Model tab to complete its PDE system."))),
            { page.modelController.editionItem.title.root },
            { onModelPage() }
        ),
        TutorialStep(
            i18n("Open the Turing system"),
            listOf(p(i18n("In the explorer, click the equation system 'Turing': its nature is PDE and " +
                    "it targets the fields U and V."))),
            { systemRow() },
            { systemEditor()?.data?.name == "Turing" }
        ),
        TutorialStep(
            i18n("Write the U equation"),
            listOf(
                p(i18n("In the rate field of U, write: %0", TURING_U_RATE)),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("U") },
            { sameExpression(rate("U"), TURING_U_RATE) }
        ),
        TutorialStep(
            i18n("Write the V equation"),
            listOf(
                p(i18n("In the rate field of V, write: %0", TURING_V_RATE)),
                p(i18n("laplacian(U) and laplacian(V) are the two diffusion terms; the cubic terms " +
                        "couple U and V.")),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("V") },
            { sameExpression(rate("V"), TURING_V_RATE) }
        ),
        TutorialStep(
            i18n("Write the random initial U"),
            listOf(
                p(i18n("In the initial condition of U, write: %0", TURING_U_INITIAL)),
                p(i18n("rand() draws a new value for every cell at step 1, so the field is random " +
                        "everywhere. The simulation seed makes this reproducible.")),
                p(i18n("Press Enter to validate the condition."))
            ),
            { initialInput("U") },
            { sameExpression(initial("U"), TURING_U_INITIAL) }
        ),
        TutorialStep(
            i18n("Write the random initial V"),
            listOf(
                p(i18n("In the initial condition of V, write: %0", TURING_V_INITIAL)),
                p(i18n("Press Enter to validate the condition."))
            ),
            { initialInput("V") },
            { sameExpression(initial("V"), TURING_V_INITIAL) }
        ),
        TutorialStep(
            i18n("Open the Simulation page"),
            listOf(p(i18n("Now let's see the random noise organise into spots."))),
            { page.modelController.simulationItem.title.root },
            { onSimulationPage() }
        ),
        TutorialStep(
            i18n("Run the simulation"),
            listOf(p(i18n("Click Run: the random values of U and V are unstable, and the diffusion " +
                    "coupled to the reaction makes stationary spots appear.")),
                p(i18n("The tutorial stops the run after a few hundred steps; close it and click Run " +
                        "again to watch the spots refine."))),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > startStep + 300 },
            { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("You can now write a PDE system on fields, well done 👍.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Click Run again to let the spots become stationary.") }
                li { +i18n("Change the initial noise: 0.2 + 0.02 * rand() gives smaller fluctuations.") }
                li { +i18n("Change the ratio of the diffusion coefficients to obtain stripes or other shapes.") }
                li { +i18n("Add an agent behaviour that reads U with field(0) to make cells react to the pattern.") }
            }
        }
    )

    override val next: Tutorial<ShowPage>? = null
}
