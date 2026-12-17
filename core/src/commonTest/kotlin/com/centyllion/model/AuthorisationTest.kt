package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Où chaque famille du langage a le droit de s'écrire : prédicat et actions d'un comportement,
 * condition et actions d'un modificateur, formule de champ. Ce test fige les quatre contextes.
 */
class AuthorisationTest {

    // --- prédicat de comportement -----------------------------------------------------------
    @Test
    fun theBehaviourPredicateAcceptsLocalAndAbsoluteReads() {
        assertNull(validatePredicateFormula("""count(0) > 2 && age(1) == 0"""))
        assertNull(validatePredicateFormula("""get("masse", reactive(1)) >= 30.0"""))
        assertNull(validatePredicateFormula("""get("masse", 1, 0) < 5.0"""))
        assertNull(validatePredicateFormula("""ageAt(3, 4) > 0 && agent(0, 0) >= 0"""))
        assertNull(validatePredicateFormula("""hasAnyOf({0, 1}) && onAgent(0, 1, 0)"""))
    }

    @Test
    fun theBehaviourPredicateRefusesStateTestsAndProductReads() {
        assertNotNull(validatePredicateFormula("IsVisible(0)"), "test d'état hors contexte")
        assertNotNull(validatePredicateFormula("""get("masse", product(1)) > 0"""), "lecture d'un produit")
    }

    // --- actions de comportement ------------------------------------------------------------
    @Test
    fun theBehaviourActionsAcceptLocalWrites() {
        assertNull(validateActionFormula("""AddProduct(0, 1, 0); Remove(0, 0, 1)"""))
        assertNull(validateActionFormula("""set("masse", product(1), get("masse", reactive(1)) / 2)"""))
        assertNull(validateActionFormula("""copy("masse", reactive(2), created(1))"""))
        assertNull(validateActionFormula("SetField(0, 0, 1, 0.5)"))
    }

    @Test
    fun theBehaviourActionsRefuseMetaActions() {
        for (formula in listOf(
            "Pause()", "RunOneStep()", "RunNStep(5)", "Rewind()", "Restart()", "Capture()",
            "AddAgent(world, 0, 10)", "AddAgent(rect, 0, 0, 10, 0, 0, 5, 5)", "EraseAgent(world, 0)", "AddAgent(line, 0, 0, 1000, 0, 0, 5, 5)",
            "Set(B, 0, ON)", "SetBoundary(F, 0, L, D, 1)", "Select()", "Paste()"
        )) {
            assertNotNull(validateActionFormula(formula), "refusée dans un comportement : $formula")
        }
    }

    // --- condition de modificateur ----------------------------------------------------------
    @Test
    fun theModifierConditionAcceptsAbsoluteReadsAndStateTests() {
        assertNull(validateModifierCondition("step % 10 == 0 && IsActive(B, 0)"))
        assertNull(validateModifierCondition("ageAt(3, 4) > 0 && count(0, 3, 4) > 2"))
        assertNull(validateModifierCondition("field(0, 3, 4) > 0.5 && GetBoundaryType(F, 0, L) == 2"))
    }

    @Test
    fun theModifierConditionRefusesReactiveReadsAndNeighbourhood() {
        assertNotNull(validateModifierCondition("""get("masse", reactive(1)) > 0"""), "pas de réactif")
        assertNotNull(validateModifierCondition("age(1) == 0"), "pas de réactif")
        assertNotNull(validateModifierCondition("hasAnyOf({0})"), "pas de voisinage")
        assertNotNull(validateModifierCondition("countEmpty() > 1"), "pas de voisinage")
    }


    @Test
    fun theBoundaryGettersRequireTheIdentifier() {
        assertNull(validateModifierCondition("GetBoundaryType(F, 0, L) == 2"))
        assertNull(validateModifierCondition("GetBoundaryValue(L, 0) > 0.5"))
        assertNotNull(validateModifierCondition("GetBoundaryType(F, L) == 2"), "identifiant absent")
        assertNotNull(validateModifierCondition("GetBoundaryValue(L) > 0.5"), "identifiant absent")
    }

    // --- actions de modificateur ------------------------------------------------------------
    @Test
    fun theModifierActionsAcceptMetaActions() {
        assertNull(validateModifierActions("Pause(); RunNStep(5)"))
        assertNull(validateModifierActions("SetBoundary(F, 0, L, D, 1)"))
        assertNull(validateModifierActions("Set(B, 0, ON); AddAgent(world, 0, 20)"))
        assertNull(validateModifierActions("AddAgent(rect, 0, 0, 10, 0, 0, 5, 5); EraseAgent(world, 1)"))
        assertNull(validateModifierActions("Select(0, 0, 5, 5); Copy(); Paste(0, 0, true); Unselect()"))
    }

    @Test
    fun theModifierActionsRefuseCellActions() {
        assertNotNull(validateModifierActions("AddProduct(0, 1, 0)"), "action de case")
        assertNotNull(validateModifierActions("Remove(0, 1, 0)"), "action de case")
        assertNotNull(validateModifierActions("""set("masse", product(1), 5)"""), "propriete sans case")
    }

    // --- formule de champ -------------------------------------------------------------------
    @Test
    fun theFieldFormulaAcceptsItsOwnFunctionsOnly() {
        assertNull(validateNumericFormula("current * 0.9 + field(0, 1, 0)"))
        assertNull(validateNumericFormula("count(0) + ageAt(0, 0)"))
        assertNotNull(validateNumericFormula("""get("masse", reactive(1))"""), "pas d'agent")
        assertNotNull(validateNumericFormula("age(1)"), "pas de réactif")
        assertNotNull(validateNumericFormula("1 + IsVisible(0)"), "test d etat")
    }

    @Test
    fun removedActionsTellWhatToWrite() {
        // Activate/Inactivate/Use/Unuse sont remplacées par Set(ObjectType, id, ON|OFF)
        for ((formula, expected) in listOf(
            "Activate(0)" to "Set(B, id, ON)",
            "Inactivate(0)" to "Set(B, id, OFF)",
            "Use(0)" to "Set(M, id, ON)",
            "Unuse(0)" to "Set(M, id, OFF)",
            "exchange(\"poids\", 1, 2)" to "copy"
        )) {
            val error = assertFailsWith<IllegalArgumentException> { formula.parseActionFormula() }
            assertTrue(
                error.message?.contains(expected) == true,
                "le message doit indiquer $expected, reçu : ${error.message}"
            )
        }
        // le remplacement est accepté, dans un modificateur
        assertNull(validateModifierActions("Set(B, 0, ON); Set(M, 0, OFF)"))
    }
}
