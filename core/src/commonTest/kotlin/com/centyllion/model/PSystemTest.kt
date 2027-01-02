package com.centyllion.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * P-system à objets **chaîne** : une membrane (un entity), un mot, quatre règles de réécriture.
 *
 * Le mot est le compteur en binaire, `pos` le curseur (de droite à gauche), `etat` le témoin de
 * fin d'incrément. Les quatre règles sont mutuellement exclusives, si bien que l'incrément est
 * déterministe : une retenue, une bascule, un débordement, puis la remise du curseur.
 *
 * C'est `NetBioDyn_Models/Projects/P_System_binaire/P_System_binaire.nbd2`, écrit ici pour que la sémantique soit vérifiée
 * pas à pas.
 */
class PSystemTest {

    private fun counter() = Entity(
        id = 0,
        name = "Compteur",
        movementProbability = 0.0,
        properties = listOf(
            AgentProperty("mot", PropertyType.STRING, "0"),
            AgentProperty("pos", PropertyType.POSITIVE_DOUBLE, "1"),
            AgentProperty("etat", PropertyType.UINT, "0"),
        ),
    )

    private fun rule(name: String, formula: String, actions: String) = Behaviour(
        name = name, mainReactiveId = 0, mainProductId = 0,
        formula = formula, actions = actions,
    )

    private fun model() = EntityModel(
        name = "P-system",
        entities = listOf(counter()),
        behaviours = listOf(
            rule(
                "retenue",
                """get("etat") == 0 && get("pos") >= 1 && get("mot")[get("pos")] == "1"""",
                """set("mot", 0, 0, subStr(get("mot"), 1, get("pos") - 1) + "0" + subStr(get("mot"), get("pos") + 1)); set("pos", 0, 0, get("pos") - 1)""",
            ),
            rule(
                "bascule",
                """get("etat") == 0 && get("pos") >= 1 && get("mot")[get("pos")] == "0"""",
                """set("mot", 0, 0, subStr(get("mot"), 1, get("pos") - 1) + "1" + subStr(get("mot"), get("pos") + 1)); set("etat", 0, 0, 1)""",
            ),
            rule(
                "débordement",
                """get("etat") == 0 && get("pos") < 1""",
                """set("mot", 0, 0, "1" + get("mot")); set("etat", 0, 0, 1)""",
            ),
            rule(
                "recommencer",
                """get("etat") == 1""",
                """set("etat", 0, 0, 0); set("pos", 0, 0, length(get("mot")))""",
            ),
        ),
    )

    /** La validation de l'éditeur ne doit rien signaler : c'est elle qui affiche le message rouge. */
    @Test
    fun theRulesPassTheValidation() {
        val model = model()
        model.behaviours.forEach { behaviour ->
            val problems = mutableListOf<Problem>()
            behaviour.diagnose(model, com.centyllion.i18n.English, problems)
            assertEquals(emptyList(), problems.map { it.message }, "règle « ${behaviour.name} » refusée")
        }
    }

    /**
     * Un incrément se termine quand `etat` passe à 1 : les valeurs relevées à ce moment-là sont
     * les nombres successifs, en binaire. Les mots intermédiaires ne sont pas des résultats.
     */
    @Test
    fun theMembraneCountsInBinary() {
        val simulation = createSimulation(size = 10) { if (it == 55) 0 else -1 }
        val simulator = Simulator(model(), simulation)
        // valeurs de départ, celles que l'application écrit au chargement du modèle
        simulator.setPropertyValue(55, "mot", PropertyValue.Text("0"))
        simulator.setPropertyValue(55, "pos", PropertyValue.Real(1.0))
        simulator.setPropertyValue(55, "etat", PropertyValue.Integer(0))
        val results = mutableListOf<String>()
        repeat(24) {
            simulator.oneStep()
            val state = (simulator.propertyValue(55, "etat") as? PropertyValue.Integer)?.value
            val word = (simulator.propertyValue(55, "mot") as? PropertyValue.Text)?.value ?: "?"
            if (state == 1) results.add(word)
        }
        assertEquals(
            listOf("1", "10", "11", "100", "101", "110", "111", "1000"),
            results.distinct().take(8),
            "les fins increment doivent etre 1, 10, 11, 100 : " + results
        )
    }
}
