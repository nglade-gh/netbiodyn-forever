package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.controller.model.BehaviourEditController
import com.centyllion.client.controller.model.GrainEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.AgentProperty
import com.centyllion.model.Behaviour
import com.centyllion.model.Grain
import com.centyllion.model.GrainModel
import com.centyllion.model.createSimulation
import com.centyllion.model.ModelAndSimulation
import com.centyllion.model.PropertyType
import com.centyllion.model.Reaction
import kotlinx.html.*

/**
 * Tutoriel « masse et prédation ».
 *
 * Deux types d'agents portent une propriété `masse`, valant 1 au départ. Quand un prédateur
 * touche une proie, il lui prend un quart de sa masse : la proie perd 25 % de la sienne, le
 * prédateur gagne autant. Un agent dont la masse atteint le double de sa masse initiale se
 * divise en deux, chaque moitié gardant la moitié de la masse.
 *
 * Le modèle est **posé par le tutoriel** : les étapes n'ont plus qu'à montrer où chaque pièce se
 * règle, et la simulation peut tourner dès la fin du parcours.
 */
class PropertiesTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = "Mass, predation and division"

    /** Construit le modèle complet : deux agents, une prédation, deux divisions. */
    override fun prepare() {
        val mass = { AgentProperty("masse", PropertyType.DOUBLE, "1.0") }

        val prey = Grain(
            id = 0, name = "Proie", color = "hsv(120.0,0.6,0.8)",
            properties = listOf(mass()), movementProbability = 0.2
        )
        val predator = Grain(
            id = 1, name = "Prédateur", color = "hsv(0.0,0.7,0.8)",
            properties = listOf(mass()), movementProbability = 0.3
        )

        // réactif 1 = l'agent principal (le prédateur), réactif 2 = la proie voisine
        val predation = Behaviour(
            name = "Prédation", id = 0,
            mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)),
            actions = "set(\"masse\", product(2), get(\"masse\", reactive(2)) + get(\"masse\", reactive(1)) * 0.25); " +
                    "set(\"masse\", product(1), get(\"masse\", reactive(1)) * 0.75)"
        )

        // division : au double de la masse, un agent donne naissance à un voisin et partage
        val dividePrey = Behaviour(
            name = "Division (proie)", id = 1,
            mainReactiveId = 0, mainProductId = 0,
            formula = "get(\"masse\", reactive(1)) >= 2",
            actions = "Add(0, 1, 0); set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2); " +
                    "set(\"masse\", created(1), get(\"masse\", reactive(1)) / 2)"
        )
        val dividePredator = Behaviour(
            name = "Division (prédateur)", id = 2,
            mainReactiveId = 1, mainProductId = 1,
            formula = "get(\"masse\", reactive(1)) >= 2",
            actions = "Add(1, 1, 0); set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2); " +
                    "set(\"masse\", created(1), get(\"masse\", reactive(1)) / 2)"
        )

        // modèle ET simulation neufs : garder la simulation du modèle ouvert laissait les agents
        // de l'ancien modèle dans la grille, avec des identifiants qui ne veulent plus rien dire
        page.model = ModelAndSimulation(
            model = GrainModel(
                name = "Mass",
                grains = listOf(prey, predator),
                behaviours = listOf(predation, dividePrey, dividePredator)
            ),
            simulation = createSimulation("Mass", size = 100) {
                when {
                    it % 97 == 0 -> 1
                    it % 97 == 5 -> 0
                    else -> -1
                }
            }
        )
    }

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("Two kinds of bugs carry a property, their mass. When a predator touches a prey, " +
                "it takes a quarter of its mass. An agent whose mass reaches twice its starting " +
                "mass divides in two.")),
        p(i18n("The model is already built: this tour only shows where each piece is set, so " +
                "that you can change it afterwards.")),
        p(i18n("The tour starts from a fresh model and replaces the one you have open; the Undo " +
                "button brings it back."))
    )

    /** Éditeur de l'agent sélectionné, ou la liste des agents à défaut. */
    private fun grainEditor() = page.modelController.editorController
        .takeInstance<GrainEditController>()?.container?.root
        ?: page.modelController.leftColumn.root

    private fun behaviourEditor() = page.modelController.editorController
        .takeInstance<BehaviourEditController>()?.container?.root
        ?: page.modelController.leftColumn.root

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            i18n("The prey"),
            listOf(
                span(i18n("The model has two agents, ")),
                span(i18n("Proie")),
                span(i18n(" and ")),
                span(i18n("Prédateur")),
                span(i18n(". Click on ")),
                span(i18n("Proie")),
                span(i18n(" in the list to open it."))
            ),
            { page.modelController.leftColumn.root },
            { page.modelController.editorController.takeInstance<GrainEditController>()?.data?.id == 0 }
        ),
        TutorialStep(
            i18n("The property"),
            listOf(
                span(i18n("The editor shows the property ")),
                span(i18n("masse")),
                span(i18n(", starting at 1: every agent of that type carries it. Now click on ")),
                span(i18n("Prédateur")),
                span(i18n(": it carries the same property."))
            ),
            { grainEditor() },
            { page.modelController.editorController.takeInstance<GrainEditController>()?.data?.id == 1 }
        ),
        TutorialStep(
            i18n("Predation"),
            listOf(
                span(i18n("Open the behaviour ")),
                span(i18n("Prédation")),
                span(i18n(": its reaction is a prey next to a predator, and its actions take a " +
                        "quarter of the prey's mass and give it to the predator."))
            ),
            { behaviourEditor() },
            {
                page.modelController.editorController.takeInstance<BehaviourEditController>()
                    ?.data?.name == "Prédation"
            }
        ),
        TutorialStep(
            i18n("Division"),
            listOf(
                span(i18n("Now open ")),
                span(i18n("Division (proie)")),
                span(i18n(": when the mass reaches 2, a neighbour appears and the two halves " +
                        "share the mass. The predator has the same behaviour."))
            ),
            { behaviourEditor() },
            {
                page.modelController.editorController.takeInstance<BehaviourEditController>()
                    ?.data?.name?.startsWith("Division") == true
            }
        ),
        TutorialStep(
            i18n("Run it"),
            listOf(
                span(i18n("Go back to the simulation, draw a few preys and predators in the grid, " +
                        "then run: the masses move at each contact, and a fat agent divides."))
            ),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > 0 }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("There is your first model with properties, well done 👍.")),
        p(i18n("From here you can change the share taken at each contact, the starting mass, or " +
                "the mass that triggers a division: they are plain values in the editors.")),
        p(i18n("A property can also carry a formula or be transferred between agents; the help " +
                "covers both in the formulas section."))
    )

    override val next: Tutorial<ShowPage>? get() = null
}
