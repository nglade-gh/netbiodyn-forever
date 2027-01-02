package com.centyllion.model

import com.centyllion.expression.ExprType
import com.centyllion.expression.Expression
import com.centyllion.expression.constantNumberOrNull
import com.centyllion.expression.inferType
import com.centyllion.expression.parseExpression

/** Kind of model element an activation meta-action or state test targets. */
enum class ActivationTarget(val code: String, val numericCode: Int) {
    /** A behaviour: `B`. */
    Behaviour("B", 0),

    /** A simulation modifier: `M`. */
    Modifier("M", 1),

    /**
     * A field: `F`. An inactive field is frozen: it is no longer updated — no production, no
     * diffusion, no decay — and keeps the values it had when it was inactivated.
     */
    Field("F", 2),

    /**
     * A measure: `S`. Turning it off stops its sampling; its mask stays editable, so a running
     * simulation can draw the mask of a measure that does not sample yet (MESURES.md §20).
     */
    Sensor("S", 3),

    /**
     * A geometry: `G`. Turning it off returns its cells to the domain (GEOMETRY.md §1).
     */
    Geometry("G", 4),

    /**
     * Un export de données : `X`. L'éteindre arrête l'échantillonnage de ses lignes sans effacer
     * celles déjà collectées.
     */
    Export("X", 5);

    companion object {
        /** Target written in a formula (`B`, `M`, `F`, `S` or `G`), or null when the code is unknown. */
        fun fromCode(code: String): ActivationTarget? = entries.firstOrNull { it.code == code }

        /** Target read from the numeric type argument of [IsActive] (`B` = 0, `M` = 1, `F` = 2). */
        fun fromNumeric(code: Int): ActivationTarget? = entries.firstOrNull { it.numericCode == code }
    }
}

/**
 * Imperative action executed by a behaviour when it is applied.
 *
 * Arguments are numeric expressions evaluated at execution time; the variables
 * `step`, `x`, `y` (position of the behaviour cell) are available, as well as
 * the mathematical functions and the `field(id, dx, dy)` model function.
 */
/** Référence à une propriété d'agent : par son nom (`"poids"`) ou par son identifiant (`1`). */
sealed class PropertyRef {
    data class Named(val name: String) : PropertyRef()
    data class Identified(val id: Int) : PropertyRef()
}

/** Adresse d'un agent dans une opération de propriété. */
sealed class PropertyAddress {
    /** Réactif 1 = agent principal, 2 à N+1 = voisins des réactions (comme `age(n)`). */
    data class Reactive(val index: Int) : PropertyAddress()
    /** Produit 1 = produit principal, 2 à M+1 = produits des lignes de réaction. */
    data class Product(val index: Int) : PropertyAddress()
    /** Agent créé par les `Add` de cette application, dans l'ordre d'exécution. */
    data class Created(val index: Int) : PropertyAddress()
    /** Case au décalage (dx, dy), -1, 0 ou 1, comme `age(dx, dy)` ; (0, 0) incluse. */
    data class Offset(val dx: Int, val dy: Int) : PropertyAddress()
}

/**
 * Famille d'éléments dont on change une paroi : `A` un agent (entity), `B` un comportement,
 * `F` un champ.
 */
enum class BoundaryKind(val code: String) {
    Agent("A"), Behaviour("B"), Field("F");

    companion object {
        fun fromCode(code: String): BoundaryKind? = entries.firstOrNull { it.code == code }
    }
}

/** Paroi visée : `L` gauche, `R` droite, `U` haut, `D` bas. */
enum class BoundarySide(val code: String, val index: Int) {
    Left("L", 0), Right("R", 1), Up("U", 2), Down("D", 3);

    companion object {
        fun fromCode(code: String): BoundarySide? = entries.firstOrNull { it.code == code }
        fun fromIndex(index: Int): BoundarySide? = entries.firstOrNull { it.index == index }
    }
}

/** État d'une paroi : `N` fermée (Neumann), `T` torique, `D` à valeur imposée (champs). */
enum class BoundaryMode(val code: String, val numericCode: Int) {
    Neumann("N", 0), Toric("T", 1), Dirichlet("D", 2);

    companion object {
        fun fromCode(code: String): BoundaryMode? = entries.firstOrNull { it.code == code }
        fun fromNumeric(code: Int): BoundaryMode? = entries.firstOrNull { it.numericCode == code }
    }
}

sealed class Action {

    /**
     * Opération sur une propriété d'agent : `copy`, `transfer`, `exchange`, `add`, `sub` (deux
     * adresses) et `set` (une adresse et une valeur).
     *
     * Les adresses sont désignées soit par un réactif, soit par un décalage dans le voisinage ;
     * la propriété par son nom (`"poids"`) ou par son identifiant (`0` = age, 1 à n).
     */
    data class Property(
        val operation: PropertyOperation,
        val property: PropertyRef,
        val from: PropertyAddress,
        val to: PropertyAddress
    ) : Action()

    /** `set(propriété, adresse, valeur)` : écrit une valeur sur une case. */
    data class PropertySet(
        val property: PropertyRef,
        val address: PropertyAddress,
        val value: Expression
    ) : Action()

    /**
     * `set(P, nom, valeur)` : écrit une variable globale. Autorisée dans les actions d'un
     * comportement comme dans les méta-actions d'un modificateur.
     */
    data class SetVariable(val name: String, val value: Expression) : Action()
    /** Adds an agent of type `entity` at offset (dx, dy) from the behaviour cell (empty target only). */
    data class Add(val entity: Expression, val dx: Expression, val dy: Expression) : Action()

    /** `AddProduct(entity, N)` : ajoute jusqu'à N agents dans le voisinage de la case. */
    data class AddNearby(val entity: Expression, val count: Expression) : Action()

    /** Removes the agent of type `entity` at offset (dx, dy) from the behaviour cell. */
    data class Remove(val entity: Expression, val dx: Expression, val dy: Expression) : Action()

    /** Moves the agent of type `entity` from offset (dx1, dy1) to offset (dx2, dy2) of the behaviour cell. */
    data class Move(
        val entity: Expression,
        val dx1: Expression, val dy1: Expression,
        val dx2: Expression, val dy2: Expression
    ) : Action()

    /** Sets the value of field `field` at offset (dx, dy) to `value` (clamped to [0, 1]). */
    data class SetField(val field: Expression, val dx: Expression, val dy: Expression, val value: Expression) : Action()

    /** Adds `delta` to the value of field `field` at offset (dx, dy) (result clamped to [0, 1]). */
    data class AddField(val field: Expression, val dx: Expression, val dy: Expression, val delta: Expression) : Action()

    /** Sets the value of field `field` at offset (dx, dy) to 0. */
    data class ClearField(val field: Expression, val dx: Expression, val dy: Expression) : Action()

    /**
     * Méta-action de peinture d'un champ : `SetField(forme, champ, ...)`, `AddField(forme, ...)`
     * ou `EraseField(forme, ...)`.
     *
     * `field` est nul quand la cible est `All` (tous les champs). Les coordonnées portent la
     * géométrie selon `shape` : point `(x1, y1)` et `size`, ligne `(x1, y1)-(x2, y2)` et
     * `size`, rectangle `(x1, y1)-(x2, y2)` et `fill`, cercle de centre `(x1, y1)` et de rayon
     * `x2` avec `fill`, monde (grille entière) avec `fill`. `hardness` et `force` sont dans
     * `[0, 1]`. L'exclusion désigne aucun agent (`excludeAll = false`, `excludeEntity = null`),
     * tous les agents (`excludeAll = true`) ou un type d'agent.
     */
    data class FieldPaint(
        val mode: FieldPaintMode,
        val shape: FieldPaintShape,
        val field: Expression?,
        val x1: Expression,
        val y1: Expression,
        val x2: Expression,
        val y2: Expression,
        val force: Expression,
        val hardness: Expression,
        val size: Expression,
        val fill: Boolean,
        val excludeAll: Boolean,
        val excludeEntity: Expression?
    ) : Action()

    /**
     * Remplissage 4-connexe d'un champ depuis `(x, y)` : `FillField(champ, x, y, ...)`.
     * Les agents exclus sont des murs, comme dans l'outil de remplissage de la vue.
     */
    data class FieldFill(
        val field: Expression?,
        val x: Expression,
        val y: Expression,
        val force: Expression,
        val add: Boolean,
        val excludeAll: Boolean,
        val excludeEntity: Expression?
    ) : Action()

    // --- meta-actions: they act on the simulation itself, not on the current cell ---

    /**
     * Pauses the simulation at the end of the current step, for good (the run loop stops).
     *
     * A modifier that pauses the simulation leaves a WARNING line in the journal of the view:
     * the run can be resumed only by the reader, with the Run button or step by step.
     */
    object Pause : Action()

    /**
     * Pauses the simulation for `seconds` of **real** time, then resumes it by itself.
     *
     * The loop stays alive but executes no step during the pause, so the sequence of states does
     * not depend on the clock: this is a comfort pause for a demonstration, not a model clock.
     * The duration is a number strictly greater than 0, written as a literal or an expression
     * (`2.5`, `step / 10`…); a value <= 0 is ignored at run time, like `RunNStep(N)` ignores
     * `N <= 0`. `Pause()` without argument remains the indefinite pause, lifted only by the
     * reader.
     */
    data class TimedPause(val seconds: Expression) : Action()

    /** Runs exactly one more step, then pauses the simulation. */
    object RunOneStep : Action()

    /**
     * Runs `count` more steps, then pauses the simulation. A count below 1 is ignored.
     * The argument is a number: it is rounded to the nearest integer when the action runs.
     */
    data class RunNStep(val count: Expression) : Action()

    /** Rewinds the simulation to its initial state, without restarting the run. */
    object Rewind : Action()

    /** Rewinds the simulation to its initial state, then restarts the run. */
    object Restart : Action()

    /**
     * Change une paroi de la simulation : `SetBoundary(A|B|F, [id,] L|R|U|D, N|T|D[, valeur])`.
     *
     * - **A** (agent), **B** (comportement), **F** (champ) : la famille d'éléments visée ;
     * - un identifiant facultatif : sans lui, la paroi change pour **tous** les éléments de la
     *   famille, avec lui pour ce seul élément ;
     * - **L / R / U / D** : paroi gauche, droite, haut, bas ;
     * - **N / T / D** : paroi fermée (Neumann), torique, ou à valeur imposée (Dirichlet,
     *   réservée aux champs — la valeur suit, entre 0 et 1).
     *
     * Le changement est **propre à la simulation** : il ne modifie pas le modèle affiché dans
     * l'éditeur et disparaît au rembobinage, comme l'activation d'un comportement.
     */
    data class SetBoundary(
        val kind: BoundaryKind,
        val target: Expression?,
        val side: BoundarySide,
        val mode: BoundaryMode,
        val value: Expression?
    ) : Action()

    /** `SetBoundary(G, id, champ, Mode[, valeur])` : l'état d'un champ sur une géométrie. */
    data class SetGeometryBoundary(
        val geometry: Expression,
        val field: Expression,
        val mode: BoundaryFieldMode,
        val value: Expression?
    ) : Action()

    /**
     * Takes a JPEG capture of the simulation view at the current step.
     *
     * The core knows nothing of the canvas, so the action only counts the request
     * ([Simulator.captureRequestCount]); the view reads the counter after the step, encodes the
     * simulation canvas and writes the picture in the working folder (or downloads it) under the
     * name `model__step.jpg`. Like the other meta-actions it runs once per step, after the
     * behaviours, so the image is the complete frame of the step that asked for it.
     */
    object Capture : Action()

    /**
     * Demande l'écriture du CSV de l'export [export] (par son identifiant) avec l'historique
     * collecté jusqu'à ce pas. Comme `Capture()`, le noyau ne écrit pas le fichier : il empile la
     * demande que la vue traite à la fin du pas (dossier de travail ou téléchargement).
     */
    data class WriteExport(val export: Expression) : Action()

    /** `AddAgent(world, [id,] entity, N[, fill])` : ajoute jusqu'à N agents dans le monde. */
    data class AddMany(
        val entity: Expression, val count: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `AddAgent(rect, id, entity, N, x1, y1, x2, y2[, fill])`. */
    data class AddRect(
        val entity: Expression, val count: Expression,
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `AddAgent(circle, id, entity, N, x, y, radius[, fill])`. */
    data class AddCircle(
        val entity: Expression, val count: Expression,
        val x: Expression, val y: Expression, val radius: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(rect, id, x1, y1, x2, y2[, fill])` : tous les types. */
    data class EraseRectAll(
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(circle, id, x, y, radius[, fill])` : tous les types. */
    data class EraseCircleAll(
        val x: Expression, val y: Expression, val radius: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(rect, id, entity, x1, y1, x2, y2[, fill])` : un seul type. */
    data class EraseRect(
        val entity: Expression, val x1: Expression, val y1: Expression,
        val x2: Expression, val y2: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(circle, id, entity, x, y, radius[, fill])` : un seul type. */
    data class EraseCircle(
        val entity: Expression, val x: Expression, val y: Expression, val radius: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(world, [id,] entity[, fill])` : efface un type dans le monde. */
    data class EraseEntity(
        val entity: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    data class SetActivation(
        val target: ActivationTarget,
        val targetId: Expression,
        val on: Boolean
    ) : Action()

    /** `AddAgent(point, id, entity, x, y)` : ajoute un agent sur la case absolue. */
    data class AddPoint(
        val entity: Expression, val x: Expression, val y: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `AddAgent(line, id, entity, N, x1, y1, x2, y2)` : N agents tirés sur la ligne. */
    data class DrawLine(
        val entity: Expression, val count: Expression,
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(line, id, x1, y1, x2, y2)` : tous les types. */
    data class EraseLineAll(
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(line, id, entity, x1, y1, x2, y2)` : un seul type. */
    data class EraseLine(
        val entity: Expression, val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(point, id, x, y)` : tous les types. */
    data class ErasePointAll(
        val x: Expression, val y: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseAgent(point, id, entity, x, y)` : un seul type. */
    data class ErasePoint(
        val entity: Expression, val x: Expression, val y: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** A grid command (selection, clipboard, visibility). */
    data class Grid(val call: GridCommandCall) : Action()

    /** Colle le presse-papiers en agents du type donné : `AsAgent(entity, Paste(x, y, overwrite))`. */
    data class AsAgent(val entity: Expression, val actions: List<Action>) : Action()

    /** `AddSensor(rect, id, sensor, N, x1, y1, x2, y2[, fill])`. */
    data class SensorAddRect(
        val sensor: Expression, val count: Expression,
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `AddSensor(circle, id, sensor, N, x, y, radius[, fill])`. */
    data class SensorAddCircle(
        val sensor: Expression, val count: Expression,
        val x: Expression, val y: Expression, val radius: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `AddSensor(line, id, sensor, N, x1, y1, x2, y2)` : N cases tirées sur la ligne. */
    data class SensorDrawLine(
        val sensor: Expression, val count: Expression,
        val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `AddSensor(point, id, sensor, x, y)`. */
    data class SensorAddPoint(
        val sensor: Expression, val x: Expression, val y: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `AddSensor(world, [id,] sensor, N[, fill])`. */
    data class SensorAddWorld(
        val sensor: Expression, val count: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseSensor(line, id, [sensor,] x1, y1, x2, y2)`. */
    data class SensorEraseLine(
        val sensor: Expression?, val x1: Expression, val y1: Expression, val x2: Expression, val y2: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseSensor(point, id, [sensor,] x, y)`. */
    data class SensorErasePoint(
        val sensor: Expression?, val x: Expression, val y: Expression,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseSensor(rect, id, [sensor,] x1, y1, x2, y2[, fill])`. */
    data class SensorEraseRect(
        val sensor: Expression?, val x1: Expression, val y1: Expression,
        val x2: Expression, val y2: Expression, val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseSensor(circle, id, [sensor,] x, y, radius[, fill])`. */
    data class SensorEraseCircle(
        val sensor: Expression?, val x: Expression, val y: Expression, val radius: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** `EraseSensor(world, [id,] sensor[, fill])` : vide le masque d'une mesure. */
    data class SensorErase(
        val sensor: Expression,
        val fill: Boolean = true,
        val worldId: Expression? = null
    ) : Action()

    /** Commande de grille en portée capteur (SelectSensor, CopySensor, ...). */
    data class SensorGrid(val call: GridCommandCall) : Action()

    /** `PasteSensor(sensor, x, y, overwrite)` ; `flush` pour `PasteAndFlushSensor`. */
    data class SensorPaste(
        val sensor: Expression, val x: Expression, val y: Expression, val overwrite: Boolean,
        val flush: Boolean = false
    ) : Action()
}

/** True for the actions that act on the simulation as a whole rather than on one cell. */
fun isMetaAction(action: Action): Boolean = when (action) {
    Action.Pause, is Action.TimedPause, Action.RunOneStep, is Action.RunNStep, Action.Rewind, Action.Restart,
    Action.Capture, is Action.WriteExport,
    is Action.AddMany, is Action.AddRect, is Action.AddCircle,
    is Action.EraseRectAll, is Action.EraseCircleAll, is Action.EraseRect, is Action.EraseCircle,
    is Action.EraseEntity, is Action.SetActivation, is Action.AddPoint,
    is Action.DrawLine, is Action.EraseLineAll, is Action.EraseLine,
    is Action.ErasePointAll, is Action.ErasePoint, is Action.Grid, is Action.SetBoundary,
    is Action.AsAgent, is Action.SensorAddRect, is Action.SensorAddCircle,
    is Action.SensorAddPoint, is Action.SensorAddWorld,
    is Action.SensorDrawLine, is Action.SensorEraseRect, is Action.SensorEraseCircle,
    is Action.SensorEraseLine, is Action.SensorErasePoint,
    is Action.SensorErase, is Action.SensorGrid, is Action.SensorPaste,
    is Action.SetGeometryBoundary, is Action.FieldPaint, is Action.FieldFill -> true
    else -> false
}

/**
 * Names kept for the models already recorded, mapped to the current spelling.
 *
 * Two kinds of names live here, both obsolete but both accepted, because an old `.nbd2` must
 * keep loading and running exactly as before:
 *
 * - `pause()`, the only meta-function written in lower case (every other one starts with a
 *   capital letter, and so does every other function of a formula): write `Pause()`;
 * - `AddDisc` and `EraseDisc`, the former names of the disc shapes: the rectangle is called
 *   `AddRect`/`EraseRect` and a round shape is a **circle** everywhere else in the
 *   application, so the shapes are `AddCircle`/`EraseCircle`. The old names are only
 *   spellings of the new ones, with the same arguments and the same meaning.
 *
 * The help of the meta-actions shows the current names and says the others are obsolete.
 */
val deprecatedActionNames: Map<String, String> = mapOf(
    "pause" to "Pause"
)

/**
 * Anciens noms des commandes de forme, retirés du langage : chaque modèle a été porté vers
 * AddAgent / EraseAgent / AddSensor / EraseSensor. Le message dit quoi écrire désormais.
 */
private val removedShapeActions: Map<String, String> = mapOf(
    "AddRect" to "AddAgent(rect, ...)",
    "AddCircle" to "AddAgent(circle, ...)",
    "DrawLine" to "AddAgent(line, ...)",
    "AddDisc" to "AddAgent(circle, ...)",
    "EraseRect" to "EraseAgent(rect, ...)",
    "EraseCircle" to "EraseAgent(circle, ...)",
    "EraseDisc" to "EraseAgent(circle, ...)",
    "Erase" to "EraseAgent(world, agent)",
    "Within" to "the explicit sensor commands (SelectSensor, CopySensor, PasteSensor, ...)"
)

/** Accepted arities of each action: some names are overloaded (relative or global). */
/**
 * Actions retirées du langage, avec ce qu'il faut écrire à la place : un ancien modèle reçoit une
 * erreur qui indique la réécriture, au lieu d'un « unknown action » muet.
 */
private val removedActions = mapOf(
    "Activate" to "Set(B, id, ON)",
    "Inactivate" to "Set(B, id, OFF)",
    "Use" to "Set(M, id, ON)",
    "Unuse" to "Set(M, id, OFF)",
    "exchange" to """copy("poids", reactive(2), product(1)) or transfer("poids", reactive(2), product(1))""",
    "Add" to "AddProduct(agent, dx, dy) / AddProduct(agent, N) in a behaviour, or AddAgent(...) in a modifier",
)

private val actionArities = mapOf(
    "AddProduct" to intArrayOf(2, 3),
    "Remove" to intArrayOf(3),
    "Move" to intArrayOf(5),
    "SetField" to intArrayOf(4),
    "AddField" to intArrayOf(4),
    "ClearField" to intArrayOf(3),
    "Pause" to intArrayOf(0, 1),
    "RunOneStep" to intArrayOf(0),
    "RunNStep" to intArrayOf(1),
    "Rewind" to intArrayOf(0),
    "Restart" to intArrayOf(0),
    "Capture" to intArrayOf(0),
    "WriteExport" to intArrayOf(1),
    "SetBoundary" to intArrayOf(3, 4, 5),
    "Set" to intArrayOf(3),
)

private const val availableActions =
    "AddProduct, Remove, Move, SetField, AddField, ClearField, Pause, RunOneStep, RunNStep, Rewind, Restart, Capture, WriteExport, " +
        "AddAgent(r|c|l|p|w, ...), EraseAgent(r|c|l|p|w, ...), AddSensor(...), EraseSensor(...), " +
        "SetField(shape, field, ...), AddField(shape, field, ...), EraseField(shape, field, ...), FillField(field, x, y, ...), " +
        "set(P, nom, valeur), Set(B|M|F|S|G|X, id, ON|OFF), SetBoundary(A|B|F, [id,] L|R|U|D, N|T|D[, valeur]) " +
        "(obsolete spelling still accepted: pause)"

/** Grid commands of the meta-actions: they are parsed by [parseGridCommandCall]. */
private const val availableGridCommands =
    "Show, Hide, DisplayProperty, DisplayMask, DisplayGeometry, DisplayRender, Select, Cut, Copy, " +
        "EraseSelection, Paste, FlushSelection, Unselect, PasteAndFlush, Rotate, FlipX, FlipY, " +
        "AllowToricSelection, AllowOverwriting"

// [\s\S] plutôt que « (?s) » : le drapeau inline n'existe pas dans RegExp JavaScript avec
// le drapeau u, et le bundle lève alors une SyntaxError au chargement
private val actionCallPattern = Regex("""^(\w+)\s*\(([\s\S]*)\)$""")

/**
 * `Add(0, 1, 0) Remove(1, 0, 0)`: a call closed at depth 0, then a name with no separator.
 * The scan is depth-aware, so a `)` followed by a letter inside the arguments of a single call
 * (`Add(0, 1, max(2, 3))`) is not mistaken for a second command.
 */
private fun hasGluedCalls(text: String): Boolean {
    var depth = 0
    for (i in text.indices) when (text[i]) {
        '(' -> depth += 1
        ')' -> {
            depth -= 1
            if (depth == 0) {
                var j = i + 1
                while (j < text.length && text[j].isWhitespace()) j += 1
                if (j < text.length && (text[j].isLetter() || text[j] == '_')) return true
            }
        }
    }
    return false
}

/**
 * Parses an actions formula: a comma separated list of action calls, e.g.
 * `Add(0, 1, 0), Remove(1, 0, 0), Move(0, 0, 0, 1, 0)`.
 *
 * The grid commands of the meta-actions (`Select(0, 0, 2, 2), Copy()`) are accepted too and
 * returned as [Action.Grid], at their position in the list: the order of the formula is the
 * order the view applies them.
 *
 * The four shape actions (`AddRect`, `AddCircle`, `EraseRect`, `EraseCircle`) accept an
 * optional trailing `fill` flag, written as the literal `true` (the solid shape, and the
 * default when the flag is omitted) or `false` (the outline only):
 * `AddRect(0, 10, 2, 2, 8, 8, false)`, `EraseCircle(5, 20, 20, 3, false)`. The obsolete
 * spellings `AddDisc`/`EraseDisc` are read as `AddCircle`/`EraseCircle` (see
 * [deprecatedActionNames]).
 *
 * Throws [IllegalArgumentException] with a descriptive message when the formula is invalid.
 */
/** Opérations sur une propriété d'agent, écrites comme des actions. */
val propertyActionNames: Set<String> = setOf("copy", "transfer", "add", "sub", "set")

private val propertyNameRegex = Regex("[A-Za-z_][A-Za-z0-9_]*")

/**
 * Référence de propriété : `"poids"` (guillemets) ou `1` (identifiant). Un nom sans guillemets
 * est accepté — c'est la forme des documents — mais les guillemets sont la forme sûre, parce
 * qu'un nom nu peut ressembler à une variable.
 */
private fun parsePropertyRef(text: String): PropertyRef {
    val trimmed = text.trim()
    if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
        return PropertyRef.Named(trimmed.substring(1, trimmed.length - 1))
    }
    trimmed.toIntOrNull()?.let { return PropertyRef.Identified(it) }
    if (propertyNameRegex.matches(trimmed)) return PropertyRef.Named(trimmed)
    throw IllegalArgumentException(
        "Expected a property name (\"poids\" or poids) or its identifier (1), got '$trimmed'"
    )
}

private fun wholeNumber(name: String, label: String, text: String): Int =
    text.trim().toIntOrNull() ?: throw IllegalArgumentException(
        "$name: $label must be a whole number, got '${text.trim()}'"
    )

private fun offsetArgument(name: String, label: String, text: String): Int {
    val value = wholeNumber(name, label, text)
    if (value !in -1..1) throw IllegalArgumentException(
        "$name: the offset $label must be -1, 0 or 1, got $value"
    )
    return value
}

private fun reactiveArgument(name: String, label: String, text: String): Int {
    val value = wholeNumber(name, label, text)
    if (value < 1) throw IllegalArgumentException(
        "$name: $label is a reactive, numbered from 1 (1 = main agent), got $value"
    )
    return value
}

/** Rôle d'une adresse : ce qu'une opération a le droit de viser. */
private enum class AddressRole { READ, WRITE }

/**
 * Lit une adresse : `reactive(2)`, `product(1)`, `created(3)`, un entier nu (un réactif) ou rien
 * (rend null, ce n'est pas une adresse : deux décalages).
 */
private fun parseAddressText(name: String, label: String, text: String, role: AddressRole): PropertyAddress? {
    val trimmed = text.trim()
    val call = Regex("""^(reactive|product|created|r|p|c)\s*\(\s*(\d+)\s*\)$""").find(trimmed)
    if (call != null) {
        // formes courtes : r(n) = reactive(n), p(n) = product(n), c(n) = created(n)
        val kind = when (val written = call.groupValues[1]) {
            "r" -> "reactive"
            "p" -> "product"
            "c" -> "created"
            else -> written
        }
        val index = call.groupValues[2].toInt()
        if (index < 1) throw IllegalArgumentException(
            "$name: $label uses $kind, numbered from 1, got $index"
        )
        return when (kind) {
            "reactive" -> {
                if (role == AddressRole.WRITE) throw IllegalArgumentException(
                    "$name: a reactive is read-only — write on a product: product(1) or created(1) " +
                        "instead of reactive($index)"
                )
                PropertyAddress.Reactive(index)
            }
            "product" -> {
                if (role == AddressRole.READ) throw IllegalArgumentException(
                    "$name: a product is write-only — read a reactive instead: " +
                        "get(\"poids\", reactive(2))"
                )
                PropertyAddress.Product(index)
            }
            else -> {
                if (role == AddressRole.READ) throw IllegalArgumentException(
                    "$name: an agent created by Add is write-only — read a reactive instead"
                )
                PropertyAddress.Created(index)
            }
        }
    }
    val bare = trimmed.toIntOrNull() ?: return null
    // un entier nu reste un réactif, comme dans tous les fichiers déjà enregistrés
    if (role == AddressRole.WRITE) throw IllegalArgumentException(
        "$name: $label is a reactive ($bare) and a reactive is read-only — write on a product: " +
            "product(1), or created(1) for an agent added by Add"
    )
    return PropertyAddress.Reactive(reactiveArgument(name, label, trimmed))
}

/**
 * Les opérations de propriété, en forme déclarative :
 *
 * - `get("masse", reactive(2))` ou `get("masse", dx, dy)` : lecture, réactifs seulement ;
 * - `set("masse", product(1), 5)` ou `set("masse", dx, dy, 5)` : écriture sur un produit ;
 * - `copy("masse", reactive(2), product(1))` (et `transfer`, `add`, `sub`) : du réactif au produit ;
 * - la même chose en quatre décalages : `copy("masse", 1, 0, 0, 1)`.
 *
 * `exchange` n'existe plus : la valeur va toujours du réactif vers le produit.
 */
fun parsePropertyAction(name: String, argsText: String): Action {
    val parts = if (argsText.isBlank()) emptyList() else splitTopLevelArguments(argsText)
    if (parts.isEmpty()) throw IllegalArgumentException(
        "$name expects a property first: \"poids\" or its identifier"
    )
    // set(P, nom, valeur) : variable globale, même forme que set("poids", address, valeur)
    if (name == "set" && parts.first().trim() == "P") {
        if (parts.size != 3) throw IllegalArgumentException(
            "set(P, nom, valeur) expects a variable name and a value, got ${parts.size} arguments"
        )
        val rawName = parts[1].trim()
        val variableName = if (rawName.length >= 2 && rawName.startsWith('"') && rawName.endsWith('"'))
            rawName.substring(1, rawName.length - 1)
        else rawName
        if (!propertyNameRegex.matches(variableName)) throw IllegalArgumentException(
            "set(P, nom, valeur): the variable name '$variableName' is invalid (a letter or _ first, then letters, digits or _)"
        )
        val value = parts[2].parseExpression()
        value.inferType()
        return Action.SetVariable(variableName, value)
    }
    val property = parsePropertyRef(parts.first())
    val rest = parts.drop(1)

    if (name == "set") {
        // set(propriété, adresse, valeur) ou set(propriété, dx, dy, valeur)
        if (rest.size != 2 && rest.size != 3) throw IllegalArgumentException(
            "set expects a property, then an address and a value (set(\"poids\", product(1), 5)) " +
                "or two offsets and a value (set(\"poids\", 1, 0, 5)), got ${parts.size} arguments"
        )
        val address = if (rest.size == 2) {
            parseAddressText(name, "the address", rest[0], AddressRole.WRITE)
                ?: throw IllegalArgumentException(
                    "$name: \"${rest[0].trim()}\" is neither an address (product(1), created(1)) " +
                        "nor the first of two offsets"
                )
        } else PropertyAddress.Offset(offsetArgument(name, "dx", rest[0]), offsetArgument(name, "dy", rest[1]))
        val value = rest.last().parseExpression()
        value.inferType()
        return Action.PropertySet(property, address, value)
    }

    val operation = when (name) {
        "copy" -> PropertyOperation.COPY
        "transfer" -> PropertyOperation.TRANSFER
        "add" -> PropertyOperation.ADD
        "sub" -> PropertyOperation.SUB
        else -> throw IllegalArgumentException("$name is not a property operation")
    }
    if (rest.size != 2 && rest.size != 4) throw IllegalArgumentException(
        "$name expects a property, a reactive and a product " +
            "($name(\"poids\", reactive(2), product(1))) or a property and four offsets " +
            "($name(\"poids\", 1, 0, 0, 1)), got ${parts.size} arguments"
    )
    val from: PropertyAddress
    val to: PropertyAddress
    if (rest.size == 2) {
        from = parseAddressText(name, "the source reactive", rest[0], AddressRole.READ)
            ?: throw IllegalArgumentException(
                "$name: the source must be a reactive — reactive(2) or a bare number 2"
            )
        to = parseAddressText(name, "the destination product", rest[1], AddressRole.WRITE)
            ?: throw IllegalArgumentException(
                "$name: the destination must be a product — product(1), or created(1) for an " +
                    "agent added by Add"
            )
    } else {
        from = PropertyAddress.Offset(offsetArgument(name, "dx1", rest[0]), offsetArgument(name, "dy1", rest[1]))
        to = PropertyAddress.Offset(offsetArgument(name, "dx2", rest[2]), offsetArgument(name, "dy2", rest[3]))
    }
    return Action.Property(operation, property, from, to)
}

fun String.parseActionFormula(allowMeta: Boolean = true): List<Action> {
    val trimmed = trim()
    if (trimmed.isEmpty()) return emptyList()

    return splitTopLevelActions(trimmed).map { part ->
        // two calls glued on one line: the call pattern is greedy, so it would swallow both and
        // report an arity error. The rule is named first, because that is the mistake.
        if (hasGluedCalls(part)) throw IllegalArgumentException(
            "Two commands without a separator in '$part': write one command per line, " +
                "or « ; » between two commands on the same line"
        )
        val match = actionCallPattern.find(part)
            ?: throw IllegalArgumentException(
                "Expected a list of actions like AddProduct(0, 1, 0), Remove(1, 0, 0) — got '$part'"
            )
        val writtenName = match.groupValues[1]
        // obsolete spellings (pause, AddDisc, EraseDisc) are mapped to the current name before
        // any lookup, so that an old formula parses exactly like the new one
        val name = deprecatedActionNames[writtenName] ?: writtenName
        val argsText = match.groupValues[2].trim()
        // a state test is a condition, not an action: say it instead of "unknown action"
        if (name in stateTestFunctions) {
            throw IllegalArgumentException(misplacedStateTest(name, "an action formula"))
        }
        removedShapeActions[writtenName]?.let { replacement ->
            throw IllegalArgumentException("$writtenName no longer exists: write $replacement instead")
        }
        // AsAgent(type, Paste(…)) convertit le presse-papiers en agents
        if (name == "AsAgent") return@map parseAsAgent(argsText, allowMeta)
        if (name == "AddAgent" || name == "EraseAgent") return@map parseAgentShapeAction(name, argsText, allowMeta)
        if (name == "AddSensor" || name == "EraseSensor") return@map parseSensorShapeAction(name, argsText, allowMeta)
        if (name in sensorCommandNames) return@map parseSensorCommand(name, argsText, allowMeta)
        // SetField/AddField exist in two forms: cell action `SetField(id, dx, dy, valeur)` in a
        // behaviour, and field meta-action `SetField(shape, field, ...)` in a modifier. The
        // shape word as first argument tells the two apart; EraseField and FillField are only
        // meta-actions.
        if (name == "FillField") return@map parseFieldFillAction(argsText, allowMeta)
        if (name == "SetField" || name == "AddField" || name == "EraseField") {
            val first = if (argsText.isEmpty()) "" else splitTopLevelArguments(argsText).firstOrNull()?.trim().orEmpty()
            val shapeFirst = runCatching { shapeWord(name, first) }.isSuccess
            if (name == "EraseField" || shapeFirst) {
                return@map parseFieldPaintAction(name, argsText, allowMeta)
            }
        }
        val gridCall = parseGridCommandCall(name, argsText)
        if (gridCall != null) {
            if (!allowMeta) {
                throw IllegalArgumentException(
                    "$name is a meta-action: it belongs to a simulation modifier, not to a behaviour"
                )
            }
            return@map Action.Grid(gridCall)
        }
        // The name is close to the class that carries Erase(id), and to EraseRect/EraseRectAll:
        // both intents exist, so the refusal names both forms instead of "Unknown action".
        if (name == "EraseAll") {
            throw IllegalArgumentException(
                "EraseAll does not exist: EraseAgent(world, 0, agent) erases every agent of that type in the whole " +
                    "environment, EraseAgent(rect, 0, x1, y1, x2, y2) erases every agent of a zone"
            )
        }
        // opérations sur une propriété d'agent : copy, exchange, transfer, add, sub, set
        if (name in propertyActionNames) {
            return@map parsePropertyAction(name, argsText)
        }
        // get rend une valeur : il s'écrit dans une formule, pas comme une action
        if (name == "get") {
            throw IllegalArgumentException(
                "get returns a value: write it inside a formula, for example " +
                    "set(\"poids\", 1, get(\"poids\", 2) + 1)"
            )
        }
        val arities = actionArities[name]
            ?: removedActions[name]?.let { replacement ->
                throw IllegalArgumentException("$name no longer exists: write $replacement instead")
            }
            ?: throw IllegalArgumentException(
                "Unknown action '$name' (available: $availableActions; grid commands: $availableGridCommands)"
            )
        var argTexts = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)
        // Set(B|M|F, id, ON|OFF): the type and the switch are codes, not expressions; only the
        // identifier is evaluated. The type comes first, then the id, then the switch.
        if (name == "Set") {
            if (argTexts.size != 3) throw IllegalArgumentException(
                "Set expects 3 arguments — a type (B, M, F, S, G or X), an identifier and ON or OFF — got ${argTexts.size}"
            )
            val code = argTexts[0].trim()
            val target = ActivationTarget.fromCode(code) ?: throw IllegalArgumentException(
                "Set expects a type among B (behaviour), M (modifier), F (field), S (sensor), G (geometry), X (export), got '$code'"
            )
            val switch = argTexts[2].trim()
            if (!switch.equals("ON", true) && !switch.equals("OFF", true)) throw IllegalArgumentException(
                "Set expects ON or OFF as its third argument, got '$switch'"
            )
            val idExpression = try {
                argTexts[1].parseExpression()
            } catch (e: Exception) {
                throw IllegalArgumentException("Invalid argument '${argTexts[1]}' in Set: ${e.message}")
            }
            if (idExpression.inferType() != ExprType.Number) {
                throw IllegalArgumentException("Argument '${argTexts[1]}' of Set must be a number")
            }
            idExpression.stateTestName()?.let {
                throw IllegalArgumentException(misplacedStateTest(it, "an action formula"))
            }
            if (!allowMeta) {
                throw IllegalArgumentException(
                    "Set is a meta-action: it belongs to a simulation modifier, not to a behaviour"
                )
            }
            return@map Action.SetActivation(target, idExpression, switch.equals("ON", true))
        }
        // SetBoundary(A|B|F, [id,] L|R|U|D, N|T|D[, valeur]) : le type, la paroi et le mode sont
        // des codes, comme dans Set ; seuls l'identifiant facultatif et la valeur sont évalués.
        if (name == "SetBoundary") {
            // géométrie : SetBoundary(G, id, champ, Mode[, valeur])
            if (argTexts.isNotEmpty() && argTexts[0].trim() == "G") {
                if (argTexts.size !in 4..5) throw IllegalArgumentException(
                    "SetBoundary(G, ...) attend 4 ou 5 arguments — géométrie, champ, mode (N, T ou D) [, valeur] — reçu ${argTexts.size}"
                )
                if (!allowMeta) throw IllegalArgumentException(
                    "SetBoundary is a meta-action: it belongs to a simulation modifier, not to a behaviour"
                )
                val geometry = numberExpression("SetBoundary", argTexts[1])
                val field = numberExpression("SetBoundary", argTexts[2])
                val mode = when (argTexts[3].trim().uppercase()) {
                    "N" -> BoundaryFieldMode.NEUMANN
                    "T" -> BoundaryFieldMode.TRANSPARENT
                    "D" -> BoundaryFieldMode.DIRICHLET
                    else -> throw IllegalArgumentException(
                        "SetBoundary(G, ...) attend N, T ou D comme mode, reçu '${argTexts[3].trim()}'"
                    )
                }
                val value = if (argTexts.size == 5) numberExpression("SetBoundary", argTexts[4]) else null
                return@map Action.SetGeometryBoundary(geometry, field, mode, value)
            }
            if (argTexts.size !in 3..5) throw IllegalArgumentException(
                "SetBoundary attend 3 à 5 arguments — type (A, B ou F), [identifiant,] paroi " +
                        "(L, R, U ou D), mode (N, T ou D) [, valeur] — reçu ${argTexts.size}"
            )
            val kind = BoundaryKind.fromCode(argTexts[0].trim()) ?: throw IllegalArgumentException(
                "SetBoundary attend un type parmi A (agent), B (comportement), F (champ) ; reçu '${argTexts[0].trim()}'"
            )
            var index = 1
            var target: Expression? = null
            // sans identifiant, la paroi change pour tous les éléments de la famille
            if (BoundarySide.fromCode(argTexts[1].trim()) == null) {
                val text = argTexts[1]
                val expression = try {
                    text.parseExpression()
                } catch (e: Exception) {
                    throw IllegalArgumentException("Invalid argument '$text' in SetBoundary: ${e.message}")
                }
                expression.stateTestName()?.let {
                    throw IllegalArgumentException(misplacedStateTest(it, "an action formula"))
                }
                target = expression
                index = 2
            }
            if (index + 1 >= argTexts.size) throw IllegalArgumentException(
                "SetBoundary attend une paroi puis un mode : SetBoundary(${kind.code}, L, N)"
            )
            val side = BoundarySide.fromCode(argTexts[index].trim()) ?: throw IllegalArgumentException(
                "SetBoundary attend une paroi parmi L (gauche), R (droite), U (haut), D (bas) ; reçu '${argTexts[index].trim()}'"
            )
            val mode = BoundaryMode.fromCode(argTexts[index + 1].trim()) ?: throw IllegalArgumentException(
                "SetBoundary attend un mode parmi N (fermée), T (torique), D (Dirichlet) ; reçu '${argTexts[index + 1].trim()}'"
            )
            var value: Expression? = null
            argTexts.getOrNull(index + 2)?.let { text ->
                val expression = try {
                    text.parseExpression()
                } catch (e: Exception) {
                    throw IllegalArgumentException("Invalid argument '$text' in SetBoundary: ${e.message}")
                }
                if (expression.inferType() != ExprType.Number) {
                    throw IllegalArgumentException("Argument '$text' of SetBoundary must be a number")
                }
                expression.stateTestName()?.let {
                    throw IllegalArgumentException(misplacedStateTest(it, "an action formula"))
                }
                value = expression
            }
            if (mode == BoundaryMode.Dirichlet && kind != BoundaryKind.Field) throw IllegalArgumentException(
                "SetBoundary: the Dirichlet wall (D) only exists for fields — an agent or a behaviour " +
                        "has open or closed walls"
            )
            if (value != null && mode != BoundaryMode.Dirichlet) throw IllegalArgumentException(
                "SetBoundary: a value only makes sense with a Dirichlet wall (D)"
            )
            if (!allowMeta) throw IllegalArgumentException(
                "SetBoundary is a meta-action: it belongs to a simulation modifier, not to a behaviour"
            )
            return@map Action.SetBoundary(kind, target, side, mode, value)
        }
        val args = argTexts.map { arg ->
            val expr = try {
                arg.parseExpression()
            } catch (e: Exception) {
                throw IllegalArgumentException("Invalid argument '$arg' in $name: ${e.message}")
            }
            // a state test read the simulation state: refused inside an action argument too
            expr.stateTestName()?.let {
                throw IllegalArgumentException(misplacedStateTest(it, "an action formula"))
            }
            if (name == "Pause") {
                // Pause(t): t is a duration in seconds, strictly positive; Pause() stays the
                // indefinite pause. A duration that depends on the state is checked at run time.
                if (expr.inferType() != ExprType.Number) {
                    throw IllegalArgumentException(
                        "Pause expects a duration in seconds greater than 0 (a number, for instance " +
                            "Pause(2.5)), got '$arg'"
                    )
                }
                val constant = expr.constantNumberOrNull()
                if (constant != null && constant <= 0.0) {
                    throw IllegalArgumentException(
                        "Pause expects a duration in seconds greater than 0, got '$arg'"
                    )
                }
            } else if (expr.inferType() != ExprType.Number) {
                throw IllegalArgumentException("Argument '$arg' of $name must be a number")
            }
            expr
        }
        if (args.size !in arities) {
            throw IllegalArgumentException(
                "$name expects ${arities.joinToString(" or ")} arguments, got ${args.size}"
            )
        }
        val parsed = when (name) {
            "AddProduct" -> if (args.size == 2) Action.AddNearby(args[0], args[1])
            else Action.Add(args[0], args[1], args[2])
            "Remove" -> Action.Remove(args[0], args[1], args[2])
            "Move" -> Action.Move(args[0], args[1], args[2], args[3], args[4])
            "SetField" -> Action.SetField(args[0], args[1], args[2], args[3])
            "AddField" -> Action.AddField(args[0], args[1], args[2], args[3])
            "ClearField" -> Action.ClearField(args[0], args[1], args[2])
            "Pause" -> if (args.isEmpty()) Action.Pause else Action.TimedPause(args[0])
            "RunOneStep" -> Action.RunOneStep
            "RunNStep" -> Action.RunNStep(args[0])
            "Rewind" -> Action.Rewind
            "Restart" -> Action.Restart
            "Capture" -> Action.Capture
            "WriteExport" -> Action.WriteExport(args[0])
            else -> error("unknown action $name: it should have been refused by the arity table")
        }
        if (!allowMeta && isMetaAction(parsed)) {
            throw IllegalArgumentException(
                "$name is a meta-action: it belongs to a simulation modifier, not to a behaviour"
            )
        }
        parsed
    }
}

/** Une expression numérique d'argument, avec les contrôles communs (nombre, pas de test d'état). */
private fun numberExpression(owner: String, text: String): Expression {
    val expr = try {
        text.trim().parseExpression()
    } catch (e: Exception) {
        throw IllegalArgumentException("Invalid argument '$text' in $owner: ${e.message}")
    }
    if (expr.inferType() != ExprType.Number) {
        throw IllegalArgumentException("Argument '$text' of $owner must be a number")
    }
    expr.stateTestName()?.let { throw IllegalArgumentException(misplacedStateTest(it, "an action formula")) }
    return expr
}

/** `AsAgent(entity, Paste(x, y, overwrite))` : le presse-papiers collé en agents du type donné. */
private fun parseAsAgent(argsText: String, allowMeta: Boolean): Action.AsAgent {
    if (!allowMeta) throw IllegalArgumentException(
        "AsAgent is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    val args = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)
    if (args.size != 2) throw IllegalArgumentException(
        "AsAgent expects two arguments — an agent type and Paste(x, y, overwrite): " +
            "AsAgent(1, Paste(50, 50, true)) — got ${args.size}"
    )
    val entity = numberExpression("AsAgent", args[0])
    val body = args[1].trim()
    val inner = body.parseActionFormula(allowMeta)
    val call = (inner.singleOrNull() as? Action.Grid)?.call
    if (call == null || call.name !in setOf("Paste", "PasteAndFlush")) {
        throw IllegalArgumentException("AsAgent expects Paste(x, y, overwrite) as its command, got '$body'")
    }
    return Action.AsAgent(entity, inner)
}

private val sensorGridNames = setOf("Select", "Cut", "Copy", "EraseSelection", "FlushSelection", "Unselect")

/** Normalise le mot de forme : r/rect, c/circle, l/line, p/point, w/world. */
private fun shapeWord(owner: String, text: String): String =
    when (text.trim().lowercase()) {
        "rect", "r" -> "rect"
        "circle", "c" -> "circle"
        "line", "l" -> "line"
        "point", "p" -> "point"
        "world", "w" -> "world"
        else -> throw IllegalArgumentException(
            "$owner expects a shape among rect (r), circle (c), line (l), point (p) or world (w), got '$text'"
        )
    }

private fun splitShapeCall(owner: String, argsText: String): Pair<String, List<String>> {
    val parts = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)
    if (parts.isEmpty()) throw IllegalArgumentException(
        "$owner expects a shape first: rect (r), circle (c), line (l), point (p) or world (w)"
    )
    val shape = shapeWord(owner, parts[0])
    return shape to parts.drop(1)
}

/**
 * Lit les arguments d'une forme et son éventuel drapeau `fill` final (littéral true/false).
 * [baseCounts] liste les nombres d'arguments acceptés sans le drapeau : pour une forme qui
 * accepte un type optionnel, il y a donc deux cardinaux de base.
 */
private fun shapeArguments(
    owner: String, shape: String, rest: List<String>,
    baseCounts: Set<Int>, expected: String, allowsFill: Boolean
): Pair<List<String>, Boolean> {
    if (!allowsFill) {
        if (rest.size !in baseCounts) throw IllegalArgumentException(
            "$owner($shape, ...) expects $expected, got ${rest.size}"
        )
        return rest to true
    }
    val last = rest.lastOrNull()?.trim()
    val literal = last?.lowercase()
    var fill = true
    var args = rest
    if (last != null && (literal == "true" || literal == "false") && rest.size - 1 in baseCounts) {
        fill = literal == "true"
        args = rest.dropLast(1)
    } else if (last != null && rest.size - 1 in baseCounts && rest.size !in baseCounts) {
        throw IllegalArgumentException(
            "$owner($shape, ...): the last argument is fill, a boolean: write true or false, got '$last'"
        )
    }
    if (args.size !in baseCounts) throw IllegalArgumentException(
        "$owner($shape, ...) expects $expected, got ${rest.size}"
    )
    return args to fill
}

private fun shapeNumbers(owner: String, args: List<String>): List<Expression> =
    args.map { numberExpression(owner, it) }

/** `AddAgent(rect|circle|line|point|world, ...)` et `EraseAgent(...)` : formes du monde des agents. */
private fun parseAgentShapeAction(owner: String, argsText: String, allowMeta: Boolean): Action {
    if (!allowMeta) throw IllegalArgumentException(
        "$owner is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    val (shape, rest) = splitShapeCall(owner, argsText)
    val adding = owner == "AddAgent"
    return when (shape) {
        "rect" -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(7),
                "7 arguments (world, agent, N, x1, y1, x2, y2[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            Action.AddRect(a[1], a[2], a[3], a[4], a[5], a[6], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(5, 6),
                "5 or 6 arguments (world, [agent,] x1, y1, x2, y2[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 5) Action.EraseRectAll(a[1], a[2], a[3], a[4], fill, worldId = a[0])
            else Action.EraseRect(a[1], a[2], a[3], a[4], a[5], fill, worldId = a[0])
        }
        "circle" -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(6),
                "6 arguments (world, agent, N, x, y, radius[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            Action.AddCircle(a[1], a[2], a[3], a[4], a[5], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(4, 5),
                "4 or 5 arguments (world, [agent,] x, y, radius[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 4) Action.EraseCircleAll(a[1], a[2], a[3], fill, worldId = a[0])
            else Action.EraseCircle(a[1], a[2], a[3], a[4], fill, worldId = a[0])
        }
        "line" -> if (adding) {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(7),
                "7 arguments (world, agent, N, x1, y1, x2, y2)", false
            )
            val a = shapeNumbers(owner, raw)
            Action.DrawLine(a[1], a[2], a[3], a[4], a[5], a[6], worldId = a[0])
        } else {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(5, 6),
                "5 or 6 arguments (world, [agent,] x1, y1, x2, y2)", false
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 5) Action.EraseLineAll(a[1], a[2], a[3], a[4], worldId = a[0])
            else Action.EraseLine(a[1], a[2], a[3], a[4], a[5], worldId = a[0])
        }
        "point" -> if (adding) {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(4),
                "4 arguments (world, agent, x, y)", false
            )
            val a = shapeNumbers(owner, raw)
            Action.AddPoint(a[1], a[2], a[3], worldId = a[0])
        } else {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(3, 4),
                "3 or 4 arguments (world, [agent,] x, y)", false
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 3) Action.ErasePointAll(a[1], a[2], worldId = a[0])
            else Action.ErasePoint(a[1], a[2], a[3], worldId = a[0])
        }
        else -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(2, 3),
                "2 or 3 arguments (agent, N) or (world, agent, N)[, fill]", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 2) Action.AddMany(a[0], a[1], fill, worldId = null)
            else Action.AddMany(a[1], a[2], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(1, 2),
                "1 or 2 arguments (agent) or (world, agent)[, fill]", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 1) Action.EraseEntity(a[0], fill, worldId = null)
            else Action.EraseEntity(a[1], fill, worldId = a[0])
        }
    }
}

/** Options nommées des méta-actions de peinture de champ (`force=…`, `hardness=…`, …). */
private class FieldPaintOptions(
    val fill: Boolean = true,
    val force: Expression,
    val hardness: Expression,
    val size: Expression,
    val excludeAll: Boolean = false,
    val excludeEntity: Expression? = null,
    val add: Boolean = false
)

private fun fieldShapeName(shape: FieldPaintShape): String = when (shape) {
    FieldPaintShape.Point -> "point"
    FieldPaintShape.Line -> "line"
    FieldPaintShape.Rect -> "rect"
    FieldPaintShape.Circle -> "circle"
    FieldPaintShape.World -> "world"
}

private fun parseFieldTarget(owner: String, text: String): Expression? {
    val trimmed = text.trim()
    if (trimmed.equals("All", ignoreCase = true)) return null
    return numberExpression(owner, trimmed)
}

/**
 * Lit les options nommées qui suivent les arguments positionnels d'une peinture de champ.
 * Chaque option s'écrit `nom=valeur` et ne peut apparaître qu'une fois. Les valeurs de `force`
 * et `hardness` sont dans `[0, 1]`, `size` est un entier positif, `fill` et `effect` sont des
 * mots littéraux et `exclude` vaut `None`, `All` ou l'identifiant d'un type d'agent.
 */
private fun parseFieldOptions(
    owner: String, shape: FieldPaintShape?, mode: FieldPaintMode?, raw: List<String>
): FieldPaintOptions {
    val one = numberExpression(owner, "1")
    var fill = true
    var force = one
    var hardness = one
    var size = one
    var excludeAll = false
    var excludeEntity: Expression? = null
    var add = false
    val seen = mutableSetOf<String>()
    val shapeAllowed = when (shape) {
        null -> setOf("force", "effect", "exclude")
        FieldPaintShape.Point, FieldPaintShape.Line -> setOf("force", "hardness", "size", "exclude")
        FieldPaintShape.Rect, FieldPaintShape.Circle, FieldPaintShape.World ->
            setOf("fill", "force", "hardness", "exclude")
    }
    val allowed = if (mode == FieldPaintMode.Erase) shapeAllowed - "force" else shapeAllowed
    for (option in raw) {
        val equals = option.indexOf('=')
        if (equals <= 0) throw IllegalArgumentException(
            "$owner: expected a named option after the positional arguments (for example force=0.5), got '${option.trim()}'"
        )
        val key = option.substring(0, equals).trim()
        val value = option.substring(equals + 1).trim()
        if (key !in setOf("fill", "force", "hardness", "size", "exclude", "effect")) {
            throw IllegalArgumentException(
                "$owner: unknown option '$key' (available: fill, force, hardness, size, exclude, effect)"
            )
        }
        if (key !in allowed) {
            val where = if (shape == null) "FillField" else "$owner(${fieldShapeName(shape)})"
            throw IllegalArgumentException("$owner: option '$key' is not available in $where")
        }
        if (!seen.add(key)) throw IllegalArgumentException("$owner: option '$key' is given twice")
        when (key) {
            "fill" -> fill = when (value.lowercase()) {
                "true" -> true
                "false" -> false
                else -> throw IllegalArgumentException(
                    "$owner: fill must be true or false, got '$value'"
                )
            }
            "effect" -> when (value.lowercase()) {
                "replace" -> add = false
                "add" -> add = true
                else -> throw IllegalArgumentException(
                    "$owner: effect must be Replace or Add, got '$value'"
                )
            }
            "force", "hardness" -> {
                val expression = numberExpression(owner, value)
                val constant = expression.constantNumberOrNull()
                if (constant != null && (constant < 0.0 || constant > 1.0)) {
                    throw IllegalArgumentException(
                        "$owner: $key must be between 0 and 1, got $value"
                    )
                }
                if (key == "force") force = expression else hardness = expression
            }
            "size" -> {
                val expression = numberExpression(owner, value)
                val constant = expression.constantNumberOrNull()
                if (constant != null && (constant < 1.0 || constant.toInt().toDouble() != constant)) {
                    throw IllegalArgumentException(
                        "$owner: size must be an integer greater than or equal to 1, got $value"
                    )
                }
                size = expression
            }
            "exclude" -> when (value.lowercase()) {
                "none" -> { excludeAll = false; excludeEntity = null }
                "all" -> { excludeAll = true; excludeEntity = null }
                else -> {
                    val expression = numberExpression(owner, value)
                    val constant = expression.constantNumberOrNull()
                    if (constant != null && constant.toInt().toDouble() != constant) {
                        throw IllegalArgumentException(
                            "$owner: exclude must be None, All or an agent type id, got $value"
                        )
                    }
                    excludeAll = false
                    excludeEntity = expression
                }
            }
        }
    }
    return FieldPaintOptions(fill, force, hardness, size, excludeAll, excludeEntity, add)
}

/**
 * `SetField(shape, field, ...)`, `AddField(shape, field, ...)` et `EraseField(shape, field, ...)` :
 * peinture géométrique d'un champ. Les formes et les options sont décrites sur [Action.FieldPaint].
 */
private fun parseFieldPaintAction(owner: String, argsText: String, allowMeta: Boolean): Action.FieldPaint {
    if (!allowMeta) throw IllegalArgumentException(
        "$owner is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    val (shapeWord, rest) = splitShapeCall(owner, argsText)
    val shape = when (shapeWord) {
        "rect" -> FieldPaintShape.Rect
        "circle" -> FieldPaintShape.Circle
        "line" -> FieldPaintShape.Line
        "point" -> FieldPaintShape.Point
        else -> FieldPaintShape.World
    }
    val mode = when (owner) {
        "AddField" -> FieldPaintMode.Add
        "EraseField" -> FieldPaintMode.Erase
        else -> FieldPaintMode.Replace
    }
    val baseCount = when (shape) {
        FieldPaintShape.Point -> 3
        FieldPaintShape.Line, FieldPaintShape.Rect -> 5
        FieldPaintShape.Circle -> 4
        FieldPaintShape.World -> 1
    }
    val expected = when (shape) {
        FieldPaintShape.Point -> "field, x, y[, options]"
        FieldPaintShape.Line -> "field, x1, y1, x2, y2[, options]"
        FieldPaintShape.Rect -> "field, x1, y1, x2, y2[, options]"
        FieldPaintShape.Circle -> "field, x, y, radius[, options]"
        FieldPaintShape.World -> "field[, options]"
    }
    if (rest.size < baseCount) throw IllegalArgumentException(
        "$owner(${fieldShapeName(shape)}, ...) expects $expected, got ${rest.size} arguments after the shape"
    )
    val field = parseFieldTarget(owner, rest[0])
    val coords = rest.drop(1).take(baseCount - 1).map { numberExpression(owner, it) }
    val zero = numberExpression(owner, "0")
    var x1 = zero
    var y1 = zero
    var x2 = zero
    var y2 = zero
    when (shape) {
        FieldPaintShape.Point -> { x1 = coords[0]; y1 = coords[1] }
        FieldPaintShape.Line, FieldPaintShape.Rect -> {
            x1 = coords[0]; y1 = coords[1]; x2 = coords[2]; y2 = coords[3]
        }
        FieldPaintShape.Circle -> { x1 = coords[0]; y1 = coords[1]; x2 = coords[2] }
        FieldPaintShape.World -> Unit
    }
    val options = parseFieldOptions(owner, shape, mode, rest.drop(baseCount))
    return Action.FieldPaint(
        mode = mode, shape = shape, field = field,
        x1 = x1, y1 = y1, x2 = x2, y2 = y2,
        force = options.force, hardness = options.hardness, size = options.size,
        fill = options.fill, excludeAll = options.excludeAll, excludeEntity = options.excludeEntity
    )
}

/** `FillField(field, x, y[, options])` : remplissage 4-connexe d'un champ. */
private fun parseFieldFillAction(argsText: String, allowMeta: Boolean): Action.FieldFill {
    if (!allowMeta) throw IllegalArgumentException(
        "FillField is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    val args = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)
    if (args.size < 3) throw IllegalArgumentException(
        "FillField expects field, x, y[, options] — for example FillField(0, 5, 5, force=1, effect=Replace, exclude=All) — got ${args.size} arguments"
    )
    val field = parseFieldTarget("FillField", args[0])
    val x = numberExpression("FillField", args[1])
    val y = numberExpression("FillField", args[2])
    val options = parseFieldOptions("FillField", null, null, args.drop(3))
    return Action.FieldFill(
        field = field, x = x, y = y, force = options.force, add = options.add,
        excludeAll = options.excludeAll, excludeEntity = options.excludeEntity
    )
}

/** `AddSensor(rect|circle|line|point|world, ...)` et `EraseSensor(...)`. */
private fun parseSensorShapeAction(owner: String, argsText: String, allowMeta: Boolean): Action {
    if (!allowMeta) throw IllegalArgumentException(
        "$owner is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    val (shape, rest) = splitShapeCall(owner, argsText)
    val adding = owner == "AddSensor"
    return when (shape) {
        "rect" -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(7),
                "7 arguments (world, sensor, N, x1, y1, x2, y2[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            Action.SensorAddRect(a[1], a[2], a[3], a[4], a[5], a[6], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(5, 6),
                "5 or 6 arguments (world, [sensor,] x1, y1, x2, y2[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 5) Action.SensorEraseRect(null, a[1], a[2], a[3], a[4], fill, worldId = a[0])
            else Action.SensorEraseRect(a[1], a[2], a[3], a[4], a[5], fill, worldId = a[0])
        }
        "circle" -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(6),
                "6 arguments (world, sensor, N, x, y, radius[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            Action.SensorAddCircle(a[1], a[2], a[3], a[4], a[5], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(4, 5),
                "4 or 5 arguments (world, [sensor,] x, y, radius[, fill])", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 4) Action.SensorEraseCircle(null, a[1], a[2], a[3], fill, worldId = a[0])
            else Action.SensorEraseCircle(a[1], a[2], a[3], a[4], fill, worldId = a[0])
        }
        "line" -> if (adding) {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(7),
                "7 arguments (world, sensor, N, x1, y1, x2, y2)", false
            )
            val a = shapeNumbers(owner, raw)
            Action.SensorDrawLine(a[1], a[2], a[3], a[4], a[5], a[6], worldId = a[0])
        } else {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(5, 6),
                "5 or 6 arguments (world, [sensor,] x1, y1, x2, y2)", false
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 5) Action.SensorEraseLine(null, a[1], a[2], a[3], a[4], worldId = a[0])
            else Action.SensorEraseLine(a[1], a[2], a[3], a[4], a[5], worldId = a[0])
        }
        "point" -> if (adding) {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(4),
                "4 arguments (world, sensor, x, y)", false
            )
            val a = shapeNumbers(owner, raw)
            Action.SensorAddPoint(a[1], a[2], a[3], worldId = a[0])
        } else {
            val (raw, _) = shapeArguments(
                owner, shape, rest, setOf(3, 4),
                "3 or 4 arguments (world, [sensor,] x, y)", false
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 3) Action.SensorErasePoint(null, a[1], a[2], worldId = a[0])
            else Action.SensorErasePoint(a[1], a[2], a[3], worldId = a[0])
        }
        else -> if (adding) {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(2, 3),
                "2 or 3 arguments (sensor, N) or (world, sensor, N)[, fill]", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 2) Action.SensorAddWorld(a[0], a[1], fill, worldId = null)
            else Action.SensorAddWorld(a[1], a[2], fill, worldId = a[0])
        } else {
            val (raw, fill) = shapeArguments(
                owner, shape, rest, setOf(1, 2),
                "1 or 2 arguments (sensor) or (world, sensor)[, fill]", true
            )
            val a = shapeNumbers(owner, raw)
            if (a.size == 1) Action.SensorErase(a[0], fill, worldId = null)
            else Action.SensorErase(a[1], fill, worldId = a[0])
        }
    }
}

private val sensorCommandNames = setOf(
    "SelectSensor", "CopySensor", "CutSensor", "EraseSelectionSensor",
    "FlushSelectionSensor", "UnselectSensor", "PasteSensor", "PasteAndFlushSensor"
)

/** Commandes capteur explicites, sans portée Within(S). */
private fun parseSensorCommand(name: String, argsText: String, allowMeta: Boolean): Action {
    if (!allowMeta) throw IllegalArgumentException(
        "$name is a meta-action: it belongs to a simulation modifier, not to a behaviour"
    )
    if (name == "PasteSensor" || name == "PasteAndFlushSensor") {
        val args = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)
        if (args.size != 4) throw IllegalArgumentException(
            "$name expects 4 arguments — (sensor, x, y, overwrite) — got ${args.size}"
        )
        val overwrite = when (args[3].trim().lowercase()) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException(
                "Argument '${args[3]}' of $name must be a boolean: write true or false"
            )
        }
        return Action.SensorPaste(
            numberExpression(name, args[0]), numberExpression(name, args[1]),
            numberExpression(name, args[2]), overwrite, flush = name == "PasteAndFlushSensor"
        )
    }
    val gridName = name.removeSuffix("Sensor")
    val call = parseGridCommandCall(gridName, argsText)
        ?: throw IllegalArgumentException("$name is not a sensor grid command")
    return Action.SensorGrid(call)
}

/**
 * Validates an actions formula. Returns an error message, or null when valid.
 */
fun validateActionFormula(formula: String): String? =
    try {
        // meta-actions are refused in the behaviours: they go to the simulation modifiers
        formula.parseActionFormula(allowMeta = false)
        null
    } catch (e: Exception) {
        e.message
    }

/** Parses the actions of a simulation modifier: only meta-actions are accepted. */
fun String.parseModifierActions(): List<Action> =
    parseActionFormula(allowMeta = true).onEach { action ->
        if (!isMetaAction(action) && action !is Action.SetVariable) {
            throw IllegalArgumentException(
                "this action acts on a cell: only meta-actions are allowed in a simulation modifier"
            )
        }
    }

/** Validates the actions of a simulation modifier. Returns an error message, or null. */
fun validateModifierActions(formula: String): String? =
    try {
        formula.parseModifierActions()
        null
    } catch (e: Exception) {
        e.message
    }
