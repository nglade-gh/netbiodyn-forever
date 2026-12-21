package com.centyllion.model

/**
 * Modèles de départ des tutoriels sur les natures de systèmes d'équations. Les taux attendus
 * sont gardés ici en constantes pour que les tutoriels et leurs tests restent d'accord.
 */

/** EDO : oscillateur harmonique forcé, propre à chaque agent, piloté par deux valeurs externes. */
const val OSCILLATOR_POSITION_RATE = "velocity"
const val OSCILLATOR_VELOCITY_RATE = "-omega * omega * position - 0.2 * velocity + forcing * sin(2 * step)"
const val OSCILLATOR_OMEGA = "2"
const val OSCILLATOR_FORCING = "0.6"

fun oscillatorTutorialModel(): ModelAndSimulation {
    val oscillator = Grain(
        id = 0,
        name = "Oscillator",
        color = "Orange",
        movementProbability = 0.0,
        properties = listOf(
            AgentProperty("position", PropertyType.DOUBLE, "1.0"),
            AgentProperty("velocity", PropertyType.DOUBLE, "0.0"),
        ),
    )
    val model = GrainModel(
        name = "Forced oscillators",
        description = "An oscillator in each agent, forced by the global variables omega and forcing",
        grains = listOf(oscillator),
        variables = listOf(
            GlobalVariable("omega", PropertyType.DOUBLE, "1.0"),
            GlobalVariable("forcing", PropertyType.DOUBLE, "0.0"),
        ),
        equationSystems = listOf(
            EquationSystem(
                id = 0,
                name = "Oscillateur",
                kind = SYSTEM_KIND_ODE,
                method = SYSTEM_METHOD_EULER,
                dt = 0.1,
                target = EquationTarget(
                    kind = SYSTEM_TARGET_AGENT,
                    grain = 0,
                    properties = listOf("position", "velocity"),
                ),
                equations = listOf(
                    SystemEquation("position", ""),
                    SystemEquation("velocity", ""),
                ),
            )
        ),
    )
    return ModelAndSimulation(model, createSimulation("Forced oscillators", size = 60) { -1 })
}

/** EDP : Turing (Schnakenberg normalisé) sur deux champs initialisés aléatoirement partout. */
const val TURING_U_RATE = "0.5 * laplacian(U) + 0.02 - U + 25 * U * U * V"
const val TURING_V_RATE = "10 * laplacian(V) + 0.18 - 25 * U * U * V"
const val TURING_U_INITIAL = "0.2 + 0.1 * rand()"
const val TURING_V_INITIAL = "0.18 + 0.1 * rand()"
const val TURING_SIZE = 40
const val TURING_DT = 0.02

fun turingTutorialModel(): ModelAndSimulation {
    val cell = Grain(id = 0, name = "Cell", color = "Lime", movementProbability = 0.0)
    val model = GrainModel(
        name = "Turing patterns",
        description = "A two-field reaction-diffusion system (Schnakenberg) started from random noise",
        grains = listOf(cell),
        fields = listOf(
            Field(id = 0, name = "U", color = "DodgerBlue", speed = 0f, halfLife = 0),
            Field(id = 1, name = "V", color = "Crimson", speed = 0f, halfLife = 0),
        ),
        equationSystems = listOf(
            EquationSystem(
                id = 0,
                name = "Turing",
                kind = SYSTEM_KIND_FIELD,
                method = SYSTEM_METHOD_EULER,
                dt = TURING_DT,
                target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0, 1)),
                equations = listOf(
                    SystemEquation("U", ""),
                    SystemEquation("V", ""),
                ),
            )
        ),
    )
    return ModelAndSimulation(model, createSimulation("Turing patterns", size = TURING_SIZE) { -1 })
}

/** Champ : la formule d'un champ est une équation de taux ajoutée à sa diffusion et sa demi-vie. */
const val CHAMP_RATE = "0.5 + 0.5 * sin(0.2 * x + 0.1 * step) - current"

fun fieldEquationTutorialModel(): ModelAndSimulation {
    val seed = Grain(id = 0, name = "seed", color = "Lime", icon = "square-full", movementProbability = 0.0)
    val wave = Field(id = 0, name = "wave", color = "SkyBlue", speed = 0.2f, halfLife = 10)
    val system = EquationSystem(
        id = 0,
        name = "Formule du champ",
        kind = SYSTEM_KIND_FORMULA,
        target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
        equations = listOf(SystemEquation(state = "wave", rate = "")),
        dt = 1.0,
    )
    val model = GrainModel(
        name = "Moving gradient",
        description = "A field driven by a Champ equation",
        grains = listOf(seed),
        fields = listOf(wave),
        equationSystems = listOf(system),
    )
    return ModelAndSimulation(model, createSimulation("Moving gradient", size = 100) { -1 })
}
