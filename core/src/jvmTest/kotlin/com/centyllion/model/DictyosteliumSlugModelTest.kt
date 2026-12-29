package com.centyllion.model

import com.centyllion.i18n.English
import com.centyllion.expression.FloatValue
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Vérifie le modèle `NetBioDyn_Models/Projects/Dictyostelium_hybrid_v2_slug/Dictyostelium_hybrid_v2_slug.nbd2` : chargement, diagnostic,
 * déclenchement des phases par la seule mesure de densité (aucun temps, aucune direction imposée)
 * et différenciation auto-organisée.
 *
 * La course longue (plusieurs milliers de pas) qui valide les seuils et l'ordre de grandeur des
 * déclenchements est décrite dans `NISMA/docs/dictyostelium-slug.md` ; ce test reste court et
 * contrôle la structure et le comportement à un seuil abaissé.
 */
class DictyosteliumSlugModelTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        coerceInputValues = true
    }

    private fun modelFile(): File? = listOf(
        "../../NetBioDyn_Models/Projects/Dictyostelium_hybrid_v2_slug/Dictyostelium_hybrid_v2_slug.nbd2",
        "../../../NetBioDyn_Models/Projects/Dictyostelium_hybrid_v2_slug/Dictyostelium_hybrid_v2_slug.nbd2",
        System.getenv("NETBIODYN_MODELS")?.let { "$it/Dictyostelium_hybrid_v2_slug.nbd2" },
    ).filterNotNull().map { File(it) }.firstOrNull { it.isFile }

    private fun project(): ModelAndSimulation =
        json.decodeFromString(ModelAndSimulation.serializer(), modelFile()!!.readText()).migrated(English)

    private fun meanProperty(simulator: Simulator, name: String): Double {
        var sum = 0.0
        var count = 0
        for (i in simulator.agents.indices) {
            if (simulator.agents[i] < 0) continue
            val value = (simulator.propertyValue(i, name) as? PropertyValue.Real)?.value ?: continue
            sum += value
            count++
        }
        return if (count == 0) 0.0 else sum / count
    }

    @Test
    fun slugModelDeclaresDensityOnlyTriggers() {
        val project = project()
        val model = project.model
        val problems = model.diagnose(English, project.simulation.width, project.simulation.height)
        assertTrue(problems.none { !it.warning }, "modèle invalide: " + problems.joinToString { it.message })

        assertEquals(2, model.modifiers.size, "deux modificateurs : phase slug et culmination")
        val names = model.variables.map { it.name }
        assertEquals(listOf("phase", "seuilAgreg", "seuilCulm"), names, "aucune variable de temps ni d'axe")
        val triggers = model.modifiers.joinToString(" ") { it.formula }
        assertTrue(triggers.contains("measure(\"Agregation\", \"densite\")"), "déclenchement par la mesure de densité")
        for (forbidden in listOf("step", "dureeSlug", "slugAx", "slugStart", "culmStart", "get(\"x\"", " x ", " y "))
            assertTrue(!triggers.contains(forbidden), "aucun déclencheur $forbidden dans les modificateurs")

        assertTrue(model.equationSystems.any { "Densite locale" in it.name }, "densité locale en EDO d'agent")
        assertTrue(model.equationSystems.any { "Densite integree lente" in it.name }, "densité intégrée lente")
        assertTrue(model.equationSystems.any { "Destin et stade" in it.name }, "destin et stade en EDO d'agent")
        assertTrue(model.measures.any { it.name == "Agregation" }, "mesure de densité émergente")

        for (behaviour in model.behaviours) {
            val text = behaviour.formula ?: ""
            for (forbidden in listOf("step", "slugAx", "x >", "x <", "> x", "< x"))
                assertTrue(!text.contains(forbidden), "comportement ${behaviour.name} : pas de $forbidden")
        }
    }

    @Test
    fun aggregationAloneDoesNotTriggerBeforeTheDensityThreshold() {
        val project = project()
        val simulator = Simulator(project.model, project.simulation)
        repeat(40) { simulator.oneStep() }
        val phase = (simulator.globalVariableValue("phase") as? FloatValue)?.value ?: 0f
        assertEquals(0f, phase, "la phase slug ne doit pas être déclenchée par le temps")
        assertTrue(meanProperty(simulator, "dens") > 0.20, "l'agrégation est en cours dès les premiers pas")
        assertTrue(meanProperty(simulator, "agg") < 0.25, "la densité intégrée reste sous le seuil du modèle")
    }

    @Test
    fun slugPhaseTriggersOnDensityAndDifferentiates() {
        val project = project()
        val model = project.model
        // Seuil abaissé pour atteindre la phase slug en une course courte ; la dynamique est inchangée.
        val low = model.copy(variables = model.variables.map {
            when (it.name) {
                "seuilAgreg" -> it.copy(value = "0.17")
                "seuilCulm" -> it.copy(value = "0.99")
                else -> it
            }
        })
        val simulator = Simulator(low, project.simulation)
        repeat(80) { simulator.oneStep() }
        val phase = (simulator.globalVariableValue("phase") as? FloatValue)?.value ?: 0f
        assertTrue(phase > 0.5f, "la phase slug est déclenchée par la densité, phase=$phase")

        var prestalk = 0
        var prespore = 0
        var stalkOrSpore = 0
        var densePrestalk = 0
        var dense = 0
        for (i in simulator.agents.indices) {
            if (simulator.agents[i] < 0) continue
            val fate = (simulator.propertyValue(i, "fate") as? PropertyValue.Real)?.value ?: 0.0
            val stage = (simulator.propertyValue(i, "stage") as? PropertyValue.Real)?.value ?: 0.0
            val dens = (simulator.propertyValue(i, "dens") as? PropertyValue.Real)?.value ?: 0.0
            if (fate > 0.5 && fate < 1.5) prestalk++
            if (fate >= 1.5) prespore++
            if (stage > 2.5) stalkOrSpore++
            if (dens > 0.6) {
                dense++
                if (fate > 0.5 && fate < 1.5) densePrestalk++
            }
        }
        assertTrue(prestalk > 0, "des amibes deviennent prestalk")
        assertTrue(prespore > prestalk, "les prespores sont majoritaires dans la couronne")
        assertEquals(0, stalkOrSpore, "pas de tige ni de spores tant que la culmination n'est pas déclenchée")
        assertTrue(dense == 0 || densePrestalk * 2 >= dense, "le cœur dense est majoritairement prestalk")
    }
}
