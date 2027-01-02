package com.centyllion.model

import com.centyllion.expression.BinaryExpression
import com.centyllion.expression.BinaryOperator
import com.centyllion.expression.BooleanLiteral
import com.centyllion.expression.ExponentExpression
import com.centyllion.expression.Expression
import com.centyllion.expression.FloatValue
import com.centyllion.expression.FunctionCall
import com.centyllion.expression.IntegerValue
import com.centyllion.expression.NumberLiteral
import com.centyllion.expression.ParenthesisExpression
import com.centyllion.expression.StringLiteral
import com.centyllion.expression.TernaryExpression
import com.centyllion.expression.UnaryExpression
import com.centyllion.expression.UnaryOperator
import com.centyllion.expression.VariableCall
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Contexte d'évaluation numérique d'une équation : tout ce que le bytecode lit sans passer
 * par l'arbre d'expression ni par les [com.centyllion.expression.Value] boxés.
 */
interface NumericContext {
    var cellIndex: Int
    var x: Float
    var y: Float
    var z: Float
    var step: Float
    var current: Float
    fun field(fieldId: Int): Float
    fun fieldOffset(fieldId: Int, dx: Int, dy: Int): Float
    fun property(property: NumericProperty): Float
    fun laplacian(fieldId: Int): Float
    fun gradx(fieldId: Int): Float
    fun grady(fieldId: Int): Float
    fun chemotaxis(densityId: Int, attractantId: Int, chi: Float, g0: Float): Float
    fun agent(ax: Float, ay: Float): Float
    fun currentAgent(): Float
    fun global(name: String): Float
}

/** Propriété scalaire réelle lue par le bytecode, avec la table des agents qui la déclarent. */
class NumericProperty(val store: PropertyStore, val owners: BooleanArray)

/**
 * Programme numérique compilé depuis une [Expression] : une boucle plate sur une pile de
 * `Float` (pas de récursion, pas de [com.centyllion.expression.Value], pas de liste d'arguments).
 * Compilé une fois au chargement du simulateur ; renvoie `null` pour toute expression non
 * prise en charge, qui est alors évaluée par le chemin historique.
 */
class NumericProgram internal constructor(
    private val ops: IntArray,
    private val args: IntArray,
    private val constants: FloatArray,
    private val properties: Array<NumericProperty>,
    private val globals: Array<String>,
) {
    // La pile ne peut pas dépasser le nombre d'instructions ; on la dimensionne une fois.
    private val stack = FloatArray(ops.size + 8)

    fun evaluate(ctx: NumericContext): Float {
        val ops = ops
        val args = args
        var sp = 0
        var pc = 0
        while (pc < ops.size) {
            when (ops[pc]) {
                OP_CONST -> stack[sp++] = constants[args[pc]]
                OP_X -> stack[sp++] = ctx.x
                OP_Y -> stack[sp++] = ctx.y
                OP_Z -> stack[sp++] = ctx.z
                OP_STEP -> stack[sp++] = ctx.step
                OP_CURRENT -> stack[sp++] = ctx.current
                OP_ADD -> { val b = stack[--sp]; stack[sp - 1] += b }
                OP_SUB -> { val b = stack[--sp]; stack[sp - 1] -= b }
                OP_MUL -> { val b = stack[--sp]; stack[sp - 1] *= b }
                OP_DIV -> { val b = stack[--sp]; stack[sp - 1] /= b }
                OP_REM -> { val b = stack[--sp]; stack[sp - 1] %= b }
                OP_POW -> { val b = stack[--sp]; stack[sp - 1] = stack[sp - 1].pow(b) }
                OP_NEG -> stack[sp - 1] = -stack[sp - 1]
                OP_NOT -> stack[sp - 1] = if (stack[sp - 1] == 0f) 1f else 0f
                OP_GE -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] >= b) 1f else 0f }
                OP_GT -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] > b) 1f else 0f }
                OP_LE -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] <= b) 1f else 0f }
                OP_LT -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] < b) 1f else 0f }
                OP_EQ -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] == b) 1f else 0f }
                OP_NE -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] != b) 1f else 0f }
                OP_AND -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] != 0f && b != 0f) 1f else 0f }
                OP_OR -> { val b = stack[--sp]; stack[sp - 1] = if (stack[sp - 1] != 0f || b != 0f) 1f else 0f }
                OP_JUMP -> { pc = args[pc]; continue }
                OP_JUMP_IF_ZERO -> {
                    val condition = stack[--sp]
                    if (condition == 0f) { pc = args[pc]; continue }
                }
                OP_FIELD -> stack[sp++] = ctx.field(args[pc])
                OP_FIELD_OFFSET -> {
                    val dy = stack[--sp].toInt()
                    val dx = stack[--sp].toInt()
                    stack[sp++] = ctx.fieldOffset(args[pc], dx, dy)
                }
                OP_AGENT_AT -> {
                    val ay = stack[--sp]
                    val ax = stack[--sp]
                    stack[sp++] = ctx.agent(ax, ay)
                }
                OP_CURRENT_AGENT -> stack[sp++] = ctx.currentAgent()
                OP_PROPERTY -> stack[sp++] = ctx.property(properties[args[pc]])
                OP_GLOBAL -> stack[sp++] = ctx.global(globals[args[pc]])
                OP_LAPLACIAN -> stack[sp++] = ctx.laplacian(args[pc])
                OP_GRADX -> stack[sp++] = ctx.gradx(args[pc])
                OP_GRADY -> stack[sp++] = ctx.grady(args[pc])
                OP_CHEMOTAXIS -> {
                    val g0 = stack[--sp]
                    val chi = stack[--sp]
                    val packed = args[pc]
                    stack[sp++] = ctx.chemotaxis(packed ushr 16, packed and 0xffff, chi, g0)
                }
                OP_LN -> stack[sp - 1] = ln(stack[sp - 1])
                OP_ABS -> stack[sp - 1] = abs(stack[sp - 1])
                OP_SQRT -> stack[sp - 1] = sqrt(stack[sp - 1])
                OP_EXP -> stack[sp - 1] = exp(stack[sp - 1])
                OP_SIN -> stack[sp - 1] = sin(stack[sp - 1])
                OP_COS -> stack[sp - 1] = cos(stack[sp - 1])
                OP_TAN -> stack[sp - 1] = tan(stack[sp - 1])
                OP_FLOOR -> stack[sp - 1] = floor(stack[sp - 1])
                OP_MAX, OP_MIN -> {
                    val count = args[pc]
                    var result = stack[--sp]
                    var remaining = count - 1
                    while (remaining > 0) {
                        val value = stack[--sp]
                        result = if (ops[pc] == OP_MAX) {
                            if (value > result) value else result
                        } else {
                            if (value < result) value else result
                        }
                        remaining -= 1
                    }
                    stack[sp++] = result
                }
                else -> error("unknown numeric opcode ${ops[pc]}")
            }
            pc += 1
        }
        return stack[0]
    }


}

/** Compile [expression] en programme numérique, ou `null` si un nœud n'est pas pris en charge. */
fun compileNumericProgram(
    expression: Expression,
    model: EntityModel,
    propertyStores: Map<String, PropertyStore>,
): NumericProgram? = try {
    NumericCompiler(model, propertyStores).compile(expression)
} catch (_: Throwable) {
    null
}

private class NumericCompiler(
    private val model: EntityModel,
    private val propertyStores: Map<String, PropertyStore>,
) {
    private val ops = ArrayList<Int>()
    private val args = ArrayList<Int>()
    private val constants = ArrayList<Float>()
    private val properties = ArrayList<NumericProperty>()
    private val propertyIndex = HashMap<String, Int>()
    private val globals = ArrayList<String>()
    private val globalIndex = HashMap<String, Int>()

    fun compile(expression: Expression): NumericProgram? {
        if (!emit(expression)) return null
        return NumericProgram(ops.toIntArray(), args.toIntArray(), constants.toFloatArray(),
            properties.toTypedArray(), globals.toTypedArray())
    }

    private fun op(code: Int, arg: Int = 0) {
        ops.add(code); args.add(arg)
    }

    private fun constant(value: Float) {
        var index = constants.indexOf(value)
        if (index < 0) {
            index = constants.size
            constants.add(value)
        }
        op(OP_CONST, index)
    }

    private fun emit(node: Expression): Boolean {
        return when (node) {
        is NumberLiteral -> {
            val value = when (val v = node.value) {
                is FloatValue -> v.value
                is IntegerValue -> v.value.toFloat()
                else -> return false
            }
            constant(value)
            true
        }
        is BooleanLiteral -> {
            constant(if (node.value.value) 1f else 0f)
            true
        }
        is ParenthesisExpression -> emit(node.child)
        is VariableCall -> when (node.name.content) {
            "x" -> { op(OP_X); true }
            "y" -> { op(OP_Y); true }
            "z" -> { op(OP_Z); true }
            "step" -> { op(OP_STEP); true }
            "current" -> { op(OP_CURRENT); true }
            else -> false
        }
        is UnaryExpression -> {
            if (!emit(node.child)) return false
            when (node.operator) {
                UnaryOperator.Plus -> true
                UnaryOperator.Minus -> { op(OP_NEG); true }
                UnaryOperator.Not -> { op(OP_NOT); true }
            }
        }
        is BinaryExpression -> {
            // L'évaluateur historique évalue les deux opérandes avant d'appliquer l'opérateur.
            if (!emit(node.left)) return false
            if (!emit(node.right)) return false
            val code = when (node.operator) {
                BinaryOperator.Plus -> OP_ADD
                BinaryOperator.Minus -> OP_SUB
                BinaryOperator.Times -> OP_MUL
                BinaryOperator.Div -> OP_DIV
                BinaryOperator.Rem -> OP_REM
                BinaryOperator.GreaterOrEqualThan -> OP_GE
                BinaryOperator.GreaterThan -> OP_GT
                BinaryOperator.LesserOrEqualThan -> OP_LE
                BinaryOperator.LesserThan -> OP_LT
                BinaryOperator.Equal -> OP_EQ
                BinaryOperator.NotEqual -> OP_NE
                BinaryOperator.And -> OP_AND
                BinaryOperator.Or -> OP_OR
                BinaryOperator.Dot, BinaryOperator.DivInt -> return false
            }
            op(code)
            true
        }
        is ExponentExpression -> {
            if (!emit(node.decimal)) return false
            if (!emit(node.exponent)) return false
            op(OP_POW)
            true
        }
        is TernaryExpression -> {
            if (!emit(node.condition)) return false
            val jumpToElse = ops.size
            op(OP_JUMP_IF_ZERO, 0)
            if (!emit(node.ifThen)) return false
            val jumpToEnd = ops.size
            op(OP_JUMP, 0)
            args[jumpToElse] = ops.size
            if (!emit(node.orElse)) return false
            args[jumpToEnd] = ops.size
            true
        }
        is StringLiteral -> false
        is FunctionCall -> emitFunction(node)
        else -> false
        }
    }

    private fun emitFunction(node: FunctionCall): Boolean {
        val name = node.name.content
        val arguments = node.arguments
        when (name) {
            "ln", "abs", "sqrt", "exp", "sin", "cos", "tan", "floor" -> {
                if (arguments.size != 1) return false
                if (!emit(arguments[0])) return false
                op(when (name) {
                    "ln" -> OP_LN
                    "abs" -> OP_ABS
                    "sqrt" -> OP_SQRT
                    "exp" -> OP_EXP
                    "sin" -> OP_SIN
                    "cos" -> OP_COS
                    "tan" -> OP_TAN
                    else -> OP_FLOOR
                })
                return true
            }
            "max", "min" -> {
                if (arguments.isEmpty()) return false
                for (argument in arguments) if (!emit(argument)) return false
                if (arguments.size > 1) op(if (name == "max") OP_MAX else OP_MIN, arguments.size)
                return true
            }
            "field" -> {
                if (arguments.size != 1 && arguments.size != 3) return false
                val fieldId = constantInt(arguments[0]) ?: return false
                if (arguments.size == 1) {
                    op(OP_FIELD, fieldId)
                    return true
                }
                if (!emit(arguments[1])) return false
                if (!emit(arguments[2])) return false
                op(OP_FIELD_OFFSET, fieldId)
                return true
            }
            "agent" -> {
                if (arguments.size != 2) return false
                val ax = arguments[0]
                val ay = arguments[1]
                if (ax is VariableCall && ax.name.content == "x" &&
                    ay is VariableCall && ay.name.content == "y"
                ) {
                    op(OP_CURRENT_AGENT)
                    return true
                }
                if (!emit(ax)) return false
                if (!emit(ay)) return false
                op(OP_AGENT_AT)
                return true
            }
            "laplacian", "gradx", "grady" -> {
                if (arguments.size != 1) return false
                val fieldId = constantInt(arguments[0]) ?: return false
                op(when (name) {
                    "laplacian" -> OP_LAPLACIAN
                    "gradx" -> OP_GRADX
                    else -> OP_GRADY
                }, fieldId)
                return true
            }
            "chemotaxis" -> {
                if (arguments.size != 4) return false
                val density = constantInt(arguments[0]) ?: return false
                val attractant = constantInt(arguments[1]) ?: return false
                if (!emit(arguments[2])) return false
                if (!emit(arguments[3])) return false
                op(OP_CHEMOTAXIS, (density shl 16) or (attractant and 0xffff))
                return true
            }
            "get" -> return emitGet(arguments)
            else -> return false
        }
    }

    private fun emitGet(arguments: List<Expression>): Boolean {
        if (arguments.size == 1) {
            val name = (arguments[0] as? StringLiteral)?.value?.value ?: return false
            if (name == AGE_PROPERTY) return false
            val store = propertyStores[name] ?: return false
            if (!store.isRealDouble) return false
            val index = propertyIndex.getOrPut(name) {
                val maxId = model.entities.maxOfOrNull { it.id } ?: -1
                val owners = BooleanArray(maxId + 1)
                for (entity in model.entities) {
                    if (entity.id in owners.indices && entity.properties.any { it.name == name }) {
                        owners[entity.id] = true
                    }
                }
                properties.add(NumericProperty(store, owners))
                properties.size - 1
            }
            op(OP_PROPERTY, index)
            return true
        }
        val first = arguments[0] as? VariableCall
        if (first != null && first.name.content == "P" && arguments.size == 2) {
            val name = when (val second = arguments[1]) {
                is StringLiteral -> second.value.value
                is VariableCall -> second.name.content
                else -> return false
            }
            if (model.variableForName(name) == null) return false
            val index = globalIndex.getOrPut(name) {
                globals.add(name); globals.size - 1
            }
            op(OP_GLOBAL, index)
            return true
        }
        return false
    }

    private fun constantInt(expression: Expression): Int? = when (expression) {
        is ParenthesisExpression -> constantInt(expression.child)
        is NumberLiteral -> when (val value = expression.value) {
            is IntegerValue -> value.value
            is FloatValue -> if (value.value == value.value.toInt().toFloat()) value.value.toInt() else null
            else -> null
        }
        else -> null
    }
}

private const val OP_CONST = 1
private const val OP_X = 2
private const val OP_Y = 3
private const val OP_Z = 4
private const val OP_STEP = 5
private const val OP_CURRENT = 6
private const val OP_ADD = 7
private const val OP_SUB = 8
private const val OP_MUL = 9
private const val OP_DIV = 10
private const val OP_REM = 11
private const val OP_POW = 12
private const val OP_NEG = 13
private const val OP_NOT = 14
private const val OP_GE = 15
private const val OP_GT = 16
private const val OP_LE = 17
private const val OP_LT = 18
private const val OP_EQ = 19
private const val OP_NE = 20
private const val OP_AND = 21
private const val OP_OR = 22
private const val OP_JUMP = 23
private const val OP_JUMP_IF_ZERO = 24
private const val OP_FIELD = 25
private const val OP_FIELD_OFFSET = 26
private const val OP_AGENT_AT = 27
private const val OP_CURRENT_AGENT = 28
private const val OP_PROPERTY = 29
private const val OP_GLOBAL = 30
private const val OP_LAPLACIAN = 31
private const val OP_GRADX = 32
private const val OP_GRADY = 33
private const val OP_CHEMOTAXIS = 34
private const val OP_LN = 35
private const val OP_ABS = 36
private const val OP_SQRT = 37
private const val OP_EXP = 38
private const val OP_SIN = 39
private const val OP_COS = 40
private const val OP_TAN = 41
private const val OP_FLOOR = 42
private const val OP_MAX = 43
private const val OP_MIN = 44


/** Vrai si l'arbre lit la variable `current` (contexte propre aux équations, pas aux conditions). */
fun Expression.containsCurrentVariable(): Boolean = when (this) {
    is VariableCall -> name.content == "current"
    else -> children.filterIsInstance<Expression>().any { it.containsCurrentVariable() }
}
