package com.centyllion.model

import com.centyllion.i18n.English
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Vérifie que le modèle NISMA `NetBioDyn_Models/Projects/Turing_spots/Turing_spots.nbd2` lit ses variables globales dans l'EDP. */
class TuringSpotsModelTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        coerceInputValues = true
    }

    private fun modelFile(): File? = listOf(
        "../../NetBioDyn_Models/Projects/Turing_spots/Turing_spots.nbd2",
        "../../../NetBioDyn_Models/Projects/Turing_spots/Turing_spots.nbd2",
        System.getenv("NETBIODYN_MODELS")?.let { "$it/Turing_spots.nbd2" },
    ).filterNotNull().map { File(it) }.firstOrNull { it.isFile }

    @Test
    fun turingSpotsModelUsesGlobalDiffusionVariables() {
        val file = modelFile() ?: return
        val project = json.decodeFromString(ModelAndSimulation.serializer(), file.readText()).migrated()
        val model = project.model
        assertTrue(model.diagnose(English).isEmpty(), "modele valide: " + model.diagnose(English).joinToString { it.message })
        val variables = model.variables.associate { it.name to it.value }
        assertEquals("0.5", variables["Du"])
        assertEquals("10", variables["Dv"])
        val simulator = Simulator(model, project.simulation)
        repeat(3) { simulator.oneStep() }
        val u = simulator.fields[0]!!
        val v = simulator.fields[1]!!
        assertTrue(u.all { it.isFinite() && it in minField..1f }, "U reste borne et fini")
        assertTrue(v.all { it.isFinite() && it in minField..1f }, "V reste borne et fini")
        assertTrue(u.toSet().size > 2 && v.toSet().size > 2, "les champs ont bien evolue")
    }
}
