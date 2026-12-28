package com.centyllion.model

import com.centyllion.i18n.English
import com.centyllion.expression.FloatValue
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Vérifie le modèle `NetBioDyn_Models/Dictyostelium_hybrid_v2_slug.nbd2` :
 * chargement, diagnostic, déclenchement de la phase slug par modificateur et différenciation.
 */
class DictyosteliumSlugModelTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        coerceInputValues = true
    }

    private fun modelFile(): File? = listOf(
        "../../NetBioDyn_Models/Dictyostelium_hybrid_v2_slug.nbd2",
        "../../../NetBioDyn_Models/Dictyostelium_hybrid_v2_slug.nbd2",
        System.getenv("NETBIODYN_MODELS")?.let { "$it/Dictyostelium_hybrid_v2_slug.nbd2" },
    ).filterNotNull().map { File(it) }.firstOrNull { it.isFile }

    @Test
    fun slugModelLoadsTriggersAndDifferentiates() {
        val file = modelFile() ?: return
        val project = json.decodeFromString(ModelAndSimulation.serializer(), file.readText()).migrated(English)
        val model = project.model
        val problems = model.diagnose(English, project.simulation.width, project.simulation.height)
        assertTrue(problems.none { !it.warning }, "modèle invalide: " + problems.joinToString { it.message })
        assertEquals(2, model.modifiers.size)
        assertTrue(model.variables.any { it.name == "seuilAgreg" }, "seuil d'agrégation déclaré")
        assertTrue(model.equationSystems.any { "Densite locale" in it.name }, "densité locale en EDO d'agent")
        assertTrue(model.equationSystems.any { "Destin et stade" in it.name }, "destin et stade en EDO d'agent")

        val simulator = Simulator(model, project.simulation)
        repeat(100) { simulator.oneStep() }
        val phase = (simulator.globalVariableValue("phase") as? FloatValue)?.value ?: 0f
        assertTrue(phase > 0.5f, "la phase slug doit être déclenchée après agrégation, phase=$phase")
        var differentiated = 0
        var maxDens = 0.0
        for (i in simulator.agents.indices) {
            if (simulator.agents[i] < 0) continue
            val stage = (simulator.propertyValue(i, "stage") as? PropertyValue.Real)?.value ?: 0.0
            val dens = (simulator.propertyValue(i, "dens") as? PropertyValue.Real)?.value ?: 0.0
            if (stage > 0.5) differentiated++
            if (dens > maxDens) maxDens = dens
        }
        assertTrue(differentiated > 0, "au moins une amibe doit être différenciée en phase slug")
        assertTrue(maxDens > 0.30, "la densité locale doit dépasser le seuil de différenciation")
    }
}
