package com.centyllion.model

import com.centyllion.i18n.Locales
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import com.centyllion.expression.parseExpression
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Propriétés d'un type d'agent : nom, type, valeur par défaut, et la propriété intégrée `age`
 * dont la valeur de naissance est [Entity.initialAge].
 */
class AgentPropertiesTest {

    // --- noms -------------------------------------------------------------------------------

    @Test
    fun testPropertyNames() {
        assertTrue(isPropertyName("poids"))
        assertTrue(isPropertyName("Poids"))
        assertTrue(isPropertyName("_x1"))
        assertTrue(isPropertyName("p2"))
        assertFalse(isPropertyName("1poids"), "un nom commence par une lettre ou _")
        assertFalse(isPropertyName("poids total"), "aucun espace")
        assertFalse(isPropertyName("poids-total"), "aucun caractère autre que lettre, chiffre, _")
        assertFalse(isPropertyName(""))
    }

    // --- valeurs par défaut -----------------------------------------------------------------

    @Test
    fun testDefaultLiterals() {
        assertEquals(PropertyValue.Integer(12), readDefault("12", PropertyType.UINT))
        assertNull(readDefault("-1", PropertyType.UINT), "un entier non signé ne peut pas être négatif")
        assertNull(readDefault("1.5", PropertyType.UINT), "un entier non signé est entier")
        assertEquals(PropertyValue.Integer(-3), readDefault("-3", PropertyType.INT))
        assertEquals(PropertyValue.Real(1.5), readDefault("1.5", PropertyType.DOUBLE))
        assertEquals(PropertyValue.Real(0.0), readDefault("0", PropertyType.POSITIVE_DOUBLE))
        assertNull(readDefault("-0.5", PropertyType.POSITIVE_DOUBLE))
        assertEquals(PropertyValue.Bool(true), readDefault("true", PropertyType.BOOL))
        assertEquals(PropertyValue.Bool(false), readDefault("false", PropertyType.BOOL))
        assertNull(readDefault("vrai", PropertyType.BOOL))
        assertEquals(PropertyValue.Text("abc"), readDefault("abc", PropertyType.STRING))
        assertEquals(PropertyValue.Text("abc"), readDefault("\"abc\"", PropertyType.STRING), "les guillemets sont retirés")
        assertEquals(
            PropertyValue.Vector(listOf(1.0, 2.0)),
            readDefault("vec2(1, 2)", PropertyType.VECTOR2)
        )
        assertEquals(
            PropertyValue.Vector(listOf(1.0, 2.0)),
            readDefault("1, 2", PropertyType.VECTOR2),
            "la forme courte est acceptée"
        )
        assertNull(readDefault("1, 2, 3", PropertyType.VECTOR2), "deux composantes exactement")
        assertEquals(
            PropertyValue.Vector(listOf(1.0, 2.0, 3.0)),
            readDefault("vec3(1, 2, 3)", PropertyType.VECTOR3)
        )
    }

    @Test
    fun testDefaultErrorsNameTheProblem() {
        assertTrue(defaultError("-1", PropertyType.UINT)!!.contains("negative"))
        assertTrue(defaultError("1.5", PropertyType.UINT)!!.contains("not an unsigned integer"))
        assertTrue(defaultError("x", PropertyType.DOUBLE)!!.contains("not a number"))
        assertTrue(defaultError("1, 2, 3", PropertyType.VECTOR2)!!.contains("vec2(x, y)"))
        assertNull(defaultError("true", PropertyType.BOOL))
    }

    // --- diagnostic du modèle ---------------------------------------------------------------

    private fun problems(entity: Entity, model: EntityModel = EntityModel(entities = listOf(entity))): List<String> =
        model.diagnose(Locales.default).map { it.message }

    @Test
    fun testDiagnoseProperties() {
        val entity = Entity(
            id = 0, name = "A", initialAge = -1,
            properties = listOf(
                AgentProperty("1poids", PropertyType.DOUBLE, "1"),
                AgentProperty("age", PropertyType.UINT, "0"),
                AgentProperty("masse", PropertyType.DOUBLE, "x"),
                AgentProperty("masse", PropertyType.INT, "1"),
                AgentProperty("", PropertyType.BOOL, "true"),
            )
        )
        val messages = problems(entity)
        assertTrue(messages.any { it.contains("initial age") }, messages.toString())
        assertTrue(messages.any { it.contains("'1poids' is invalid") }, messages.toString())
        assertTrue(messages.any { it.contains("'age' is built in") }, messages.toString())
        assertTrue(messages.any { it.contains("Property 'masse': ") }, messages.toString())
        assertTrue(messages.any { it.contains("'masse' is declared twice") }, messages.toString())
        assertTrue(messages.any { it.contains("has no name") }, messages.toString())
    }

    @Test
    fun testAValidEntityHasNoProblem() {
        val entity = Entity(
            id = 0, name = "A", initialAge = 20,
            properties = listOf(
                AgentProperty("poids", PropertyType.DOUBLE, "1.5"),
                AgentProperty("_flag", PropertyType.BOOL, "false"),
            )
        )
        assertEquals(emptyList(), problems(entity))
        assertEquals(AGE_PROPERTY, entity.ageProperty.name)
        assertEquals(20, (entity.ageProperty.defaultValue as PropertyValue.Integer).value)
        assertEquals(PropertyType.UINT, entity.ageProperty.type)
        assertEquals("poids", entity.property("poids")?.name)
        assertNull(entity.property("inconnue"))
        // identifiants : 0 pour age, puis l'ordre de déclaration
        assertEquals(0, entity.propertyId(AGE_PROPERTY))
        assertEquals(1, entity.propertyId("poids"))
        assertEquals(2, entity.propertyId("_flag"))
        assertEquals(-1, entity.propertyId("inconnue"))
        assertEquals(listOf(0, 1, 2), entity.indexedProperties.map { it.first })
        assertEquals(AGE_PROPERTY, entity.propertyById(0)?.name)
        assertEquals("_flag", entity.propertyById(2)?.name)
        assertNull(entity.propertyById(3))
    }

    // --- la propriété age dans le moteur ---------------------------------------------------

    @Test
    fun testTheInitialAgeIsAppliedAtBirth() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A", initialAge = 20), Entity(id = 1, name = "B", initialAge = 5)),
            behaviours = listOf(
                Behaviour(name = "seed B", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = "step == 1", actions = "AddProduct(1, 1, 0)", probability = 1.0)
            )
        )
        val simulation = createSimulation(size = 10) { if (it == 0) 0 else -1 }
        val simulator = Simulator(model, simulation)
        assertEquals(20, simulator.ages[0], "l'agent posé dans la grille naît à l'âge initial de son type")
        simulator.oneStep()
        assertEquals(21, simulator.ages[0], "l'âge avance d'un pas")
        assertEquals(5, simulator.ages[1], "l'agent ajouté par Add naît à l'âge initial de son type")
    }

    @Test
    fun testTheInitialAgeComesBackOnReset() {
        val model = EntityModel(entities = listOf(Entity(id = 0, name = "A", initialAge = 7)))
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else -1 })
        repeat(3) { simulator.oneStep() }
        assertEquals(10, simulator.ages[0])
        simulator.reset()
        assertEquals(7, simulator.ages[0], "un retour au départ restaure l'âge initial")
    }

    // --- migration de « Avec l'âge de » -----------------------------------------------------

    @Test
    fun testAgeInheritanceMigratesToACopyLine() {
        val behaviour = Behaviour(
            name = "A -> B", mainReactiveId = 0, mainProductId = 1, sourceReactive = 0,
            reaction = listOf(
                Reaction(reactiveId = 1, productId = 2, sourceReactive = 2),
                Reaction(reactiveId = 2, productId = 3) // pas d'héritage
            )
        )
        val migrated = behaviour.migrateAgeInheritance()
        assertEquals(-1, migrated.sourceReactive)
        assertEquals(listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, 1)), migrated.transfers)
        assertEquals(-1, migrated.reaction[0].sourceReactive)
        assertEquals(
            listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, 3)),
            migrated.reaction[0].transfers,
            "le réactif 2 de l'ancienne numérotation (0 = principal) devient 3"
        )
        assertEquals(emptyList(), migrated.reaction[1].transfers, "un produit sans héritage reste sans ligne")
        assertEquals(migrated, migrated.migrateAgeInheritance(), "la migration est idempotente")
    }

    @Test
    fun testMigrationLeavesAnUnrelatedModelAlone() {
        val model = EntityModel(entities = listOf(Entity(id = 0, name = "A")),
            behaviours = listOf(Behaviour(name = "b", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0)))
        // sourceReactive = 0 est un vrai héritage : migration
        assertTrue(model.migrateAgeInheritance().behaviours[0].transfers.isNotEmpty())
        // sans héritage, rien ne bouge
        val plain = EntityModel(entities = listOf(Entity(id = 0, name = "A")),
            behaviours = listOf(Behaviour(name = "b", mainReactiveId = 0, mainProductId = 0)))
        assertSame(plain, plain.migrateAgeInheritance())
    }

    // --- diagnostic des lignes « Propriétés » ----------------------------------------------

    private fun transferProblems(behaviour: Behaviour, entities: List<Entity>): List<String> =
        EntityModel(entities = entities, behaviours = listOf(behaviour))
            .diagnose(Locales.default).map { it.message }

    @Test
    fun testAPropertyMustExistOnBothAgents() {
        val entities = listOf(
            Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1"))),
            Entity(id = 1, name = "B")
        )
        val messages = transferProblems(
            Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                transfers = listOf(PropertyTransfer("poids", PropertyOperation.COPY, 1))),
            entities
        )
        assertTrue(messages.any { it.contains("Agent B has no property 'poids'") }, messages.toString())
    }

    @Test
    fun testTheTwoTypesMustMatch() {
        val entities = listOf(
            Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1"))),
            Entity(id = 1, name = "B", properties = listOf(AgentProperty("poids", PropertyType.INT, "1")))
        )
        val messages = transferProblems(
            Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                transfers = listOf(PropertyTransfer("poids", PropertyOperation.COPY, 1))),
            entities
        )
        assertTrue(messages.any { it.contains("needs the same type") }, messages.toString())
    }

    @Test
    fun testArithmeticNeedsANumericProperty() {
        val entities = listOf(
            Entity(id = 0, name = "A", properties = listOf(AgentProperty("vu", PropertyType.BOOL, "false"))),
            Entity(id = 1, name = "B", properties = listOf(AgentProperty("vu", PropertyType.BOOL, "false")))
        )
        val messages = transferProblems(
            Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                transfers = listOf(PropertyTransfer("vu", PropertyOperation.ADD, 1))),
            entities
        )
        assertTrue(messages.any { it.contains("needs a numeric property") }, messages.toString())
    }

    @Test
    fun testACopyOfAgeIsValidAndAnUnknownReactiveIsRefused() {
        val entities = listOf(Entity(id = 0, name = "A", initialAge = 3), Entity(id = 1, name = "B"))
        assertTrue(
            transferProblems(
                Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                    transfers = listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, 1))),
                entities
            ).isEmpty()
        )
        val messages = transferProblems(
            Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                transfers = listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, 9))),
            entities
        )
        assertTrue(messages.any { it.contains("Reactive 9 doesn't exist") }, messages.toString())
    }

    // --- transfert de age par le moteur ----------------------------------------------------

    /**
     * Un agent A (âge initial 10) en (0,0), un agent C (âge initial 3) en (1,0) ; au pas 2,
     * A devient B et la ligne « Propriétés » du produit copie l'âge du réactif 2 (C).
     * À ce moment A a 12 et C a 5 : le produit doit prendre 5.
     */
    private fun transferModel(operation: PropertyOperation): EntityModel = EntityModel(
        entities = listOf(
            Entity(id = 0, name = "A", initialAge = 10),
            Entity(id = 1, name = "B", initialAge = 0),
            Entity(id = 2, name = "C", initialAge = 3)
        ),
        behaviours = listOf(
            Behaviour(
                name = "A->B", mainReactiveId = 0, mainProductId = 1, formula = "step == 2",
                probability = 1.0,
                // le voisin C garde son propre âge (réactif 1 de sa ligne, pas l'agent principal)
                reaction = listOf(Reaction(reactiveId = 2, productId = 2, sourceReactive = 1)),
                transfers = listOf(PropertyTransfer(AGE_PROPERTY, operation, 2))
            )
        )
    )

    private fun transferSimulator(operation: PropertyOperation): Simulator {
        val simulator = Simulator(
            transferModel(operation),
            createSimulation(size = 10) { if (it == 0 || it == 1) (if (it == 0) 0 else 2) else -1 }
        )
        simulator.oneStep()
        simulator.oneStep()
        return simulator
    }

    @Test
    fun testCopyTransfersTheAgeOfTheSourceReactive() {
        val simulator = transferSimulator(PropertyOperation.COPY)
        assertEquals(1, simulator.agents[0], "A est devenu B")
        assertEquals(5, simulator.ages[0], "B prend l'âge de C (3 + 2 pas), pas celui de A (12)")
        assertEquals(5, simulator.ages[1], "la source, en copie, ne change pas")
    }

    /** Transfert de l'agent principal vers lui-même : la cellule produit reçoit le résultat. */
    private fun selfTransfer(operation: PropertyOperation): Simulator {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A", initialAge = 10), Entity(id = 1, name = "B", initialAge = 0)),
            behaviours = listOf(
                Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1, formula = "step == 2",
                    probability = 1.0,
                    transfers = listOf(PropertyTransfer(AGE_PROPERTY, operation, 1)))
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else -1 })
        simulator.oneStep()
        simulator.oneStep()
        return simulator
    }

    @Test
    fun testTransferAndExchangeOnAge() {
        // transfert : le produit prend l'âge de la source (12) ; la remise à la valeur par défaut
        // de la source porte sur la même cellule, que le produit occupe ensuite
        assertEquals(12, selfTransfer(PropertyOperation.TRANSFER).ages[0])
    }

    @Test
    fun testAddAndSubOnAge() {
        // base = âge initial du produit (0), source = âge de l'agent principal (12)
        assertEquals(12, selfTransfer(PropertyOperation.ADD).ages[0])
        assertEquals(0, selfTransfer(PropertyOperation.SUB).ages[0], "0 - 12 est borné à 0")
    }

    @Test
    fun testTheMigratedFormBehavesLikeTheOldOne() {
        // ancienne forme : sourceReactive = 0 sur le produit principal (l'agent garde son âge)
        val old = EntityModel(
            entities = listOf(Entity(id = 0, name = "A"), Entity(id = 1, name = "B")),
            behaviours = listOf(Behaviour(name = "A->B", mainReactiveId = 0, mainProductId = 1,
                sourceReactive = 0, formula = "step == 3", probability = 1.0))
        )
        val before = Simulator(old, createSimulation(size = 10) { if (it == 0) 0 else -1 })
        repeat(3) { before.oneStep() }
        val migrated = Simulator(old.migrateAgeInheritance(), createSimulation(size = 10) { if (it == 0) 0 else -1 })
        repeat(3) { migrated.oneStep() }
        assertEquals(before.agents.toList(), migrated.agents.toList())
        assertEquals(before.ages.toList(), migrated.ages.toList(), "la forme migrée donne les mêmes âges")
    }

    // --- stockage des valeurs par case -----------------------------------------------------

    private fun storageModel(): EntityModel = EntityModel(
        entities = listOf(
            Entity(id = 0, name = "A", initialAge = 0,
                properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1.5"))),
            Entity(id = 1, name = "B", initialAge = 0,
                properties = listOf(
                    AgentProperty("poids", PropertyType.DOUBLE, "3"),
                    AgentProperty("compte", PropertyType.UINT, "2")
                ))
        ),
        behaviours = listOf(
            Behaviour(name = "seed", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                formula = "step == 1", actions = "AddProduct(1, 1, 0)", probability = 1.0)
        )
    )

    @Test
    fun testThePropertiesStartAtTheirDefaultValue() {
        val simulator = Simulator(storageModel(), createSimulation(size = 10) { if (it == 0) 0 else -1 })
        assertEquals(PropertyValue.Real(1.5), simulator.propertyValue(0, "poids"))
        simulator.oneStep()
        // B est apparu en (1, 0) avec les valeurs par défaut de son type
        assertEquals(PropertyValue.Real(3.0), simulator.propertyValue(1, "poids"))
        assertEquals(PropertyValue.Integer(2), simulator.propertyValue(1, "compte"))
        assertNull(simulator.propertyValue(0, "inconnue"), "une propriété non déclarée n'a pas de réserve")
    }

    @Test
    fun testAValueFollowsAnAgentThatMoves() {
        val model = storageModel().copy(
            behaviours = listOf(
                Behaviour(name = "move", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = "step == 1", actions = "Move(0, 0, 0, 0, 1)", probability = 1.0)
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else -1 })
        simulator.setPropertyValue(0, "poids", PropertyValue.Real(4.0))
        assertEquals(PropertyValue.Real(4.0), simulator.propertyValue(0, "poids"))
        simulator.oneStep()
        assertEquals(PropertyValue.Real(4.0), simulator.propertyValue(10, "poids"), "la valeur suit l'agent en (0, 1)")
        assertEquals(PropertyValue.Real(1.5), simulator.propertyValue(0, "poids"), "la case quittée reprend la valeur par défaut")
    }

    @Test
    fun testResetRestoresTheDefaultValues() {
        val simulator = Simulator(storageModel(), createSimulation(size = 10) { if (it == 0) 0 else -1 })
        simulator.setPropertyValue(0, "poids", PropertyValue.Real(9.0))
        simulator.reset()
        assertEquals(PropertyValue.Real(1.5), simulator.propertyValue(0, "poids"))
    }

    @Test
    fun testTheStorageHonoursTheDeclaredTypes() {
        val simulator = Simulator(storageModel(), createSimulation(size = 10) { if (it == 0) 0 else -1 })
        // un entier non signé ne descend pas sous zéro
        simulator.setPropertyValue(0, "compte", PropertyValue.Integer(-4))
        assertEquals(PropertyValue.Integer(0), simulator.propertyValue(0, "compte"))
        // une valeur d'un autre type ne s'écrit pas
        simulator.setPropertyValue(0, "poids", PropertyValue.Integer(3))
        assertEquals(PropertyValue.Real(3.0), simulator.propertyValue(0, "poids"), "un entier s'écrit dans un double")
        simulator.setPropertyValue(0, "compte", PropertyValue.Real(7.8))
        assertEquals(PropertyValue.Integer(7), simulator.propertyValue(0, "compte"), "un réel est tronqué dans un entier")
    }

    // --- les cinq opérations sur une propriété déclarée ------------------------------------

    /**
     * A (poids 1.5) en (0,0), C (poids par défaut 0.5, mis à 5.0) en (1,0). Au premier pas, A
     * devient B et la ligne « Propriétés » du produit applique l'opération sur `poids`, dont la
     * source est le réactif 2 (C).
     */
    private fun propertyTransfer(operation: PropertyOperation): Simulator {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1.5"))),
                Entity(id = 1, name = "B", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "0"))),
                Entity(id = 2, name = "C", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "0.5")))
            ),
            behaviours = listOf(
                Behaviour(
                    name = "A->B", mainReactiveId = 0, mainProductId = 1, formula = "step == 1",
                    probability = 1.0,
                    reaction = listOf(Reaction(reactiveId = 2, productId = 2, sourceReactive = 1)),
                    transfers = listOf(PropertyTransfer("poids", operation, 2))
                )
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else if (it == 1) 2 else -1 })
        simulator.setPropertyValue(1, "poids", PropertyValue.Real(5.0))
        simulator.oneStep()
        return simulator
    }

    @Test
    fun testCopyMovesTheValueToTheProduct() {
        val simulator = propertyTransfer(PropertyOperation.COPY)
        assertEquals(1, simulator.agents[0], "A est devenu B")
        assertEquals(PropertyValue.Real(5.0), simulator.propertyValue(0, "poids"))
        assertEquals(PropertyValue.Real(5.0), simulator.propertyValue(1, "poids"), "la source est inchangée")
    }

    @Test
    fun testTransferResetsTheSourceValue() {
        val simulator = propertyTransfer(PropertyOperation.TRANSFER)
        assertEquals(PropertyValue.Real(5.0), simulator.propertyValue(0, "poids"))
        assertEquals(PropertyValue.Real(0.5), simulator.propertyValue(1, "poids"), "la source reprend sa valeur par défaut")
    }



    @Test
    fun testAddAndSubCombineTheValues() {
        assertEquals(PropertyValue.Real(6.5), propertyTransfer(PropertyOperation.ADD).propertyValue(0, "poids"))
        assertEquals(PropertyValue.Real(-3.5), propertyTransfer(PropertyOperation.SUB).propertyValue(0, "poids"))
    }

    // --- littéraux de chaîne ---------------------------------------------------------------

    @Test
    fun testStringLiteralsAreParsed() {
        // parseExpression rend une parenthèse autour de l'expression : on lit son enfant
        fun literalOf(text: String) =
            ((text.parseExpression() as com.centyllion.expression.ParenthesisExpression).child
                as com.centyllion.expression.StringLiteral).value.value
        assertEquals("abc", literalOf("\"abc\""))
        // les guillemets et les échappements
        assertEquals("a\"b", literalOf("\"a\\\"b\""))
        // une chaîne n'est pas un prédicat
        assertTrue(validatePredicateFormula("\"abc\"")!!.contains("logical predicate"))
    }

    @Test
    fun theShortAddressFormsAreTheSameAddresses() {
        // r(n) = reactive(n), p(n) = product(n), c(n) = created(n)
        val copy = """copy("poids", r(2), p(1))""".parseActionFormula().single() as Action.Property
        assertEquals(PropertyAddress.Reactive(2), copy.from)
        assertEquals(PropertyAddress.Product(1), copy.to)
        val written = """set("poids", c(1), 5)""".parseActionFormula().single() as Action.PropertySet
        assertEquals(PropertyAddress.Created(1), written.address)
        // les formes longues restent acceptées, et donnent exactement la même chose
        val long = """copy("poids", reactive(2), product(1))""".parseActionFormula().single() as Action.Property
        assertEquals(long.from, copy.from)
        assertEquals(long.to, copy.to)
    }

    @Test
    fun testStringValuesConcatenateButRefuseArithmetic() {
        val evaluator = NetbioDynEvaluator(null)
        assertEquals(com.centyllion.expression.StringValue("ab"), evaluator.evaluate("\"a\" + \"b\"".parseExpression()))
        // « + » concatène dès qu'une chaîne est en jeu : « a » + 1 donne « a1 »
        assertEquals(com.centyllion.expression.StringValue("a1"), evaluator.evaluate("\"a\" + 1".parseExpression()))
        // les autres opérations restent refusées
        assertFailsWith<com.centyllion.expression.EvaluationException> {
            evaluator.evaluate("\"a\" * 2".parseExpression())
        }
    }

    // --- formes d'action sur les propriétés ------------------------------------------------

    @Test
    fun testPropertyActionsAreParsed() {
        // forme déclarative : un réactif en source, un produit en destination
        val copy = """copy("poids", reactive(2), product(1))""".parseActionFormula().single()
        assertTrue(copy is Action.Property, "copy est une action de propriété")
        copy as Action.Property
        assertEquals(PropertyOperation.COPY, copy.operation)
        assertEquals(PropertyRef.Named("poids"), copy.property)
        assertEquals(PropertyAddress.Reactive(2), copy.from)
        assertEquals(PropertyAddress.Product(1), copy.to)

        // un agent créé par Add se vise avec created(n)
        val toCreated = """transfer("poids", reactive(1), created(2))""".parseActionFormula().single() as Action.Property
        assertEquals(PropertyOperation.TRANSFER, toCreated.operation)
        assertEquals(PropertyAddress.Created(2), toCreated.to)

        // les décalages restent écrits comme avant
        val byId = "add(1, 1, 0, 0, 1)".parseActionFormula().single() as Action.Property
        assertEquals(PropertyOperation.ADD, byId.operation)
        assertEquals(PropertyRef.Identified(1), byId.property)
        assertEquals(PropertyAddress.Offset(1, 0), byId.from)
        assertEquals(PropertyAddress.Offset(0, 1), byId.to)

        val set = """set("poids", product(1), 7.5)""".parseActionFormula().single()
        assertTrue(set is Action.PropertySet, "set écrit une valeur sur un produit")

        // un réactif ne s'écrit pas, un produit ne se lit pas, exchange n'existe plus
        assertTrue(runCatching { """set("poids", reactive(2), 5)""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("read-only"))
        assertTrue(runCatching { """set("poids", 2, 5)""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("read-only"))
        assertTrue(runCatching { """copy("poids", reactive(2), reactive(3))""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("read-only"))
        assertTrue(runCatching { """exchange("poids", reactive(2), product(1))""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("no longer exists"))

        // un réactif commence à 1, un décalage reste dans -1..1
        assertTrue(runCatching { """copy("poids", reactive(2), product(1))""".parseActionFormula() }
            .isSuccess)
        assertTrue(runCatching { """copy("poids", 0, 0, 0, 1)""".parseActionFormula() }
            .isSuccess)
        assertTrue(runCatching { """copy("poids", 2, 0, 0, 1)""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("must be -1, 0 or 1"))
        // get rend une valeur : le refus dit où l'écrire
        assertTrue(runCatching { """get("poids", 1)""".parseActionFormula() }
            .exceptionOrNull()?.message!!.contains("returns a value"))
    }

    /** Un modèle avec A (poids 1.5) en (0,0) et C (poids 5.0) en (1,0). */
    private fun actionModel(actions: String, formula: String = "step == 1"): Simulator {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "1.5"))),
                Entity(id = 2, name = "C", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE, "5")))
            ),
            behaviours = listOf(
                Behaviour(name = "b", mainReactiveId = 0, mainProductId = 0, sourceReactive = 0,
                    formula = formula, actions = actions, probability = 1.0)
            )
        )
        return Simulator(model, createSimulation(size = 10) { if (it == 0) 0 else if (it == 1) 2 else -1 })
    }

    @Test
    fun testSetWritesAValueOnACell() {
        val simulator = actionModel("set(\"poids\", 0, 0, 7.5)")
        simulator.oneStep()
        assertEquals(PropertyValue.Real(7.5), simulator.propertyValue(0, "poids"))
        assertEquals(PropertyValue.Real(5.0), simulator.propertyValue(1, "poids"), "l'autre agent ne bouge pas")
    }

    @Test
    fun testCopyBetweenTwoCells() {
        val simulator = actionModel("copy(\"poids\", 0, 0, 1, 0)")
        simulator.oneStep()
        assertEquals(PropertyValue.Real(1.5), simulator.propertyValue(1, "poids"), "C reçoit la valeur de A")
        assertEquals(PropertyValue.Real(1.5), simulator.propertyValue(0, "poids"))
    }

    @Test
    fun testGetReadsANeighbouringValue() {
        val simulator = actionModel("set(\"poids\", 0, 0, get(\"poids\", 1, 0) + 1)")
        simulator.oneStep()
        assertEquals(PropertyValue.Real(6.0), simulator.propertyValue(0, "poids"), "5 + 1")
    }

    @Test
    fun testTheIdFormTargetsTheSameProperty() {
        // 0 = age, 1 = poids ; set par identifiant sur la case du comportement
        val simulator = actionModel("set(1, 0, 0, 3.25)")
        simulator.oneStep()
        assertEquals(PropertyValue.Real(3.25), simulator.propertyValue(0, "poids"))
    }

    // --- format ---------------------------------------------------------------------------

    @Test
    fun testThePropertiesSurviveSerialization() {
        val entity = Entity(
            id = 0, name = "A", initialAge = 20,
            properties = listOf(
                AgentProperty("poids", PropertyType.DOUBLE, "1.5"),
                AgentProperty("_flag", PropertyType.BOOL, "false"),
                AgentProperty("pos", PropertyType.VECTOR2, "vec2(1, 2)"),
                AgentProperty("nom", PropertyType.STRING, "abc"),
                AgentProperty("compte", PropertyType.UINT, "3"),
            )
        )
        val json = Json { encodeDefaults = true }
        val text = json.encodeToString(Entity.serializer(), entity)
        assertTrue(text.contains("\"uint\""), text)
        assertTrue(text.contains("\"vector2\""), text)
        val back = json.decodeFromString(Entity.serializer(), text)
        assertEquals(entity.properties, back.properties)
        assertEquals(20, back.initialAge)
    }

    @Test
    fun testAnOldEntityWithoutPropertiesIsReadable() {
        val text = """{"id":0,"name":"A","color":"red","icon":"square-full","invisible":false,""" +
            """"size":1.0,"description":"","halfLife":0,"movementProbability":0.0,"allowedDirection":["Left"],""" +
            """"fieldProductions":{},"fieldInfluences":{},"fieldPermeable":{}}"""
        val entity = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            .decodeFromString(Entity.serializer(), text)
        assertEquals(0, entity.initialAge)
        assertEquals(emptyList(), entity.properties)
    }

    // --- « toutes les propriétés » : héritage de plusieurs propriétés d'un coup ---------------

    /**
     * A (case 0) devient B ; le voisin C (case 1) est le réactif 2. Une ligne « toutes les
     * propriétés » en copie doit reporter poids **et** compte de C sur B, alors qu'une ligne
     * nominative n'en reporterait qu'une.
     */
    @Test
    fun testAllPropertiesCopiesEverySharedProperty() {
        val properties = listOf(
            AgentProperty("poids", PropertyType.DOUBLE),
            AgentProperty("compte", PropertyType.UINT)
        )
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", properties = properties),
                Entity(id = 1, name = "B", properties = properties),
                Entity(id = 2, name = "C", properties = properties)
            ),
            behaviours = listOf(
                Behaviour(
                    name = "A->B", mainReactiveId = 0, mainProductId = 1, formula = "step == 1",
                    probability = 1.0,
                    reaction = listOf(Reaction(reactiveId = 2, productId = 2, sourceReactive = 1)),
                    transfers = listOf(PropertyTransfer(ALL_PROPERTIES, PropertyOperation.COPY, 2))
                )
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 1) 2 else if (it == 0) 0 else -1 })
        simulator.setPropertyValue(1, "poids", PropertyValue.Real(2.5))
        simulator.setPropertyValue(1, "compte", PropertyValue.Integer(7))

        simulator.oneStep()

        assertEquals(1, simulator.agents[0], "A est devenu B")
        assertEquals(PropertyValue.Real(2.5), simulator.propertyValue(0, "poids"), "poids est hérité")
        assertEquals(PropertyValue.Integer(7), simulator.propertyValue(0, "compte"), "compte est hérité")
    }

    /** Une propriété que le produit ne déclare pas est ignorée : rien n'est inventé. */
    @Test
    fun testAllPropertiesOnlyTakesTheSharedOnes() {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 0, name = "A", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE))),
                Entity(id = 1, name = "B", properties = listOf(AgentProperty("poids", PropertyType.DOUBLE))),
                Entity(
                    id = 2, name = "C",
                    properties = listOf(
                        AgentProperty("poids", PropertyType.DOUBLE),
                        AgentProperty("note", PropertyType.STRING)
                    )
                )
            ),
            behaviours = listOf(
                Behaviour(
                    name = "A->B", mainReactiveId = 0, mainProductId = 1, formula = "step == 1",
                    probability = 1.0,
                    reaction = listOf(Reaction(reactiveId = 2, productId = 2, sourceReactive = 1)),
                    transfers = listOf(PropertyTransfer(ALL_PROPERTIES, PropertyOperation.COPY, 2))
                )
            )
        )
        val simulator = Simulator(model, createSimulation(size = 10) { if (it == 1) 2 else if (it == 0) 0 else -1 })
        simulator.setPropertyValue(1, "poids", PropertyValue.Real(2.5))
        simulator.setPropertyValue(1, "note", PropertyValue.Text("abc"))

        simulator.oneStep()

        assertEquals(1, simulator.agents[0])
        assertEquals(PropertyValue.Real(2.5), simulator.propertyValue(0, "poids"), "poids est commun")
        assertEquals(
            PropertyValue.Text(""), simulator.propertyValue(0, "note"),
            "B ne déclare pas note : la valeur de C n'est pas copiée, la réserve garde son défaut"
        )
    }
}
