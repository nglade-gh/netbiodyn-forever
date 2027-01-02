package com.centyllion.model

import com.centyllion.i18n.English
import com.centyllion.i18n.French
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FieldBoundsProxyTest {

    private fun baseModel(field: Field) = EntityModel(
        entities = listOf(Entity(id = 0, name = "A")),
        fields = listOf(field),
    )

    @Test
    fun newFieldDefaultsAndLegacyFieldDefaults() {
        val new = EntityModel().newField()
        assertEquals(0f, new.speed)
        assertEquals(0, new.halfLife)
        assertEquals(FieldRange.SYMMETRIC, new.range)
        assertEquals(FieldSignConstraint.NONE, new.sign)

        val legacy = Field(id = 0, name = "old")
        assertEquals(FieldRange.UNIT, legacy.range)
        assertEquals(FieldSignConstraint.NONE, legacy.sign)
        assertEquals(0.8f, legacy.speed)
        assertEquals(10, legacy.halfLife)
    }

    @Test
    fun rangesAndSignConstraintsProjectValues() {
        val unit = Field(id = 0, name = "u")
        assertEquals(minField, unit.project(-2f))
        assertEquals(1f, unit.project(4f))

        val symmetric = Field(id = 0, name = "s", range = FieldRange.SYMMETRIC)
        assertEquals(-1f, symmetric.project(-4f))
        assertEquals(1f, symmetric.project(4f))
        assertEquals(-0.25f, symmetric.project(-0.25f))

        val free = Field(id = 0, name = "f", range = FieldRange.FREE)
        assertEquals(-42f, free.project(-42f))
        assertEquals(42f, free.project(42f))

        val positive = Field(
            id = 0, name = "p", range = FieldRange.SYMMETRIC,
            sign = FieldSignConstraint.POSITIVE
        )
        assertEquals(1e-9f, positive.project(0f, epsilon = 1e-9f))
        assertEquals(0f, positive.copy(sign = FieldSignConstraint.NON_NEGATIVE).project(-0.5f))

        val negative = Field(
            id = 0, name = "n", range = FieldRange.SYMMETRIC,
            sign = FieldSignConstraint.NEGATIVE
        )
        assertEquals(-1e-9f, negative.project(0f, epsilon = 1e-9f))
        assertEquals(0f, negative.copy(sign = FieldSignConstraint.NON_POSITIVE).project(0.4f))

        val strictPositive = Field(
            id = 0, name = "q", range = FieldRange.SYMMETRIC,
            sign = FieldSignConstraint.POSITIVE
        )
        assertTrue(strictPositive.allows(0.5f))
        assertFalse(strictPositive.allows(0f))
    }

    @Test
    fun negativeDirichletIsDiagnosedOnlyWhenDomainForbidsIt() {
        val walls = FieldWalls()
            .withState(0, FieldWallState.DIRICHLET).withValue(0, -0.5f)
        val symmetric = Field(id = 0, name = "s", range = FieldRange.SYMMETRIC, walls = walls)
        val unit = Field(id = 0, name = "u", walls = walls)

        val symmetricProblems = mutableListOf<Problem>()
        symmetric.diagnose(baseModel(symmetric), English, symmetricProblems)
        assertTrue(symmetricProblems.isEmpty())
        val unitProblems = mutableListOf<Problem>()
        unit.diagnose(baseModel(unit), English, unitProblems)
        assertTrue(unitProblems.any { it.message.contains("Dirichlet") })
    }

    @Test
    fun generatedFieldSystemIsExactAndNamedByLocale() {
        val legacyField = Field(
            id = 0, name = "u", speed = 0.4f, halfLife = 5,
            range = FieldRange.SYMMETRIC
        )
        val oldField = legacyField.copy(speed = 0.1f, halfLife = 2)
        val legacyModel = baseModel(legacyField)
        val generatedModel = baseModel(oldField).updateField(oldField, legacyField)

        val generated = generatedModel.generatedFieldSystemFor(0)
        assertNotNull(generated)
        assertEquals(SYSTEM_KIND_FIELD, generated.kind)
        assertEquals(FieldProxySystem(0), generated.fieldProxy)
        assertEquals(1.0, generated.dt)
        assertEquals(1, generated.substeps)
        assertTrue(generated.name.startsWith("[From"))
        assertTrue(generated.name.endsWith("Diffusion and half-life"))
        assertTrue(generatedModel.diagnose(English).isEmpty(), generatedModel.diagnose(English).joinToString { it.message })

        val french = baseModel(oldField).updateField(oldField, legacyField, French)
        assertTrue(french.generatedFieldSystemFor(0)!!.name.startsWith("[De"))
        assertTrue(french.generatedFieldSystemFor(0)!!.name.endsWith("Diffusion et demi-vie"))

        val legacySim = Simulator(legacyModel, createSimulation(size = 5) { -1 })
        val generatedSim = Simulator(generatedModel, createSimulation(size = 5) { -1 })
        for (index in 0 until 25) {
            val value = if (index == 12) 0.8f else if (index == 7) -0.3f else 0.05f
            legacySim.setInitialField(0, index, value)
            generatedSim.setInitialField(0, index, value)
        }
        repeat(4) {
            legacySim.oneStep()
            generatedSim.oneStep()
        }
        assertTrue(
            legacySim.fields[0]!!.contentEquals(generatedSim.fields[0]!!) ||
                legacySim.fields[0]!!.indices.all {
                    kotlin.math.abs(legacySim.fields[0]!![it] - generatedSim.fields[0]!![it]) < 1e-5f
                },
            "le système engendré reproduit exactement la diffusion et la demi-vie historiques"
        )
    }

    @Test
    fun nonStandardFieldKeepsLegacyDiffusionAndSystemLifecycle() {
        val directions = setOf(Direction.Right, Direction.Left)
        val old = Field(id = 0, name = "u", speed = 0f, halfLife = 0, allowedDirection = directions)
        val changed = old.copy(speed = 0.4f, halfLife = 5)
        val nonStandard = baseModel(old).updateField(old, changed)
        assertNull(nonStandard.generatedFieldSystemFor(0))

        val standardOld = Field(id = 0, name = "u", speed = 0f, halfLife = 0)
        val standardNew = standardOld.copy(speed = 0.4f, halfLife = 5)
        val withSystem = baseModel(standardOld).updateField(standardOld, standardNew)
        val system = withSystem.generatedFieldSystemFor(0)!!
        val dropped = withSystem.dropEquationSystem(system)
        assertNull(dropped.generatedFieldSystemFor(0))
        assertEquals(0f, dropped.fields[0].speed)
        assertEquals(0, dropped.fields[0].halfLife)

        val edited = system.copy(name = system.name.withoutFieldProxyMarker() + " custom")
        val detached = withSystem.updateEquationSystem(system, edited)
        assertNull(detached.generatedFieldSystemFor(0))
        assertEquals(0f, detached.fields[0].speed)
        assertEquals(0, detached.fields[0].halfLife)
        assertEquals(null, detached.equationSystems.single().fieldProxy)
    }

    @Test
    fun repeatedFieldEditsKeepPhysicsAndLinkedSystem() {
        val initial = Field(id = 0, name = "u", speed = 0f, halfLife = 0)
        val step1 = baseModel(initial).updateField(initial, initial.copy(speed = 0.4f))
        val afterSpeed = step1.fields[0]
        assertEquals(0.4f, afterSpeed.speed)
        assertNotNull(step1.generatedFieldSystemFor(0))

        val step2 = step1.updateField(afterSpeed, afterSpeed.copy(halfLife = 5))
        val afterHalfLife = step2.fields[0]
        assertEquals(0.4f, afterHalfLife.speed)
        assertEquals(5, afterHalfLife.halfLife)
        assertNotNull(step2.generatedFieldSystemFor(0))
        assertEquals(FieldProxySystem(0), step2.generatedFieldSystemFor(0)!!.fieldProxy)
    }

    @Test
    fun addingUserFieldSystemDetachesFieldProxy() {
        val old = Field(id = 0, name = "u", speed = 0f, halfLife = 0)
        val new = old.copy(speed = 0.4f, halfLife = 5)
        val withProxy = baseModel(old).updateField(old, new)
        assertNotNull(withProxy.generatedFieldSystemFor(0))

        val user = EquationSystem(
            name = "Custom", kind = SYSTEM_KIND_FIELD,
            target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
            equations = listOf(SystemEquation("u", "0.1 * laplacian(u)")),
        )
        val detached = ModelAndSimulation(withProxy, createSimulation(size = 5) { -1 }).addEquationSystem(user)
        assertNull(detached.model.generatedFieldSystemFor(0))
        assertEquals(0f, detached.model.fields[0].speed)
        assertEquals(0, detached.model.fields[0].halfLife)
        assertEquals(listOf("Custom"), detached.model.equationSystems.map { it.name })
    }
}
