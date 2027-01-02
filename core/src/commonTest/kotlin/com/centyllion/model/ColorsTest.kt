package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** New agents and fields get a vivid, never repeated colour (as long as possible). */
class ColorsTest {

    @Test
    fun testAvailableColorUsesVividPaletteWithoutRepetition() {
        val used = mutableListOf<String>()

        repeat(vividColorNames.size) {
            val color = availableColor(used)
            assertTrue(color in vividColorNames, "'$color' must come from the vivid palette")
            assertTrue(color !in used, "'$color' is already used")
            assertTrue(color in colorNames.keys, "'$color' must be a known colour name")
            used += color
        }
    }

    @Test
    fun testAvailableColorFallsBackWhenPaletteIsExhausted() {
        val used = vividColorNames.toMutableList()
        val color = availableColor(used)
        assertTrue(color in colorNames.keys, "'$color' must be a known colour name")
        assertTrue(color !in used, "'$color' must not be reused")
    }

    @Test
    fun testNewEntityAndFieldGetVividDistinctColors() {
        val model = EntityModel()
        val entity1 = model.newEntity("Grain")
        val entity2 = model.copy(entities = listOf(entity1)).newEntity("Grain")
        val field = model.copy(entities = listOf(entity1, entity2)).newField("Field")

        assertTrue(entity1.color in vividColorNames, "grain colour must be vivid: ${entity1.color}")
        assertTrue(entity2.color in vividColorNames, "grain colour must be vivid: ${entity2.color}")
        assertTrue(field.color in vividColorNames, "field colour must be vivid: ${field.color}")
        assertEquals(3, setOf(entity1.color, entity2.color, field.color).size, "colours must differ")
    }
}
