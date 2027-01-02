package com.centyllion.model

import com.centyllion.expression.ExprType
import com.centyllion.expression.Expression
import com.centyllion.expression.inferType
import com.centyllion.expression.parseExpression
import kotlin.math.roundToInt

/**
 * A command on the edition grid: selection, clipboard and agent visibility.
 *
 * The core knows nothing about the view (selection, clipboard, hidden agents): the
 * meta-actions of a simulation modifier only queue these commands in the [Simulator]
 * ([Simulator.pendingGridCommands]) and the view applies them at the end of the step,
 * in order, with the code the user already uses by hand.
 *
 * Coordinates and identifiers are resolved when the command is executed (see
 * [GridCommandCall.resolve]): a queued command only holds plain integers.
 */

/**
 * Rectangle de cases de la grille : une sélection. Les coordonnées sont celles de la grille, la
 * largeur et la hauteur comptent les cases.
 */
data class CellRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun contains(column: Int, row: Int) =
        column >= x && column < x + width && row >= y && row < y + height
}

/**
 * Presse-papiers de cases, partagé par le monde des agents et celui des capteurs : une case par
 * entrée, `-1` pour une case vide, un identifiant de entity pour un agent, `1` pour un capteur
 * élémentaire (MESURES.md §20). Les cellules sont rangées ligne par ligne.
 */
class GridClipboard(val width: Int, val height: Int, val cells: IntArray) {
    fun cellAt(column: Int, row: Int): Int =
        if (column < 0 || column >= width || row < 0 || row >= height) -1
        else cells[row * width + column]
}

sealed class GridCommand {
    /**
     * True when the command ends the operation it performs by dropping the selection rectangle,
     * exactly like [Unselect].
     *
     * The rectangle is a view state, so the core cannot drop it: the view calls its own
     * `clearSelection()` for every command whose flag is true, after the work of the command.
     * The flag therefore says *what the command means*, not what it draws: a command that
     * empties the memory or pastes does not have to be doubled by an `Unselect()` in the formula.
     * Only the commands that end an operation on the selection set it; those that read or fill
     * the selection and the clipboard leave the rectangle in place.
     */
    open val dropsSelection: Boolean get() = false

    /** Selects the rectangle spanned by (x1, y1) and (x2, y2), in any order. */
    data class Select(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : GridCommand()

    /** Copies the visible agents of the selection into the clipboard, then clears them. */
    data object Cut : GridCommand()

    /** Copies the visible agents of the selection into the clipboard. */
    data object Copy : GridCommand()

    /** Erases the visible agents of the selection from the grid, then drops the selection. */
    data object EraseSelection : GridCommand() {
        override val dropsSelection: Boolean get() = true
    }

    /** Pastes the clipboard with (x, y) as its top-left corner. */
    data class Paste(val x: Int, val y: Int, val overwrite: Boolean) : GridCommand()

    /**
     * Empties the memory: the copied or cut selection is forgotten, there is nothing left to
     * paste. The grid is not modified, and the rectangle of the selection goes away too: the
     * operation is over.
     */
    data object FlushSelection : GridCommand() {
        override val dropsSelection: Boolean get() = true
    }

    /** Drops the selection rectangle without touching the grid or the memory. */
    data object Unselect : GridCommand() {
        override val dropsSelection: Boolean get() = true
    }

    /** Pastes the clipboard, then empties the memory and drops the selection rectangle. */
    data class PasteAndFlush(val x: Int, val y: Int, val overwrite: Boolean) : GridCommand() {
        override val dropsSelection: Boolean get() = true
    }

    /** Rotates the clipboard [quarterTurns] times 90° clockwise (0 to 3). */
    data class Rotate(val quarterTurns: Int) : GridCommand()

    /** Mirrors the clipboard left/right. */
    data object FlipX : GridCommand()

    /** Mirrors the clipboard top/bottom. */
    data object FlipY : GridCommand()

    /** Makes the agents of type [entityId] visible again. */
    data class Show(val entityId: Int) : GridCommand()

    /** Hides the agents of type [entityId]. */
    data class Hide(val entityId: Int) : GridCommand()

    /**
     * Chooses the property encoded in the saturation of the agents, or `null` for no property
     * (`DisplayProperty(None)`). The property is designated by its declared name.
     */
    data class DisplayProperty(val name: String?) : GridCommand()

    /**
     * Chooses the measure mask overlaid on the grid, or `null` for none (`DisplayMask(None)`);
     * [all] overlays the masks of every measure (`DisplayMask(All)`).
     */
    data class DisplayMask(val measureId: Int?, val all: Boolean = false) : GridCommand()

    /**
     * Chooses the geometry whose boundary cells are overlaid on the grid, or `null` for none
     * (`DisplayGeometry(None)`); [all] overlays every geometry (`DisplayGeometry(All)`).
     */
    data class DisplayGeometry(val geometryId: Int?, val all: Boolean = false) : GridCommand()

    /**
     * Controls the normalized field rendering: [enabled] switches the mode, [palette] is a
     * [FieldPalette] label or `null` to keep the current palette.
     */
    data class DisplayRender(val enabled: Boolean, val palette: String?) : GridCommand()

    /**
     * Turns the "Toric ?" switch of the edit bar on or off: the paste then folds the cells that
     * overflow the grid on the opposite side. Mirrors [Simulator.toricSelectionOn].
     */
    data class AllowToricSelection(val enabled: Boolean) : GridCommand()

    /**
     * Turns the "Overwrite ?" switch of the edit bar on or off: a paste then replaces the visible
     * agents in place. Mirrors [Simulator.overwritingOn].
     */
    data class AllowOverwriting(val enabled: Boolean) : GridCommand()
}

/** Names accepted in the actions formula, in the order they appear in the help. */
val gridCommandNames: List<String> = listOf(
    "Show", "Hide", "DisplayProperty", "DisplayMask", "DisplayGeometry", "DisplayRender",
    "Select", "Cut", "Copy", "EraseSelection", "Paste", "FlushSelection", "Unselect",
    "PasteAndFlush", "Rotate", "FlipX", "FlipY", "AllowToricSelection", "AllowOverwriting"
)

/**
 * One argument of a [GridCommandCall], kept with its kind so that the call can be parsed,
 * validated, resolved and printed in the journal without losing strings or keywords.
 */
internal sealed class GridArgument {
    data class Number(val expression: Expression) : GridArgument() {
        override fun toString(): String = "$expression"
    }

    data class Flag(val value: Boolean) : GridArgument() {
        override fun toString(): String = value.toString()
    }

    data class Text(val value: String) : GridArgument() {
        override fun toString(): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    data class Word(val value: String) : GridArgument() {
        override fun toString(): String = value
    }
}

/**
 * A grid command as written in the actions formula of a simulation modifier.
 *
 * The numeric arguments are kept as [Expression]s: they are evaluated once per step, when
 * the command runs, with the same evaluator as the other meta-actions (so `step`, the
 * mathematical functions and the model functions are available). Boolean switches, names and
 * keywords are literals, checked by the parser.
 */
class GridCommandCall internal constructor(
    val name: String,
    private val arguments: List<GridArgument> = emptyList()
) {
    override fun toString(): String =
        name + "(" + arguments.joinToString(", ") + ")"

    /** Evaluates the arguments and returns the command the view has to apply. */
    fun resolve(evaluator: NetbioDynEvaluator): GridCommand {
        fun number(index: Int): Int {
            val argument = arguments[index] as? GridArgument.Number
                ?: throw IllegalArgumentException("$name: argument ${index + 1} is not a number")
            return evaluator.evaluate(argument.expression).float.roundToInt()
        }

        fun flag(index: Int): Boolean =
            (arguments[index] as? GridArgument.Flag)?.value
                ?: throw IllegalArgumentException("$name: argument ${index + 1} is not a boolean")

        fun text(index: Int): String = when (val argument = arguments[index]) {
            is GridArgument.Text -> argument.value
            is GridArgument.Word -> argument.value
            else -> throw IllegalArgumentException("$name: argument ${index + 1} is not a name")
        }

        fun propertyName(): String? = when (val argument = arguments[0]) {
            is GridArgument.Text -> argument.value.ifBlank { null }
            is GridArgument.Word -> if (argument.value.equals("None", ignoreCase = true)) null else argument.value
            else -> throw IllegalArgumentException("DisplayProperty expects a property name or None")
        }

        fun choiceValue(): Pair<Int?, Boolean> {
            val argument = arguments[0]
            return when (argument) {
                is GridArgument.Word ->
                    if (argument.value.equals("All", ignoreCase = true)) null to true else null to false
                is GridArgument.Number ->
                    evaluator.evaluate(argument.expression).float.roundToInt() to false
                else -> throw IllegalArgumentException("$name expects an identifier, None or All")
            }
        }

        return when (name) {
            "Select" -> GridCommand.Select(number(0), number(1), number(2), number(3))
            "Cut" -> GridCommand.Cut
            "Copy" -> GridCommand.Copy
            "EraseSelection" -> GridCommand.EraseSelection
            "Paste" -> GridCommand.Paste(number(0), number(1), flag(2))
            "FlushSelection" -> GridCommand.FlushSelection
            "Unselect" -> GridCommand.Unselect
            "PasteAndFlush" -> GridCommand.PasteAndFlush(number(0), number(1), flag(2))
            // negative turns go counter-clockwise: -1 is the same as three clockwise turns
            "Rotate" -> GridCommand.Rotate(((number(0) % 4) + 4) % 4)
            "FlipX" -> GridCommand.FlipX
            "FlipY" -> GridCommand.FlipY
            "Show" -> GridCommand.Show(number(0))
            "Hide" -> GridCommand.Hide(number(0))
            "DisplayProperty" -> GridCommand.DisplayProperty(propertyName())
            "DisplayMask" -> choiceValue().let { (id, all) -> GridCommand.DisplayMask(id, all) }
            "DisplayGeometry" -> choiceValue().let { (id, all) -> GridCommand.DisplayGeometry(id, all) }
            "DisplayRender" -> GridCommand.DisplayRender(
                enabled = flag(0),
                palette = if (arguments.size > 1) text(1).let { raw ->
                    FieldPalette.entries.firstOrNull { it.label.equals(raw, ignoreCase = true) }?.label
                        ?: throw IllegalArgumentException(
                            "Unknown palette '$raw' in DisplayRender (available: " +
                                FieldPalette.entries.joinToString(", ") { it.label } + ")"
                        )
                } else null
            )
            "AllowToricSelection" -> GridCommand.AllowToricSelection(flag(0))
            "AllowOverwriting" -> GridCommand.AllowOverwriting(flag(0))
            else -> throw IllegalArgumentException("Unknown grid command '$name'")
        }
    }
}

/** Splits [text] on top-level commas (commas inside parentheses are kept). */
/**
 * Splits a list of actions — the actions of a behaviour or the meta-actions of a modifier —
 * into its commands.
 *
 * A command ends at the end of a line or at a semicolon: one command per line needs nothing at
 * the end, and two commands on the same line are separated by `;`.
 *
 * A comma no longer separates two commands. It is refused — with the expected form in the
 * message — as soon as another command follows it; a last comma with nothing after it is only
 * a leftover of the old style and is dropped. Commas inside the parentheses of a call are
 * untouched: they separate the arguments.
 *
 * Empty segments — blank line, doubled semicolon, trailing separator — are ignored.
 */
internal fun splitTopLevelActions(text: String): List<String> {
    val parts = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in text.indices) {
        when (text[i]) {
            '(', '{' -> depth += 1
            ')', '}' -> depth -= 1
            ';', '\n', '\r' -> if (depth == 0) {
                parts.add(text.substring(start, i))
                start = i + 1
            }
        }
    }
    parts.add(text.substring(start))

    // A comma no longer separates two commands: it is refused as soon as another command
    // follows it. A last comma with nothing after it is only a leftover of the old style, and
    // is dropped. Commas inside the parentheses of a call are untouched.
    return parts.mapNotNull { part ->
        val comma = topLevelComma(part)
        if (comma < 0) return@mapNotNull part.trim().ifEmpty { null }
        val after = part.substring(comma + 1).trim()
        if (after.isNotEmpty()) throw IllegalArgumentException(
            "A comma no longer separates two commands in '$part': write « ; » between two " +
                "commands on the same line, or one command per line"
        )
        part.substring(0, comma).trim().ifEmpty { null }
    }
}

/** Index of the first comma outside the parentheses of [text], or -1. */
private fun topLevelComma(text: String): Int {
    var depth = 0
    for (i in text.indices) when (text[i]) {
        '(', '{' -> depth += 1
        ')', '}' -> depth -= 1
        ',' -> if (depth == 0) return i
    }
    return -1
}

internal fun splitTopLevelArguments(text: String): List<String> {
    val parts = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in text.indices) {
        when (text[i]) {
            '(', '{' -> depth += 1
            ')', '}' -> depth -= 1
            ',' -> if (depth == 0) {
                parts.add(text.substring(start, i))
                start = i + 1
            }
        }
    }
    parts.add(text.substring(start))
    return parts.map { it.trim() }
}

/**
 * Parses a grid command call, for instance `Paste(3, 4, true)`.
 *
 * Returns null when [name] is not a grid command (it may then be a cell or a meta-action).
 * Throws [IllegalArgumentException] with a descriptive message when the arity or the type
 * of an argument is wrong.
 */
fun parseGridCommandCall(name: String, argsText: String): GridCommandCall? {
    if (name !in gridCommandNames) return null
    val args = if (argsText.isEmpty()) emptyList() else splitTopLevelArguments(argsText)

    fun expect(count: Int) {
        if (args.size != count) {
            val expected = if (count == 1) "1 argument" else "$count arguments"
            throw IllegalArgumentException("$name expects $expected, got ${args.size}")
        }
    }

    fun number(index: Int): Expression {
        val text = args[index]
        val expression = try {
            text.parseExpression()
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid argument '$text' in $name: ${e.message}")
        }
        if (expression.inferType() != ExprType.Number) {
            throw IllegalArgumentException("Argument '$text' of $name must be a number")
        }
        return expression
    }

    fun numbersOf(count: Int): List<GridArgument> = List(count) { GridArgument.Number(number(it)) }

    fun boolean(index: Int): Boolean {
        val text = args[index]
        return when (text.lowercase()) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException(
                "Argument '$text' of $name must be a boolean: write true or false"
            )
        }
    }

    /** Unquoted or quoted literal text; quotes allow spaces and accented names. */
    fun literalText(index: Int): Pair<String, Boolean> {
        val raw = args[index].trim()
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            val inner = raw.substring(1, raw.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
            return inner to true
        }
        if (raw.startsWith("\"") || raw.endsWith("\"")) {
            throw IllegalArgumentException("Unterminated string '$raw' in $name")
        }
        return raw to false
    }

    fun propertyArgument(): GridArgument {
        val raw = args[0].trim()
        if (!raw.startsWith("\"") && raw.equals("None", ignoreCase = true)) {
            return GridArgument.Word("None")
        }
        val (value, quoted) = literalText(0)
        if (!quoted && !Regex("[A-Za-z_][A-Za-z0-9_]*").matches(value)) {
            throw IllegalArgumentException(
                "Argument '$raw' of DisplayProperty must be a property name (\"poids\", poids) or None"
            )
        }
        return GridArgument.Text(value)
    }

    fun choiceArgument(): GridArgument {
        val raw = args[0].trim()
        if (!raw.startsWith("\"") && !raw.endsWith("\"")) {
            if (raw.equals("None", ignoreCase = true)) return GridArgument.Word("None")
            if (raw.equals("All", ignoreCase = true)) return GridArgument.Word("All")
        }
        return GridArgument.Number(number(0))
    }

    fun paletteArgument(): GridArgument {
        val (raw, _) = literalText(1)
        val palette = FieldPalette.entries.firstOrNull { it.label.equals(raw, ignoreCase = true) }
            ?: throw IllegalArgumentException(
                "Unknown palette '$raw' in $name (available: " +
                    FieldPalette.entries.joinToString(", ") { it.label } + ")"
            )
        return GridArgument.Text(palette.label)
    }

    return when (name) {
        "Select" -> {
            expect(4)
            GridCommandCall(name, numbersOf(4))
        }
        "Cut", "Copy", "EraseSelection", "FlushSelection", "Unselect", "FlipX", "FlipY" -> {
            expect(0)
            GridCommandCall(name)
        }
        "Paste" -> {
            expect(3)
            GridCommandCall(name, numbersOf(2) + GridArgument.Flag(boolean(2)))
        }
        "PasteAndFlush" -> {
            expect(3)
            GridCommandCall(name, numbersOf(2) + GridArgument.Flag(boolean(2)))
        }
        "Rotate", "Show", "Hide" -> {
            expect(1)
            GridCommandCall(name, numbersOf(1))
        }
        "DisplayProperty" -> {
            expect(1)
            GridCommandCall(name, listOf(propertyArgument()))
        }
        "DisplayMask", "DisplayGeometry" -> {
            expect(1)
            GridCommandCall(name, listOf(choiceArgument()))
        }
        "DisplayRender" -> {
            if (args.size !in 1..2) {
                throw IllegalArgumentException("$name expects 1 or 2 arguments, got ${args.size}")
            }
            val values = mutableListOf<GridArgument>(GridArgument.Flag(boolean(0)))
            if (args.size == 2) values.add(paletteArgument())
            GridCommandCall(name, values)
        }
        // switches of the edit bar: a literal true/false, never an expression
        "AllowToricSelection", "AllowOverwriting" -> {
            expect(1)
            GridCommandCall(name, listOf(GridArgument.Flag(boolean(0))))
        }
        else -> throw IllegalArgumentException("Unknown grid command '$name'")
    }
}
