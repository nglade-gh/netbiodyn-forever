package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.BehaviourEditController
import com.centyllion.client.controller.model.EquationSystemEditController
import com.centyllion.client.controller.model.EntityEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.*
import kotlinx.html.*

/**
 * Tutoriel EDO : une population de cellules portant chacune l'oscillateur mitotique de Goldbeter
 * (cyclin, cdk active, protease active).
 *
 * Les trois variables et les constantes de Michaelis sont celles du modèle minimal de Goldbeter
 * (1991) ; chaque cellule a le même rythme, mais la condition initiale de son système est calculée
 * à partir de sa position (comportement « Initialisation », au pas 1). Les cellules se déplacent
 * et, quand deux cellules se touchent, le comportement « Collision » échange 15 % de leurs trois
 * valeurs. Le tutoriel fait écrire les trois taux, activer le déplacement, montrer le contact,
 * dessiner des cellules et lancer.
 */
class OdeTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("ODE: Goldbeter rhythms in moving cells (expert mode)")

    /** Pas du simulateur au début du tutoriel : la validation du lancement exige une progression. */
    private var startStep = 0

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("With this tutorial you will complete the Goldbeter (1991) minimal mitotic oscillator " +
                "in every cell: cyclin, active cdk and active cyclin protease.")),
        p(i18n("All cells share the same equations and parameters, so they have the same rhythm. " +
                "Their initial values are different: at step 1 the behaviour 'Initialisation' computes " +
                "them from the position (x, y) of each cell.")),
        p(i18n("The cells move. When two cells touch, the behaviour 'Collision' exchanges 15 % of " +
                "their cyclin, cdk and protease values, so the shock changes their rhythm.")),
        p(i18n("When cdk exceeds 0.5 and an empty neighbouring cell exists, the behaviour 'Division' " +
                "creates a daughter cell, splits cyclin in half and resets cdk and protease to 0.01: " +
                "the cycle starts again in both cells.")),
        p(i18n("The model is created with the cell, the ODE system and the three behaviours; you will " +
                "write the three rates, enable movement, draw cells and run the simulation.")),
        p(i18n("The tutorial starts from a fresh model and replaces the one you have open; the Undo " +
                "button brings it back."))
    )

    override fun prepare() {
        val prepared = oscillatorTutorialModel()
        page.model = prepared
        page.mode = ExpertiseMode.Expert
        page.simulationController.simulationViewController.selectedEntity = prepared.model.entities.firstOrNull()
        startStep = page.simulationController.simulator.step
    }

    private fun onModelPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.editionItem

    private fun onSimulationPage() =
        page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem

    private fun system(): EquationSystem? =
        page.model.model.equationSystems.firstOrNull { it.name == "Rythme de Goldbeter" }

    private fun rate(state: String): String =
        system()?.equations?.firstOrNull { it.state == state }?.rate?.trim() ?: ""

    private fun sameExpression(actual: String, expected: String): Boolean =
        actual.filterNot { it.isWhitespace() } == expected.filterNot { it.isWhitespace() }

    private fun systemEditor(): EquationSystemEditController? =
        page.modelController.editorController.takeInstance<EquationSystemEditController>()

    private fun systemRow() =
        page.modelController.equationSystemsController.dataControllers.firstOrNull()?.root
            ?: page.modelController.addEquationSystemButton.root

    private fun rateInput(state: String) =
        systemEditor()?.rateController(state)?.root ?: systemRow()

    private fun entityEditor(): EntityEditController? =
        page.modelController.editorController.takeInstance<EntityEditController>()

    private fun entityRow() =
        page.modelController.entitiesController.dataControllers.firstOrNull()?.root
            ?: page.modelController.addEntityButton.root

    private fun speedInput() =
        entityEditor()?.speedController?.root ?: entityRow()

    private fun collisionRow() =
        page.modelController.behavioursController.dataControllers
            .firstOrNull { it.data.name == "Collision" }?.root
            ?: page.modelController.addBehaviourButton.root

    private fun divisionRow() =
        page.modelController.behavioursController.dataControllers
            .firstOrNull { it.data.name == "Division" }?.root
            ?: page.modelController.addBehaviourButton.root

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            i18n("Open the model page"),
            listOf(p(i18n("The model is ready: open the Model tab to complete its ODE system."))),
            { page.modelController.editionItem.title.root },
            { onModelPage() }
        ),
        TutorialStep(
            i18n("Open the Goldbeter system"),
            listOf(p(i18n("In the explorer, click the equation system 'Rythme de Goldbeter': it targets " +
                    "the three properties cyclin, cdk and protease of the Cell agent."))),
            { systemRow() },
            { systemEditor()?.data?.name == "Rythme de Goldbeter" }
        ),
        TutorialStep(
            i18n("Write the cyclin equation"),
            listOf(
                p(i18n("In the rate field of cyclin, write: %0", GOLDBETER_CYCLIN_RATE)),
                p(i18n("The cyclin is synthesized at rate 0.025, degraded by the active protease and " +
                        "by a slow first-order term.")),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("cyclin") },
            { sameExpression(rate("cyclin"), GOLDBETER_CYCLIN_RATE) }
        ),
        TutorialStep(
            i18n("Write the cdk equation"),
            listOf(
                p(i18n("In the rate field of cdk, write: %0", GOLDBETER_CDK_RATE)),
                p(i18n("Cyclin activates cdc2 kinase (cdk), while a kinase inactivates it: the " +
                        "Michaelis terms create the threshold of the mitotic switch.")),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("cdk") },
            { sameExpression(rate("cdk"), GOLDBETER_CDK_RATE) }
        ),
        TutorialStep(
            i18n("Write the protease equation"),
            listOf(
                p(i18n("In the rate field of protease, write: %0", GOLDBETER_PROTEASE_RATE)),
                p(i18n("Active cdk turns on the cyclin protease, which closes the negative feedback " +
                        "loop and produces the rhythm.")),
                p(i18n("Press Enter to validate the rate."))
            ),
            { rateInput("protease") },
            { sameExpression(rate("protease"), GOLDBETER_PROTEASE_RATE) }
        ),
        TutorialStep(
            i18n("Open the Cell agent"),
            listOf(p(i18n("Open the Cell agent in the explorer to give it movement. The behaviour " +
                    "'Initialisation' already gives each cell its own initial values from x and y."))),
            { entityRow() },
            { entityEditor()?.data?.name == "Cell" }
        ),
        TutorialStep(
            i18n("Give cells a speed"),
            listOf(p(i18n("Write 1 as the movement speed of the Cell agent and press Enter: each " +
                    "cell now moves to a free neighbouring cell at every step."))),
            { speedInput() },
            { page.model.model.entities.firstOrNull()?.movementProbability?.let { it >= 0.99 } == true }
        ),
        TutorialStep(
            i18n("Look at the collision behaviour"),
            listOf(p(i18n("Click the behaviour 'Collision' in the explorer. When two cells touch, " +
                    "it mixes 15 % of their cyclin, cdk and protease values: the shock changes " +
                    "their rhythm."))),
            { collisionRow() },
            { page.modelController.editorController.takeInstance<BehaviourEditController>()?.data?.name == "Collision" }
        ),
        TutorialStep(
            i18n("Look at the division behaviour"),
            listOf(p(i18n("Click the behaviour 'Division' in the explorer: when cdk exceeds 0.5 " +
                    "and a neighbouring cell is empty, it creates a daughter cell, gives it half " +
                    "of the cyclin and resets cdk and protease to 0.01 in both cells."))),
            { divisionRow() },
            { page.modelController.editorController.takeInstance<BehaviourEditController>()?.data?.name == "Division" }
        ),
        TutorialStep(
            i18n("Open the Simulation page"),
            listOf(p(i18n("Now let's draw a population of cells and watch their rhythms."))),
            { page.modelController.simulationItem.title.root },
            { onSimulationPage() },
            {
                page.simulationController.simulationViewController.selectedEntity =
                    page.model.model.entities.firstOrNull()
            }
        ),
        TutorialStep(
            i18n("Draw cells"),
            listOf(p(i18n("The Cell agent is selected: click the spray can once to draw twenty " +
                    "cells on the grid. Each cell receives its own initial cyclin, cdk and protease " +
                    "from its position."))),
            { page.simulationController.simulationViewController.randomAddButton.root },
            { (page.simulationController.simulator.entitiesCounts()[0] ?: 0) >= 10 }
        ),
        TutorialStep(
            i18n("Run the simulation"),
            listOf(p(i18n("Click Run: the cells move, their cyclin/cdk/protease rhythm evolves, " +
                    "cells divide when cdk exceeds 0.5, and when two cells touch the collision " +
                    "behaviour shifts their values."))),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > startStep + 80 },
            { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("You can now run a biological oscillator in every moving cell, well done 👍.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Run again to follow several periods: all cells have the same rhythm but different phases.") }
                li { +i18n("Change the initial condition behaviour to 0.05 + 0.25 * rand() for random phases.") }
                li { +i18n("Change the mixing fraction 0.15 in the collision behaviour to see stronger or weaker coupling.") }
                li { +i18n("Set the cell speed to 0.5 to make collisions rarer.") }
                li { +i18n("Watch the population grow: each division is triggered at the cdk peak.") }
                li { +i18n("Add a second cell type with different parameters and let it collide with the first.") }
            }
        }
    )

    override val next: Tutorial<ShowPage>? = null
}
