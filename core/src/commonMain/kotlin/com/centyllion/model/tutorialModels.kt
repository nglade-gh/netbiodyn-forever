package com.centyllion.model

/**
 * Modèles de départ des tutoriels sur les natures de systèmes d'équations. Les taux attendus
 * sont gardés ici en constantes pour que les tutoriels et leurs tests restent d'accord.
 */

/** EDO : oscillateur mitotique de Goldbeter (1991) dans chaque cellule. */
const val GOLDBETER_CYCLIN_RATE =
    "0.025 - 0.25 * protease * cyclin / (0.02 + cyclin) - 0.01 * cyclin"
const val GOLDBETER_CDK_RATE =
    "(3 * cyclin / (0.5 + cyclin)) * (1 - cdk) / (0.005 + 1 - cdk) - 1.5 * cdk / (0.005 + cdk)"
const val GOLDBETER_PROTEASE_RATE =
    "cdk * (1 - protease) / (0.005 + 1 - protease) - 0.5 * protease / (0.005 + protease)"
const val OSCILLATOR_DT = 0.005
const val OSCILLATOR_SUBSTEPS = 50
const val OSCILLATOR_SIZE = 25

/** Conditions initiales par cellule, calculées depuis sa position (x, y). */
const val GOLDBETER_INIT_CYCLIN = "0.05 + 0.25 * x / 24"
const val GOLDBETER_INIT_CDK = "0.05 + 0.4 * y / 24"
const val GOLDBETER_INIT_PROTEASE = "0.02 + 0.2 * (x + y) / 48"

/** Contact entre deux cellules : chacune échange 15 % de ses trois variables avec sa voisine. */
const val GOLDBETER_CONTACT_CYCLIN =
    "0.85 * get(\"cyclin\", reactive(1)) + 0.15 * get(\"cyclin\", reactive(2))"
const val GOLDBETER_CONTACT_CDK =
    "0.85 * get(\"cdk\", reactive(1)) + 0.15 * get(\"cdk\", reactive(2))"
const val GOLDBETER_CONTACT_PROTEASE =
    "0.85 * get(\"protease\", reactive(1)) + 0.15 * get(\"protease\", reactive(2))"

/** Seuil de cdk qui déclenche la division ; la fille reçoit la moitié de la cycline. */
const val GOLDBETER_DIVISION_THRESHOLD = "0.5"
const val GOLDBETER_DIVISION_RESET = "0.01"

fun oscillatorTutorialModel(): ModelAndSimulation {
    val cell = Entity(
        id = 0,
        name = "Cell",
        color = "Orange",
        movementProbability = 0.0,
        allowedDirection = Direction.entries.toSet(),
        properties = listOf(
            AgentProperty("cyclin", PropertyType.DOUBLE, "0.1"),
            AgentProperty("cdk", PropertyType.DOUBLE, "0.1"),
            AgentProperty("protease", PropertyType.DOUBLE, "0.05"),
        ),
    )
    val init = Behaviour(
        id = 0,
        name = "Initialisation",
        mainReactiveId = 0,
        mainProductId = 0,
        formula = "step == 1",
        actions = "set(\"cyclin\", product(1), $GOLDBETER_INIT_CYCLIN)\n" +
            "set(\"cdk\", product(1), $GOLDBETER_INIT_CDK)\n" +
            "set(\"protease\", product(1), $GOLDBETER_INIT_PROTEASE)",
    )
    val collision = Behaviour(
        id = 1,
        name = "Collision",
        mainReactiveId = 0,
        mainProductId = 0,
        // Une seule cellule de la paire (parité de la case) déclenche l'échange, et modifie les
        // deux produits : cela évite que les deux comportements de la paire se neutralisent.
        formula = "(x + y) % 2 == 0",
        reaction = listOf(Reaction(reactiveId = 0, productId = 0, allowedDirection = Direction.default)),
        actions = "set(\"cyclin\", product(1), $GOLDBETER_CONTACT_CYCLIN)\n" +
            "set(\"cyclin\", product(2), 0.85 * get(\"cyclin\", reactive(2)) + 0.15 * get(\"cyclin\", reactive(1)))\n" +
            "set(\"cdk\", product(1), $GOLDBETER_CONTACT_CDK)\n" +
            "set(\"cdk\", product(2), 0.85 * get(\"cdk\", reactive(2)) + 0.15 * get(\"cdk\", reactive(1)))\n" +
            "set(\"protease\", product(1), $GOLDBETER_CONTACT_PROTEASE)\n" +
            "set(\"protease\", product(2), 0.85 * get(\"protease\", reactive(2)) + 0.15 * get(\"protease\", reactive(1)))",
    )
    val division = Behaviour(
        id = 2,
        name = "Division",
        mainReactiveId = 0,
        mainProductId = 0,
        formula = "get(\"cdk\", reactive(1)) > $GOLDBETER_DIVISION_THRESHOLD && countEmpty() > 0",
        actions = "AddProduct(0, 1)\n" +
            "set(\"cyclin\", created(1), get(\"cyclin\", reactive(1)) / 2)\n" +
            "set(\"cyclin\", product(1), get(\"cyclin\", reactive(1)) / 2)\n" +
            "set(\"cdk\", created(1), $GOLDBETER_DIVISION_RESET)\n" +
            "set(\"cdk\", product(1), $GOLDBETER_DIVISION_RESET)\n" +
            "set(\"protease\", created(1), $GOLDBETER_DIVISION_RESET)\n" +
            "set(\"protease\", product(1), $GOLDBETER_DIVISION_RESET)",
    )
    val model = EntityModel(
        name = "Goldbeter cell rhythms",
        description = "A population of cells with the same mitotic oscillator and different initial phases; contact mixes their state",
        entities = listOf(cell),
        behaviours = listOf(init, collision, division),
        equationSystems = listOf(
            EquationSystem(
                id = 0,
                name = "Rythme de Goldbeter",
                kind = SYSTEM_KIND_ODE,
                method = SYSTEM_METHOD_EULER,
                dt = OSCILLATOR_DT,
                substeps = OSCILLATOR_SUBSTEPS,
                target = EquationTarget(
                    kind = SYSTEM_TARGET_AGENT,
                    entity = 0,
                    properties = listOf("cyclin", "cdk", "protease"),
                ),
                equations = listOf(
                    SystemEquation("cyclin", ""),
                    SystemEquation("cdk", ""),
                    SystemEquation("protease", ""),
                ),
            )
        ),
    )
    return ModelAndSimulation(model, createSimulation("Goldbeter cell rhythms", size = OSCILLATOR_SIZE) { -1 })
}

/** EDP : Turing (Schnakenberg normalisé) sur deux champs initialisés aléatoirement partout. */
const val TURING_U_RATE = "0.5 * laplacian(U) + 0.02 - U + 25 * U * U * V"
const val TURING_V_RATE = "10 * laplacian(V) + 0.18 - 25 * U * U * V"
const val TURING_U_INITIAL = "0.2 + 0.1 * rand()"
const val TURING_V_INITIAL = "0.18 + 0.1 * rand()"
const val TURING_SIZE = 40
const val TURING_DT = 0.02

fun turingTutorialModel(): ModelAndSimulation {
    val cell = Entity(id = 0, name = "Cell", color = "Lime", movementProbability = 0.0)
    val model = EntityModel(
        name = "Turing patterns",
        description = "A two-field reaction-diffusion system (Schnakenberg) started from random noise",
        entities = listOf(cell),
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
    val seed = Entity(id = 0, name = "seed", color = "Lime", icon = "square-full", movementProbability = 0.0)
    val wave = Field(id = 0, name = "wave", color = "SkyBlue", speed = 0.2f, halfLife = 10)
    val system = EquationSystem(
        id = 0,
        name = "Formule du champ",
        kind = SYSTEM_KIND_FORMULA,
        target = EquationTarget(kind = SYSTEM_TARGET_FIELD, fields = listOf(0)),
        equations = listOf(SystemEquation(state = "wave", rate = "")),
        dt = 1.0,
    )
    val model = EntityModel(
        name = "Moving gradient",
        description = "A field driven by a Champ equation",
        entities = listOf(seed),
        fields = listOf(wave),
        equationSystems = listOf(system),
    )
    return ModelAndSimulation(model, createSimulation("Moving gradient", size = 100) { -1 })
}
