package com.centyllion.model

import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test

/**
 * Débit du moteur, mesuré sur les modèles de la galerie — outil d'analyse, pas test de correction.
 *
 * Ne s'exécute que si la variable d'environnement `PERF_PROBE` vaut `true` : sans elle, le test
 * ne fait rien et la suite reste rapide. `PERF_STEPS` fixe le nombre de pas mesurés (200 par
 * défaut). Le temps par pas est imprimé après un échauffement, pour que le JIT ait compilé la
 * boucle chaude.
 */
class PerformanceProbe {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        coerceInputValues = true
    }

    private fun gallery(name: String): File? =
        listOf("../Gallery", "../../Gallery").map { File(it, name) }.firstOrNull { it.isFile }

    /** Un projet neuf à chaque exécution : le simulateur part de l'état enregistré. */
    private fun project(file: File): ModelAndSimulation =
        json.decodeFromString(ModelAndSimulation.serializer(), file.readText()).migrated()

    @Test
    fun testThroughput() {
        if (System.getenv("PERF_PROBE") != "true") return
        val steps = System.getenv("PERF_STEPS")?.toIntOrNull() ?: 200

        for (name in listOf("Autopulse2.nbd2", "GoL_Engine.nbd2", "GoL_Modifiers.nbd2")) {
            val file = gallery(name) ?: continue
            // échauffement : deux passes complètes, jetées
            repeat(2) {
                val warm = project(file)
                val simulator = Simulator(warm.model, warm.simulation)
                repeat(20) { simulator.oneStep() }
            }

            val measured = project(file)
            val simulator = Simulator(measured.model, measured.simulation)
            val start = System.nanoTime()
            repeat(steps) { simulator.oneStep() }
            val millis = (System.nanoTime() - start) / 1_000_000.0
            val cells = measured.simulation.dataSize
            val agents = simulator.agents.count { it >= 0 }
            println(
                "PERF %-20s %7.1f ms | %7.2f ms/pas | %7.1f pas/s | %d cellules | %d agents | %d comportements".format(
                    name, millis, millis / steps, steps * 1000.0 / millis, cells, agents,
                    measured.model.behaviours.size
                )
            )
            // empreinte de l'état atteint : deux exécutions doivent la donner identique
            val fieldPrints = (0 until measured.model.fields.size).joinToString(",") { slot ->
                val values = simulator.fields[slot] ?: FloatArray(0)
                "%.6f".format(values.sum())
            }
            println(
                "PERF-FP %-20s agents=%d fields=[%s]".format(
                    name, simulator.agents.contentHashCode(), fieldPrints
                )
            )
        }
    }
}
