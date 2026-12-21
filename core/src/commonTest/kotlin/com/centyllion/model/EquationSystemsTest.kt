package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class EquationSystemsTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }

    private fun agentModel(system: EquationSystem, equation: String = "-v"): GrainModel = GrainModel(
        grains = listOf(
            Grain(
                id = 0, name = "A",
                properties = listOf(AgentProperty(name = "v", type = PropertyType.DOUBLE, default = "1"))
            )
        ),
        equationSystems = listOf(system.copy(equations = listOf(SystemEquation("v", equation))))
    )

    private fun agentSystem(): EquationSystem = EquationSystem(
        name = "Decay", kind = SYSTEM_KIND_ODE, method = SYSTEM_METHOD_EULER, dt = 0.5,
        target = EquationTarget(kind = SYSTEM_TARGET_AGENT, grain = 0, properties = listOf("v")),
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
        val model = GrainModel(
            grains = listOf(Grain(id = 0, name = "A")),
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
        val model = GrainModel(
            grains = listOf(Grain(id = 0, name = "A")),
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
    fun kernelSystemsStayBounded() {
        val model = GrainModel(
            grains = listOf(Grain(id = 0, name = "A")),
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
        val model = GrainModel(
            grains = listOf(
                Grain(id = 3, name = "A"),
                Grain(id = 7, name = "B"),
            )
        )
        val system = model.newEquationSystem("Système")
        assertEquals(SYSTEM_TARGET_AGENT, system.target.kind)
        assertEquals(3, system.target.grain)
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
        val encoded = json.encodeToString(GrainModel.serializer(), model)
        val decoded = json.decodeFromString(GrainModel.serializer(), encoded)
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
}
