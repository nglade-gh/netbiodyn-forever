package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.controller.model.BehaviourEditController
import com.centyllion.client.controller.model.EntityEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.AgentProperty
import com.centyllion.model.Behaviour
import com.centyllion.model.Direction
import com.centyllion.model.Entity
import com.centyllion.model.EntityModel
import com.centyllion.model.createSimulation
import com.centyllion.model.ModelAndSimulation
import com.centyllion.model.PropertyType
import com.centyllion.model.Reaction
import kotlinx.html.*

/**
 * Tutoriel « masse, prédation, division et mort », repris du modèle MASS de l'utilisateur.
 *
 * Deux types d'agents portent une propriété `masse`, valant 20 au départ. Quand un prédateur
 * touche une proie, il lui prend un quart de sa masse (la proie perd ces 25 %). Un prédateur dont
 * la masse atteint 30 se divise : un prédateur naît sur une case voisine libre et les deux
 * partagent la masse. Une proie dont la masse tombe sous 5 meurt, et le prédateur qui la touche
 * récupère ce qui lui reste.
 *
 * Les formules sont écrites en forme déclarative : `get` ne lit que des réactifs
 * (`reactive(1)`, `reactive(2)`), et les écritures visent des produits (`product(1)`, le produit
 * de la ligne principale, `product(2)`, celui de la ligne de réaction) ou un agent créé par
 * `Add` (`created(1)`).
 *
 * Le modèle est **posé par le tutoriel** : les étapes n'ont plus qu'à montrer où chaque pièce se
 * règle, et la simulation peut tourner dès la fin du parcours.
 */
class PropertiesTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = "Mass, predation and division"

    /** Construit le modèle complet : deux agents, prédation, division, mort. */
    override fun prepare() {
        val mass = { AgentProperty("masse", PropertyType.DOUBLE, "20.0") }

        val prey = Entity(
            id = 0, name = "Proie", color = "hsv(120.0,0.6,0.8)",
            properties = listOf(mass()), movementProbability = 0.8
        )
        val predator = Entity(
            id = 1, name = "Prédateur", color = "hsv(0.0,0.7,0.8)",
            properties = listOf(mass()), movementProbability = 1.0,
            allowedDirection = Direction.entries.toSet()
        )

        // réactif 1 = l'agent principal (le prédateur), réactif 2 = la proie voisine
        // produit 1 = la case du prédateur, produit 2 = la case de la proie
        val predation = Behaviour(
            name = "Prédation", id = 0,
            mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)),
            actions = "set(\"masse\", product(1), get(\"masse\", reactive(1)) + " +
                "get(\"masse\", reactive(2)) * 0.25); " +
                "set(\"masse\", product(2), get(\"masse\", reactive(2)) * 0.75)"
        )

        // division : à 30 de masse, un prédateur naît sur une case voisine libre (la réaction ne
        // nomme aucun réactif : elle accepte une case vide) et les deux partagent la masse.
        // La seconde écriture vise product(2), le produit de cette ligne de réaction.
        val dividePredator = Behaviour(
            name = "Division (prédateur)", id = 2,
            mainReactiveId = 1, mainProductId = 1,
            formula = "get(\"masse\", reactive(1)) >= 30.0",
            reaction = listOf(Reaction(productId = 1)),
            actions = "set(\"masse\", product(2), get(\"masse\", reactive(1)) / 2.0); " +
                "set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2.0)"
        )

        // mort : une proie sous 5 de masse disparaît (produit -1 : la case est vidée) et le
        // prédateur récupère ce qu'il lui restait
        val death = Behaviour(
            name = "Mort (proie)", id = 3,
            mainReactiveId = 1, mainProductId = 1,
            formula = "get(\"masse\", reactive(2)) < 5.0",
            reaction = listOf(Reaction(reactiveId = 0, productId = -1)),
            actions = "set(\"masse\", product(1), get(\"masse\", reactive(1)) + " +
                "get(\"masse\", reactive(2)))"
        )

        // modèle ET simulation neufs : garder la simulation du modèle ouvert laissait les agents
        // de l'ancien modèle dans la grille, avec des identifiants qui ne veulent plus rien dire
        page.model = ModelAndSimulation(
            model = EntityModel(
                name = "Mass",
                entities = listOf(prey, predator),
                behaviours = listOf(predation, dividePredator, death)
            ),
            simulation = createSimulation("Mass", size = 100) {
                when {
                    it % 61 == 0 -> 1
                    it % 11 == 3 -> 0
                    else -> -1
                }
            }
        )
    }

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("Two kinds of bugs carry a property, their mass, 20 at the start. When a predator " +
                "touches a prey, it takes a quarter of its mass. A predator whose mass reaches " +
                "30 divides: a new predator appears next to it and the two share the mass. A " +
                "prey under 5 dies, and the predator gets what is left of it.")),
        p(i18n("The model is already built: this tour only shows where each piece is set, so " +
                "that you can change it afterwards.")),
        p(i18n("The tour starts from a fresh model and replaces the one you have open; the Undo " +
                "button brings it back."))
    )

    /** Éditeur de l'agent sélectionné, ou la liste des agents à défaut. */
    private fun entityEditor() = page.modelController.editorController
        .takeInstance<EntityEditController>()?.container?.root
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
            { page.modelController.editorController.takeInstance<EntityEditController>()?.data?.id == 0 }
        ),
        TutorialStep(
            i18n("The property"),
            listOf(
                span(i18n("The editor shows the property ")),
                span(i18n("masse")),
                span(i18n(", starting at 20: every agent of that type carries it. Now click on ")),
                span(i18n("Prédateur")),
                span(i18n(": it carries the same property, with the same starting value."))
            ),
            { entityEditor() },
            { page.modelController.editorController.takeInstance<EntityEditController>()?.data?.id == 1 }
        ),
        TutorialStep(
            i18n("Predation"),
            listOf(
                span(i18n("Open the behaviour ")),
                span(i18n("Prédation")),
                span(i18n(": its reaction is a prey next to a predator. The two actions read the " +
                        "two reactives and write the two products: the predator takes a quarter " +
                        "of the prey's mass, the prey keeps the rest."))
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
                span(i18n("Division (prédateur)")),
                span(i18n(": at 30 of mass a predator appears on a free neighbour cell, and the " +
                        "two share the mass. The second line writes on product(2), the product of " +
                        "that reaction line."))
            ),
            { behaviourEditor() },
            {
                page.modelController.editorController.takeInstance<BehaviourEditController>()
                    ?.data?.name?.startsWith("Division") == true
            }
        ),
        TutorialStep(
            i18n("Death"),
            listOf(
                span(i18n("Open ")),
                span(i18n("Mort (proie)")),
                span(i18n(": a prey under 5 of mass disappears, because the product of its " +
                        "reaction is -1 (the cell is emptied), and the predator takes what was " +
                        "left."))
            ),
            { behaviourEditor() },
            {
                page.modelController.editorController.takeInstance<BehaviourEditController>()
                    ?.data?.name == "Mort (proie)"
            }
        ),
        TutorialStep(
            i18n("Run it"),
            listOf(
                span(i18n("Go back to the simulation, draw a few preys and predators in the grid, " +
                        "then run: the masses move at each contact, a fat predator divides and a " +
                        "starved prey disappears."))
            ),
            { page.simulationController.runButton.root },
            { page.simulationController.simulator.step > 0 }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("There is your first model with properties, well done 👍.")),
        p(i18n("From here you can change the share taken at each contact, the starting mass, the " +
                "mass that triggers a division or the one under which a prey dies: they are " +
                "plain values in the editors.")),
        p(i18n("The formulas read reactives — get(\"masse\", reactive(2)) — and write products: " +
                "product(1) is the cell of the behaviour, product(2) the cell of the first " +
                "reaction line, and created(1) an agent added by Add."))
    )

    override val next: Tutorial<ShowPage>? get() = null
}
