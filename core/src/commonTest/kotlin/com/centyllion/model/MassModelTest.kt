package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Reproduction du modèle de masses de l'utilisateur, dans le montage des autres tests de
 * propriétés : un agent A (poids 1.5) et un agent C (poids 5) voisins, la réaction de A
 * déclarant C comme deuxième réactif.
 *
 * `set("poids", product(1), get("poids", reactive(1)) + get("poids", reactive(2)))` doit donner 6.5 à A : si A reste à 1.5,
 * c'est le chemin « deux réactifs » qui est en cause, pas la logique du modèle.
 */
class MassModelTest {

    private fun simulator(actions: String, withReaction: Boolean): Simulator =
        simulator(actions, if (withReaction) listOf(Reaction(reactiveId = 2, productId = 2)) else emptyList(), "step == 1", emptyList())

    private fun simulator(
        actions: String, reaction: List<Reaction>, formula: String, transfers: List<PropertyTransfer>
    ): Simulator {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1.5"))),
                Entity(id = 2, name = "C", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "5")))
            ),
            behaviours = listOf(
                Behaviour(
                    name = "b", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = formula, actions = actions, probability = 1.0,
                    reaction = reaction, transfers = transfers
                )
            )
        )
        return Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else if (it == 1) 2 else -1 })
    }

    private fun mass(simulator: Simulator, cell: Int) =
        (simulator.propertyValue(cell, "poids") as PropertyValue.Real).value

    @Test
    fun applyActionsResolvesProductAndReactive() {
        val simulator = simulator(
            """set("poids", product(1), get("poids", reactive(1)) + get("poids", reactive(2)))""",
            listOf(Reaction(reactiveId = 2, productId = 2)), "", emptyList()
        )
        simulator.applyActions(
            simulator.model.behaviours.first(), 0, listOf(0, 0), intArrayOf(0, 1), intArrayOf(0, 1)
        )
        assertEquals(6.5, mass(simulator, 0), 1e-9, "appel direct de applyActions")
    }

    /** Le comportement s'applique-t-il du tout quand il porte une ligne de réaction ? */
    @Test
    fun doesTheBehaviourWithAReactionLineApply() {
        val simulator = simulator("""AddProduct(2, 0, 1)""", withReaction = true)
        simulator.oneStep()
        assertEquals(2, simulator.agents[10], "agent créé au sud : le comportement s'est appliqué")
    }

    @Test
    fun setProductWritesInsideAStep() {
        val simulator = simulator("""set("poids", product(1), 7.5)""", withReaction = true)
        simulator.oneStep()
        assertEquals(7.5, mass(simulator, 0), 1e-9, "écriture d'une constante sur product(1)")
    }

    /** Une condition vide doit valoir « toujours » : le modèle MASS n'en met pas sur la prédation. */
    @Test
    fun emptyFormulaAppliesEveryStep() {
        val simulator = simulator(
            """set("poids", product(1), get("poids", reactive(1)) + get("poids", reactive(2)))""",
            listOf(Reaction(reactiveId = 2, productId = 2)), "", emptyList()
        )
        simulator.oneStep()
        assertEquals(6.5, mass(simulator, 0), 1e-9, "condition vide = la réaction s'applique")
    }

    /** Le comportement « Prédation » du fichier MASS, à l'identique : Proie -> Proie en produit. */
    @Test
    fun theUserModelPredation() {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "Proie", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")), movementProbability = 0.0),
                Entity(id = 1, name = "Prédateur", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")), movementProbability = 0.0)
            ),
            behaviours = listOf(
                Behaviour(
                    name = "Prédation", mainReactiveId = 1, mainProductId = 1,
                    reaction = listOf(Reaction(reactiveId = 0, productId = 0)),
                    actions = """set("masse", product(1), get("masse", reactive(1)) + get("masse", reactive(2)) * 0.25); """ +
                        """set("masse", product(2), get("masse", reactive(2)) * 0.75)"""
                )
            )
        )
        // prédateur en (0,0) = case 0, proie à sa droite = case 1
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 1 else if (it == 1) 0 else -1 })
        simulator.oneStep()
        assertEquals(25.0, (simulator.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9, "le prédateur gagne un quart")
        assertEquals(15.0, (simulator.propertyValue(1, "masse") as PropertyValue.Real).value, 1e-9, "la proie perd ce quart")
    }

    /** « Mort (proie) » du fichier MASS : la condition lit la masse du VOISIN. */
    @Test
    fun theDeathConditionReadsTheNeighbourMass() {
        fun sim(neighbourMass: String): Simulator {
            val model = EntityModel(
                entities = listOf(
                    Entity(id = 0, name = "Proie", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, neighbourMass)), movementProbability = 0.0),
                    Entity(id = 1, name = "Prédateur", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")), movementProbability = 0.0)
                ),
                behaviours = listOf(
                    Behaviour(
                        name = "Mort (proie)", mainReactiveId = 1, mainProductId = 1,
                        formula = """get("masse", reactive(2)) < 5.0""",
                        reaction = listOf(Reaction(reactiveId = 0, productId = -1)),
                        actions = """set("masse", product(1), get("masse", reactive(1)) + get("masse", reactive(2)))"""
                    )
                )
            )
            return Simulator(model, createSimulation(size = 10) { if (it == 0) 1 else if (it == 1) 0 else -1 })
        }

        val starving = sim("3.0")
        starving.oneStep()
        assertEquals(-1, starving.agents[1], "une proie sous 5 disparaît")
        assertEquals(23.0, (starving.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9,
            "le prédateur récupère le reste")

        val healthy = sim("40.0")
        healthy.oneStep()
        assertEquals(0, healthy.agents[1], "une proie de 40 reste en place")
    }

    /** L'analyse d'une formule (celle de l'éditeur) doit accepter reactive(n). */
    /** La condition du modèle MASS : get("masse", reactive(1)) >= 30.0 doit s'appliquer. */
    /** Division du fichier MASS : à 40, un prédateur naît sur une case libre et partage. */
    @Test
    fun theDivisionFiresAtThirty() {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "Proie", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")), movementProbability = 0.0),
                Entity(id = 1, name = "Prédateur", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "40.0")), movementProbability = 0.0)
            ),
            behaviours = listOf(
                Behaviour(
                    name = "Division (prédateur)", mainReactiveId = 1, mainProductId = 1,
                    formula = """get("masse", reactive(1)) >= 30.0""",
                    reaction = listOf(Reaction(productId = 1)),
                    actions = """set("masse", product(2), get("masse", reactive(1)) / 2.0); """ +
                        """set("masse", product(1), get("masse", reactive(1)) / 2.0)"""
                )
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 1 else -1 })
        simulator.oneStep()

        assertEquals(20.0, (simulator.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9,
            "le prédateur garde la moitié")
        val child = simulator.agents.toList().withIndex().filter { it.value == 1 && it.index != 0 }
        assertEquals(1, child.size, "un prédateur est né sur une case voisine libre")
        assertEquals(20.0, (simulator.propertyValue(child.single().index, "masse") as PropertyValue.Real).value,
            1e-9, "le nouveau prédateur reçoit l'autre moitié")
    }

    @Test
    fun aConditionOnReactiveOneFires() {
        fun sim(predatorMass: String): Simulator {
            val model = EntityModel(
                entities = listOf(
                    Entity(id = 0, name = "Proie", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, "20.0")), movementProbability = 0.0),
                    Entity(id = 1, name = "Prédateur", properties = listOf(AgentProperty("masse", PropertyType.DOUBLE, predatorMass)), movementProbability = 0.0)
                ),
                behaviours = listOf(
                    Behaviour(
                        name = "Division (prédateur)", mainReactiveId = 1, mainProductId = 1,
                        formula = """get("masse", reactive(1)) >= 30.0""",
                        reaction = listOf(Reaction(productId = 1)),
                        actions = """set("masse", product(1), 1.5)"""
                    )
                )
            )
            return Simulator(model, createSimulation(size = 10) { if (it == 0) 1 else if (it == 1) 0 else -1 })
        }

        val fat = sim("40.0")
        fat.oneStep()
        assertEquals(1.5, (fat.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9,
            "masse 40 >= 30 : l'action doit s'appliquer")

        val slim = sim("20.0")
        slim.oneStep()
        assertEquals(20.0, (slim.propertyValue(0, "masse") as PropertyValue.Real).value, 1e-9,
            "masse 20 < 30 : l'action ne s'applique pas")
    }

    @Test
    fun theValidatorAcceptsReactiveInACondition() {
        assertNull(validateFormula("""get("masse", reactive(1)) >= 30.0"""))
        assertNull(validateFormula("""get("masse", reactive(2)) < 5.0"""))
    }

    @Test
    fun theDeclarativeFormsParse() {
        val actions = """set("poids", product(1), get("poids", reactive(1)) + 1)""".parseActionFormula()
        assertEquals(1, actions.size, "l'action doit s'analyser")
        val set = actions.single() as Action.PropertySet
        assertEquals(PropertyRef.Named("poids"), set.property)
        assertEquals(PropertyAddress.Product(1), set.address)

        val copy = """copy("poids", reactive(2), created(1))""".parseActionFormula().single() as Action.Property
        assertEquals(PropertyAddress.Reactive(2), copy.from)
        assertEquals(PropertyAddress.Created(1), copy.to)
    }

    @Test
    fun theMainAgentReadsItsOwnProperty() {
        // forme par décalage, la seule couverte par les tests existants
        val simulator = simulator("""set("poids", 0, 0, get("poids", 1, 0) + 1)""", withReaction = false)
        simulator.oneStep()
        assertEquals(6.0, mass(simulator, 0), 1e-9, "A reçoit 1.5 remplacé par 5 + 1")
    }

    @Test
    fun theMainAgentReadsTheSecondReactive() {
        val simulator = simulator("""set("poids", product(1), get("poids", reactive(1)) + get("poids", reactive(2)))""", withReaction = true)
        simulator.applyActions(
            simulator.model.behaviours.first(), 0, listOf(0, 0), intArrayOf(0, 1), intArrayOf(0, 1)
        )
        assertEquals(6.5, mass(simulator, 0), 1e-9, "réactif 2 = le voisin C (poids 5)")
    }

    /** Le modèle de l'utilisateur : formule vide et ligne « Propriétés » vide (`transfers: [{}]`). */
    @Test
    fun thePredationWorksWithoutFormulaAndWithAnEmptyTransfer() {
        val simulator = simulator(
            """set("poids", product(1), get("poids", reactive(1)) + get("poids", reactive(2)))""",
            listOf(Reaction(reactiveId = 2, productId = 2)), "", listOf(PropertyTransfer())
        )
        simulator.applyActions(
            simulator.model.behaviours.first(), 0, listOf(0, 0), intArrayOf(0, 1), intArrayOf(0, 1)
        )
        assertEquals(6.5, mass(simulator, 0), 1e-9, "formule vide : la réaction doit s'appliquer à chaque pas")
    }

    @Test
    fun theSecondReactiveReceivesAValue() {
        val simulator = simulator("""set("poids", product(2), get("poids", reactive(2)) * 0.5)""", withReaction = true)
        simulator.applyActions(
            simulator.model.behaviours.first(), 0, listOf(0, 0), intArrayOf(0, 1), intArrayOf(0, 1)
        )
        assertEquals(2.5, mass(simulator, 1), 1e-9, "le voisin C doit passer de 5 à 2.5")
    }
}
