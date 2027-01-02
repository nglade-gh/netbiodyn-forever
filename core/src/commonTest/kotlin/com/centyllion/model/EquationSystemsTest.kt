package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EquationSystemsTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }

    private fun agentModel(system: EquationSystem, equation: String = "-v"): EntityModel = EntityModel(
        entities = listOf(
            Entity(
                id = 0, name = "A",
                properties = listOf(AgentProperty(name = "v", type = PropertyType.DOUBLE, default = "1"))
            )
        ),
        equationSystems = listOf(system.copy(equations = listOf(SystemEquation("v", equation))))
    )

    private fun agentSystem(): EquationSystem = EquationSystem(
        name = "Decay", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 0.5,
        target = EquationTarget(kind = SYSTEM_TARGET_AGENT, entity = 0, properties = listOf("v")),
    )

    @Test
    fun agentOdeDecaysExponentially() {
        val model = agentModel(agentSystem())
        assertTrue(model.diagnose(English).isEmpty(), "modele valide")
        val sim = Simulator(model, createSimulation(size = 3) { 0 })
        sim.oneStep()
        val v1 = sim.propertyValue(0, "v") as PropertyValue.Real
        assertEquals(0.5, v1.value, 1e-5)
        sim.oneStep()
        val v2 = sim.propertyValue(0, "v") as PropertyValue.Real
        assertEquals(0.25, v2.value, 1e-5)
    }

    @Test
    fun globalOdeUpdatesVariables() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            variables = listOf(
                GlobalVariable("x", PropertyType.DOUBLE, "1"),
                GlobalVariable("y", PropertyType.DOUBLE, "0"),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Oscillator", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_VARIABLES, variables = listOf("x", "y")),
                    equations = listOf(SystemEquation("x", "y"), SystemEquation("y", "-x")),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide")
        val sim = Simulator(model, createSimulation(size = 2) { 0 })
        sim.oneStep()
        assertEquals(1.0, (sim.globalVariableValue("x") as com.centyllion.expression.FloatValue).value.toDouble(), 1e-5)
        assertEquals(-0.1, (sim.globalVariableValue("y") as com.centyllion.expression.FloatValue).value.toDouble(), 1e-5)
    }

    @Test
    fun fieldDiffusionConservesMassAndSpreads() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0)),
            equationSystems = listOf(
                EquationSystem(
                    name = "Heat", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "0.25 * laplacian(u)")),
                    initial = mapOf("u" to "x == 2 && y == 2 ? 1 : 0"),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide")
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        sim.oneStep() // initialise le champ au premier pas
        assertEquals(1f, sim.fields[0]!![2 * 5 + 2], "condition initiale")
        val before = sim.fields[0]!!.sum()
        sim.oneStep()
        val after = sim.fields[0]!!
        assertEquals(before, after.sum(), 1e-4f, "diffusion torique conserve la masse")
        assertTrue(after[2 * 5 + 2] < 1f, "le centre diffuse")
        assertTrue(after[2 * 5 + 1] > 0f, "un voisin recoit")
    }

    @Test
    fun zeroRateFieldKeepsItsValueAcrossSteps() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "u", speed = 0f, halfLife = 0),
                Field(id = 1, name = "static", speed = 0f, halfLife = 0),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "HeatAndStatic", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1)),
                    equations = listOf(
                        SystemEquation("u", "0.25 * laplacian(u)"),
                        SystemEquation("static", "0"),
                    ),
                    initial = mapOf(
                        "u" to "x == 2 && y == 2 ? 1 : 0",
                        "static" to "0.5 + 0.1 * x",
                    ),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide")
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        sim.oneStep()
        val staticBefore = sim.fields[1]!!.copyOf()
        sim.oneStep()
        assertTrue(sim.fields[1]!!.contentEquals(staticBefore), "un taux litteralement nul ne reecrit pas le champ")
    }

    @Test
    fun fieldEquationReadsBareGlobalVariablesAndInitialValue() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0)),
            variables = listOf(
                GlobalVariable("Du", PropertyType.DOUBLE, "0.5"),
                GlobalVariable("Seed", PropertyType.DOUBLE, "0.5"),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Diffusion", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "Du * laplacian(u)")),
                    initial = mapOf("u" to "Seed * (x == 2 && y == 2 ? 1 : 0)"),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        sim.oneStep()
        assertEquals(0.5f, sim.fields[0]!![2 * 5 + 2], 1e-5f, "condition initiale avec variable globale")
        sim.oneStep()
        assertEquals(0.4f, sim.fields[0]!![2 * 5 + 2], 1e-5f, "Du multiplie bien le laplacien")
        assertEquals(0.025f, sim.fields[0]!![2 * 5 + 1], 1e-5f, "diffusion vers le voisin")
        assertTrue(sim.setGlobalVariableValue("Du", com.centyllion.expression.FloatValue(1.0f)))
        sim.oneStep()
        assertEquals(0.25f, sim.fields[0]!![2 * 5 + 2], 1e-5f, "set(P, Du) change le coefficient lu par l'EDP")
    }

    @Test
    fun formulaEquationReadsBareGlobalVariables() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0)),
            variables = listOf(
                GlobalVariable("Relax", PropertyType.DOUBLE, "2"),
                GlobalVariable("Target", PropertyType.DOUBLE, "0.25"),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Champ", kind = SYSTEM_KIND_FORMULA, method = SYSTEM_METHOD_EULER, dt = 0.5,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "Relax * (Target - current)")),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 4) { -1 })
        for (i in sim.fields[0]!!.indices) sim.fields[0]!![i] = 0f
        sim.oneStep()
        assertTrue(sim.fields[0]!!.all { kotlin.math.abs(it - 0.25f) < 1e-5f }, "le taux Champ lit les variables globales")
    }

    @Test
    fun fieldEquationKeepsCoordinateNamesWhenGlobalVariableHasSameName() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0)),
            variables = listOf(GlobalVariable("x", PropertyType.DOUBLE, "99")),
            equationSystems = listOf(
                EquationSystem(
                    name = "Init", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "0")),
                    initial = mapOf("u" to "x / 10"),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        sim.oneStep()
        assertEquals(0.2f, sim.fields[0]!![2], 1e-5f, "x reste la coordonnee de la case")
    }

    @Test
    fun kernelInitialConditionReadsBareGlobalVariable() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "State", speed = 0f, halfLife = 0)),
            variables = listOf(GlobalVariable("Seed", PropertyType.DOUBLE, "0.25")),
            equationSystems = listOf(
                EquationSystem(
                    name = "Lenia", kind = SYSTEM_KIND_KERNEL, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    kernel = SystemKernel(preset = "lenia", radius = 3, core = "polynomial", rank = 1, beta = listOf(1.0), growth = "gaussian", mu = 0.15, sigma = 0.015),
                    initial = mapOf("State" to "Seed"),
                ),
            ),
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 7) { -1 })
        sim.oneStep()
        assertTrue(sim.fields[0]!!.all { kotlin.math.abs(it - 0.25f) < 1e-5f }, "condition initiale du noyau avec variable globale")
    }

    @Test
    fun fieldEquationUsesNeighbourCountsAndSetPredicates() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "u", speed = 0f, halfLife = 0),
                Field(id = 1, name = "v", speed = 0f, halfLife = 0),
                Field(id = 2, name = "w", speed = 0f, halfLife = 0),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Counts", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1, 2)),
                    equations = listOf(
                        SystemEquation("u", "0.25 * count(0)"),
                        SystemEquation("v", "0.1 * countEmpty()"),
                        SystemEquation("w", "0.1 * count(-1) + 0.05 * (hasAllOf({0}) ? 1 : 0) + 0.02 * (onAgent(0) ? 1 : 0)"),
                    ),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val simulation = createSimulation(size = 5) { index ->
            if (index == 2 * 5 + 1 || index == 1 * 5 + 2) 0 else -1
        }
        val sim = Simulator(model, simulation)
        sim.oneStep()
        val center = 2 * 5 + 2
        assertEquals(0.5f, sim.fields[0]!![center], 1e-5f, "count(0) : deux voisins")
        assertEquals(0.6f, sim.fields[1]!![center], 1e-5f, "countEmpty() : six voisins vides")
        assertEquals(0.27f, sim.fields[2]!![center], 1e-5f, "count(-1), hasAllOf et onAgent")
    }

    @Test
    fun fieldEquationUsesIdListsInCountAndOnAgent() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A"), Entity(id = 1, name = "B")),
            fields = listOf(
                Field(id = 0, name = "u", speed = 0f, halfLife = 0),
                Field(id = 1, name = "v", speed = 0f, halfLife = 0),
                Field(id = 2, name = "w", speed = 0f, halfLife = 0),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Lists", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1, 2)),
                    equations = listOf(
                        SystemEquation("u", "0.25 * count({0, 1})"),
                        SystemEquation("v", "0.25 * count({0, 1}, x, y)"),
                        SystemEquation("w", "0.25 * ((onAgent({0, 1}) ? 1 : 0) + (onAgent({0, 1}, -1, 0) ? 1 : 0))"),
                    ),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val simulation = createSimulation(size = 5) { index ->
            when (index) {
                2 * 5 + 1 -> 0
                1 * 5 + 2 -> 1
                else -> -1
            }
        }
        val sim = Simulator(model, simulation)
        sim.oneStep()
        val center = 2 * 5 + 2
        assertEquals(0.5f, sim.fields[0]!![center], 1e-5f, "count({ids}) : deux voisins de types listés")
        assertEquals(0.5f, sim.fields[1]!![center], 1e-5f, "count({ids}, x, y) autour de la case")
        assertEquals(0.5f, sim.fields[2]!![center], 1e-5f, "onAgent({ids}) et onAgent({ids}, dx, dy)")
    }

    @Test
    fun odeOnVariablesCountsWholeGridAndReadsCurrent() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A"), Entity(id = 1, name = "B")),
            variables = listOf(
                GlobalVariable("n", PropertyType.DOUBLE, "0"),
                GlobalVariable("total", PropertyType.DOUBLE, "0"),
                GlobalVariable("empty", PropertyType.DOUBLE, "0"),
                GlobalVariable("pair", PropertyType.DOUBLE, "0"),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Global counts", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_VARIABLES, variables = listOf("n", "total", "empty", "pair")),
                    equations = listOf(
                        SystemEquation("n", "count(0)"),
                        SystemEquation("total", "count(-1)"),
                        SystemEquation("empty", "count(-2)"),
                        SystemEquation("pair", "count({0, 1})"),
                    ),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val simulation = createSimulation(size = 3) { index ->
            when (index) {
                0 -> 0
                4 -> 1
                else -> -1
            }
        }
        val sim = Simulator(model, simulation)
        sim.oneStep()
        fun value(name: String) = (sim.globalVariableValue(name) as com.centyllion.expression.FloatValue).value.toDouble()
        assertEquals(1.0, value("n"), 1e-5, "un seul agent de type 0")
        assertEquals(2.0, value("total"), 1e-5)
        assertEquals(7.0, value("empty"), 1e-5)
        assertEquals(2.0, value("pair"), 1e-5, "count({ids}) global")
    }

    @Test
    fun odeAgentReadsCurrent() {
        val model = EntityModel(
            entities = listOf(
                Entity(
                    id = 0, name = "A",
                    properties = listOf(AgentProperty(name = "v", type = PropertyType.DOUBLE, default = "1"))
                )
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Decay", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 0.5,
                    target = EquationTarget(kind = SYSTEM_TARGET_AGENT, entity = 0, properties = listOf("v")),
                    equations = listOf(SystemEquation("v", "-current")),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 3) { 0 })
        sim.oneStep()
        val v = sim.propertyValue(0, "v") as PropertyValue.Real
        assertEquals(0.5, v.value, 1e-5)
    }

    @Test
    fun systemDiagnosticRejectsFunctionsOutsideTheirContext() {
        fun fieldModel(rate: String) = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u")),
            equationSystems = listOf(
                EquationSystem(
                    name = "EDP", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", rate)),
                )
            )
        )
        for (rate in listOf("age(1)", "IsVisible(0)", "get(\"masse\", reactive(2))", "population(0)")) {
            val problems = fieldModel(rate).diagnose(English)
            assertTrue(problems.isNotEmpty(), "$rate doit etre refuse dans une EDP")
        }

        fun variablesModel(rate: String) = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            variables = listOf(GlobalVariable("n", PropertyType.DOUBLE, "0")),
            equationSystems = listOf(
                EquationSystem(
                    name = "Global", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_VARIABLES, variables = listOf("n")),
                    equations = listOf(SystemEquation("n", rate)),
                )
            )
        )
        for (rate in listOf("x", "onAgent(0)", "field(0)", "get(\"masse\")", "hasAnyOf({0})", "countEmpty()")) {
            val problems = variablesModel(rate).diagnose(English)
            assertTrue(problems.isNotEmpty(), "$rate doit etre refuse dans une EDO sur variables")
        }
        assertTrue(variablesModel("count(-1) + agent(0, 0) + ageAt(0, 0)").diagnose(English).isEmpty(),
            "count global, agent(x, y) et ageAt(x, y) restent valides")
    }

    @Test
    fun kernelSystemsStayBounded() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "State", speed = 0f, halfLife = 0),
                Field(id = 1, name = "Life", speed = 0.8f, halfLife = 10, formula = "current * 0.9"),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Lenia", kind = SYSTEM_KIND_KERNEL, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    kernel = SystemKernel(preset = "lenia", radius = 3, core = "polynomial", rank = 1, beta = listOf(1.0), growth = "gaussian", mu = 0.15, sigma = 0.015),
                ),
                EquationSystem(
                    name = "SmoothLife", kind = SYSTEM_KIND_KERNEL, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(1)),
                    kernel = SystemKernel(preset = "smoothlife", radius = 4, innerRadius = 1),
                ),
            )
        )
        assertTrue(model.diagnose(English).isNotEmpty(), "le champ Life avec formule doit etre signale")
        val sim = Simulator(model, createSimulation(size = 7) { -1 })
        for (i in 0 until 49) {
            sim.fields[0]!![i] = if (i == 24) 1f else 0.05f
            sim.fields[1]!![i] = if (i == 24) 1f else 0.05f
        }
        sim.oneStep()
        assertTrue(sim.fields[0]!!.all { it in minField..1f })
        assertTrue(sim.fields[1]!!.all { it in minField..1f })
        assertTrue(sim.fields[0]!!.any { it != 0.05f })
        assertTrue(sim.fields[1]!!.any { it != 0.05f })
    }

    @Test
    fun newEquationSystemTargetsTheFirstAgent() {
        val model = EntityModel(
            entities = listOf(
                Entity(id = 3, name = "A"),
                Entity(id = 7, name = "B"),
            )
        )
        val system = model.newEquationSystem("Système")
        assertEquals(SYSTEM_TARGET_AGENT, system.target.kind)
        assertEquals(3, system.target.entity)
        assertEquals(0, system.id)
    }

    @Test
    fun validationRejectsOdeInitialAndOverlappingSystems() {
        val model = agentModel(agentSystem()).copy(
            equationSystems = listOf(
                agentSystem().copy(initial = mapOf("v" to "1")),
                agentSystem().copy(name = "Second", id = 1),
            )
        )
        val problems = model.diagnose(English)
        assertTrue(problems.any { it.message.contains("initial") || it.message.contains("Initial") }, "initial refuse sur une EDO")
        assertTrue(problems.any { it.message.contains("already driven") }, "recouvrement signale")
    }

    @Test
    fun equationSystemRoundTripsJsonAndValidatesBadRate() {
        val model = agentModel(agentSystem())
        val encoded = json.encodeToString(EntityModel.serializer(), model)
        val decoded = json.decodeFromString(EntityModel.serializer(), encoded)
        val original = model.equationSystems.single()
        val restored = decoded.equationSystems.single()
        assertEquals(original.name, restored.name)
        assertEquals(original.kind, restored.kind)
        assertEquals(original.target, restored.target)
        assertEquals(original.equations, restored.equations)
        assertEquals(original.dt, restored.dt)
        assertEquals(original.method, restored.method)
        assertNotNull(decoded.equationSystems.firstOrNull())
        val bad = agentModel(agentSystem(), equation = "v +")
        assertTrue(bad.diagnose(English).isNotEmpty(), "une expression mal formee doit etre signalee")
        val unknown = agentModel(agentSystem(), equation = "v + inconnue")
        assertTrue(unknown.diagnose(English).isNotEmpty(), "une propriete inconnue doit etre signalee")
    }

    @Test
    fun formulaSystemAddsRateToBuiltInFieldDynamics() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0)),
            equationSystems = listOf(
                EquationSystem(
                    name = "Champ", kind = SYSTEM_KIND_FORMULA, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "0.25 - current")),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele Champ valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 4) { -1 })
        for (i in sim.fields[0]!!.indices) sim.fields[0]!![i] = 0.5f
        sim.oneStep()
        assertTrue(sim.fields[0]!!.all { kotlin.math.abs(it - 0.25f) < 1e-5f }, "le taux du systeme Champ conduit le champ")
    }

    @Test
    fun formulaSystemKeepsBuiltInDiffusion() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0.2f, halfLife = 0)),
            equationSystems = listOf(
                EquationSystem(
                    name = "Champ", kind = SYSTEM_KIND_FORMULA, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "0")),
                )
            )
        )
        assertTrue(model.diagnose(English).isEmpty(), "modele Champ valide: " + model.diagnose(English).joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        for (i in sim.fields[0]!!.indices) sim.fields[0]!![i] = 0f
        sim.fields[0]!![2 * 5 + 2] = 1f
        sim.oneStep()
        assertTrue(sim.fields[0]!![2 * 5 + 2] < 1f, "le centre diffuse")
        assertTrue(sim.fields[0]!![2 * 5 + 1] > 0f, "un voisin recoit la diffusion integree")
    }

    @Test
    fun legacyFieldFormulaMigratesToFormulaSystemAndKeepsBehaviour() {
        val legacy = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0.2f, halfLife = 10, formula = "1 / (x + 1) + 0.02 * step")),
        )
        val migrated = legacy.migrated()
        assertEquals("", migrated.fields.single().formula, "la formule du champ est videe")
        val system = migrated.equationSystems.single()
        assertEquals(SYSTEM_KIND_FORMULA, system.kind)
        assertEquals(SYSTEM_TARGET_FIELD, system.target.kind)
        assertEquals(listOf(0), system.target.fields)
        assertEquals("(1 / (x + 1) + 0.02 * step) - current", system.equations.single().rate)
        assertEquals(1.0, system.dt, 1e-9)
        assertTrue(migrated.diagnose(English).isEmpty(), "modele migre valide: " + migrated.diagnose(English).joinToString { it.message })
        assertEquals(migrated, migrated.migrated(), "migration idempotente")

        val a = Simulator(legacy, createSimulation(size = 6) { -1 })
        val b = Simulator(migrated, createSimulation(size = 6) { -1 })
        for (i in a.fields[0]!!.indices) {
            val value = 0.1f + 0.01f * i
            a.fields[0]!![i] = value
            b.fields[0]!![i] = value
        }
        repeat(4) {
            a.oneStep()
            b.oneStep()
        }
        for (i in a.fields[0]!!.indices) {
            assertEquals(a.fields[0]!![i], b.fields[0]!![i], 1e-4f, "meme valeur apres migration (cellule $i)")
        }
    }

    @Test
    fun legacyFieldFormulaTargetedByKernelIsClearedWithoutNewSystem() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u", speed = 0f, halfLife = 0, formula = "current * 0.9")),
            equationSystems = listOf(
                EquationSystem(
                    name = "Lenia", kind = SYSTEM_KIND_KERNEL, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    kernel = SystemKernel(preset = "lenia", radius = 3, core = "polynomial", rank = 1, beta = listOf(1.0), growth = "gaussian", mu = 0.15, sigma = 0.015),
                )
            ),
        )
        val migrated = model.migrated()
        assertEquals("", migrated.fields.single().formula)
        assertEquals(1, migrated.equationSystems.size)
        assertEquals(SYSTEM_KIND_KERNEL, migrated.equationSystems.single().kind)
        assertTrue(migrated.diagnose(English).isEmpty(), "plus d'avertissement: " + migrated.diagnose(English).joinToString { it.message })
    }

    @Test
    fun formulaSystemRejectsLaplacian() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(Field(id = 0, name = "u")),
            equationSystems = listOf(
                EquationSystem(
                    name = "Champ", kind = SYSTEM_KIND_FORMULA, method = SYSTEM_METHOD_EULER, dt = 1.0,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                    equations = listOf(SystemEquation("u", "laplacian(u)")),
                )
            )
        )
        assertTrue(model.diagnose(English).isNotEmpty(), "laplacian refuse hors EDP")
    }

    @Test
    fun gradientAndChemotaxisOperatorsAreRejectedOutsideEdp() {
        for (rate in listOf("gradx(u)", "grady(u)", "chemotaxis(u, u, 1.0, 1.0)")) {
            val model = EntityModel(
                entities = listOf(Entity(id = 0, name = "A")),
                fields = listOf(Field(id = 0, name = "u")),
                equationSystems = listOf(
                    EquationSystem(
                        name = "Champ", kind = SYSTEM_KIND_FORMULA, method = SYSTEM_METHOD_EULER, dt = 1.0,
                        target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
                        equations = listOf(SystemEquation("u", rate)),
                    )
                )
            )
            assertTrue(model.diagnose(English).isNotEmpty(), "$rate refuse hors EDP")
        }
    }

    @Test
    fun gradientOperatorsUseCentralDifferencesAndZeroNormalAtClosedWalls() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "u", speed = 0f, halfLife = 0, toric = false),
                Field(id = 1, name = "v", speed = 0f, halfLife = 0, toric = false),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Gradients", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.5,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1)),
                    equations = listOf(SystemEquation("u", "gradx(u)"), SystemEquation("v", "grady(v)")),
                    initial = mapOf("u" to "x / 10", "v" to "y / 10"),
                )
            )
        )
        val errors = model.diagnose(English)
        assertTrue(errors.isEmpty(), "modele valide: " + errors.joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 5) { -1 })
        sim.oneStep() // conditions initiales
        sim.oneStep() // un pas de gradient
        // au centre, d(x/10)/dx = 0.1 : u = 0.2 + 0.5 * 0.1 = 0.25
        assertEquals(0.25f, sim.fields[0]!![2 * 5 + 2], 1e-5f, "gradx central")
        // v = y/10 : au centre y=2, v = 0.25
        assertEquals(0.25f, sim.fields[1]!![2 * 5 + 2], 1e-5f, "grady central")
        // bord fermé : dérivée normale nulle, la valeur de bord ne bouge pas
        assertEquals(0f, sim.fields[0]!![2 * 5 + 0], 1e-6f, "bord gauche Neumann")
        assertEquals(0f, sim.fields[1]!![0 * 5 + 2], 1e-6f, "bord haut Neumann")
    }

    @Test
    fun chemotaxisMovesDensityUpTheGradientAndConservesMass() {
        val model = EntityModel(
            entities = listOf(Entity(id = 0, name = "A")),
            fields = listOf(
                Field(id = 0, name = "n", speed = 0f, halfLife = 0, toric = false),
                Field(id = 1, name = "c", speed = 0f, halfLife = 0, toric = false),
            ),
            equationSystems = listOf(
                EquationSystem(
                    name = "Chemotaxis", kind = SYSTEM_KIND_FIELD, method = SYSTEM_METHOD_EULER, dt = 0.1,
                    target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1)),
                    equations = listOf(
                        SystemEquation("n", "chemotaxis(n, c, 1.0, 1.0)"),
                        SystemEquation("c", "0")
                    ),
                    initial = mapOf("n" to "x == 2 && y == 4 ? 1 : 0", "c" to "x / 8"),
                )
            )
        )
        val errors = model.diagnose(English)
        assertTrue(errors.isEmpty(), "modele valide: " + errors.joinToString { it.message })
        val sim = Simulator(model, createSimulation(size = 9) { -1 })
        sim.oneStep() // conditions initiales
        val before = sim.fields[0]!!.copyOf()
        val beforeMass = before.sum()
        val beforeMoment = before.indices.sumOf { i -> (i % 9) * before[i].toDouble() }
        sim.oneStep()
        val after = sim.fields[0]!!
        assertEquals(beforeMass, after.sum(), 1e-4f, "le flux est conservatif à paroi fermée")
        val afterMoment = after.indices.sumOf { i -> (i % 9) * after[i].toDouble() }
        assertTrue(afterMoment > beforeMoment + 1e-4, "la densité remonte le gradient de c")
    }

}
