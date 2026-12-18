package com.centyllion.expression

import com.centyllion.expression.BinaryOperator.*
import kotlin.jvm.JvmInline
import kotlin.math.absoluteValue
import kotlin.math.pow
import kotlin.math.roundToInt

sealed interface Value {

    operator fun plus(other: Value): Value
    operator fun minus(other: Value): Value
    operator fun times(other: Value): Value
    operator fun div(other: Value): Value
    operator fun rem(other: Value): Value

    fun and(other: Value): Value
    fun or(other: Value): Value

    /** Ou exclusif : deux booléens, rien d'autre (ni nombre, ni chaîne). */
    fun xor(other: Value): Value

    operator fun compareTo(other: Value): Int

    operator fun not(): Value

    fun pow(other: Value): Value

    fun abs(): Value

    val int: Int

    val float: Float

    val boolean: Boolean

    companion object {
        val Zero: Value = IntegerValue(0)
        val True: Value = BooleanValue(true)
        val False: Value = BooleanValue(false)
    }
}

/**
 * Vecteur à deux ou trois composantes — ce que rend une propriété de type `vector2` ou `vector3`.
 *
 * Opérations : somme et différence de deux vecteurs de même dimension, produit par un scalaire
 * dans les deux sens (`v * 2`, `2 * v`), division par un scalaire. Le produit scalaire et le
 * produit vectoriel sont des fonctions (`dot`, `cross`) et non des opérateurs : `*` entre deux
 * vecteurs est refusé, avec un message qui renvoie vers l'un ou l'autre.
 */
data class VectorValue(val components: List<Float>) : Value {

    init {
        require(components.size in 2..3) { "a vector has two or three components, got ${components.size}" }
    }

    override fun plus(other: Value): Value {
        val o = same(other, "add")
        return VectorValue(components.indices.map { components[it] + o[it] })
    }

    override fun minus(other: Value): Value {
        val o = same(other, "subtract")
        return VectorValue(components.indices.map { components[it] - o[it] })
    }

    override fun times(other: Value): Value = when (other) {
        is IntegerValue -> VectorValue(components.map { it * other.value })
        is FloatValue -> VectorValue(components.map { it * other.value })
        is MatrixValue -> {
            if (components.size != other.rows) throw EvaluationException(
                "Can't multiply a vector of ${components.size} components by a ${other.rows} x ${other.cols} matrix"
            )
            VectorValue((0 until other.cols).map { c ->
                var sum = 0f
                for (r in 0 until other.rows) sum += components[r] * other[r, c]
                sum
            })
        }
        is VectorValue -> throw EvaluationException(
            "Can't multiply two vectors: use dot(a, b) for the scalar product or cross(a, b) " +
                "for the vector product"
        )

        else -> throw EvaluationException("Can't multiply a vector and a $other")
    }

    override fun div(other: Value): Value = when (other) {
        is IntegerValue -> VectorValue(components.map { it / other.value })
        is FloatValue -> VectorValue(components.map { it / other.value })
        else -> throw EvaluationException(
            "Can't divide a vector by a $other: only a number, and a vector divided by a vector " +
                "has no meaning"
        )
    }

    override fun rem(other: Value): Value =
        throw EvaluationException("Can't take the remainder of a vector")

    override fun and(other: Value): Value =
        throw EvaluationException("A vector is not a boolean: and applies to booleans")

    override fun or(other: Value): Value =
        throw EvaluationException("A vector is not a boolean: or applies to booleans")

    override fun xor(other: Value): Value =
        throw EvaluationException("A vector is not a boolean: xor applies to booleans")

    /**
     * Comparaison lexicographique : `==` et `!=` fonctionnent, l'ordre entre deux vecteurs n'a pas
     * de sens physique mais ne peut pas être refusé, l'égalité passant par le même chemin.
     */
    override fun compareTo(other: Value): Int {
        val o = same(other, "compare")
        for (i in components.indices) {
            val order = components[i].compareTo(o[i])
            if (order != 0) return order
        }
        return 0
    }

    override fun not(): Value =
        throw EvaluationException("A vector is not a boolean: not applies to booleans")

    /**
     * `v ^ w` : le produit vectoriel, sur deux vecteurs à trois composantes. La puissance d'un
     * vecteur n'a pas d'autre sens, le refus le dit.
     */
    override fun pow(other: Value): Value {
        if (other is VectorValue) {
            if (components.size != 3 || other.components.size != 3) throw EvaluationException(
                "v ^ w is the vector product: it needs two three-component vectors, got " +
                    "${components.size} and ${other.components.size} components"
            )
            val a = components
            val b = other.components
            return VectorValue(
                listOf(
                    a[1] * b[2] - a[2] * b[1],
                    a[2] * b[0] - a[0] * b[2],
                    a[0] * b[1] - a[1] * b[0],
                )
            )
        }
        throw EvaluationException(
            "Can't raise a vector to a power: v ^ w on two three-component vectors is the vector product"
        )
    }

    /** `abs(v)` : la norme du vecteur. */
    override fun abs(): Value =
        kotlin.math.sqrt(components.sumOf { (it * it).toDouble() }).toFloat().v

    override val int: Int get() = throw EvaluationException("A vector is not a number")
    override val float: Float get() = throw EvaluationException("A vector is not a number")
    override val boolean: Boolean get() = throw EvaluationException("A vector is not a boolean")

    /** Les composantes séparées par des virgules, entre parenthèses : `(1.0, 2.0)`. */
    override fun toString(): String = components.joinToString(", ", "(", ")")

    private fun same(other: Value, operator: String): List<Float> {
        if (other !is VectorValue) throw EvaluationException("Can't $operator a vector and a $other")
        if (other.components.size != components.size) throw EvaluationException(
            "Can't $operator a vector of ${components.size} components and one of " +
                "${other.components.size}"
        )
        return other.components
    }
}

/** Un vecteur littéral, utile aux tests et aux formules qui écrivent un déplacement fixe. */
fun vectorOf(vararg components: Float) = VectorValue(components.toList())

/**
 * Matrice carrée ou rectangulaire de taille 2 ou 3 (les types `matrix2` et `matrix3` sont
 * carrés) : coefficients stockés ligne par ligne.
 *
 * Opérations : somme et différence de deux matrices de mêmes dimensions, produit matriciel
 * (`m * n`, `m * v` et `v * m`), produit par un scalaire dans les deux sens, division par un
 * scalaire. `transpose(m)`, `det(m)` et `inverse(m)` sont des fonctions du catalogue.
 */
data class MatrixValue(val rows: Int, val cols: Int, val components: List<Float>) : Value {

    init {
        require(rows in 2..3 && cols in 2..3) { "a matrix has 2 or 3 rows and columns, got $rows x $cols" }
        require(components.size == rows * cols) {
            "a $rows x $cols matrix needs ${rows * cols} coefficients, got ${components.size}"
        }
    }

    operator fun get(row: Int, col: Int): Float = components[row * cols + col]

    fun row(index: Int): List<Float> = components.subList(index * cols, (index + 1) * cols)

    private fun same(other: Value, operator: String): MatrixValue {
        if (other !is MatrixValue) throw EvaluationException("Can't $operator a matrix and a $other")
        if (other.rows != rows || other.cols != cols) throw EvaluationException(
            "Can't $operator a $rows x $cols matrix and a ${other.rows} x ${other.cols} matrix"
        )
        return other
    }

    override fun plus(other: Value): Value {
        val o = same(other, "add")
        return MatrixValue(rows, cols, components.indices.map { components[it] + o.components[it] })
    }

    override fun minus(other: Value): Value {
        val o = same(other, "subtract")
        return MatrixValue(rows, cols, components.indices.map { components[it] - o.components[it] })
    }

    override fun times(other: Value): Value = when (other) {
        is IntegerValue -> scaled(other.value.toFloat())
        is FloatValue -> scaled(other.value)
        is MatrixValue -> {
            if (cols != other.rows) throw EvaluationException(
                "Can't multiply a $rows x $cols matrix by a ${other.rows} x ${other.cols} matrix: " +
                    "the columns of the first must equal the rows of the second"
            )
            val values = ArrayList<Float>(rows * other.cols)
            for (r in 0 until rows) for (c in 0 until other.cols) {
                var sum = 0f
                for (k in 0 until cols) sum += this[r, k] * other[k, c]
                values.add(sum)
            }
            MatrixValue(rows, other.cols, values)
        }
        is VectorValue -> {
            if (cols != other.components.size) throw EvaluationException(
                "Can't multiply a $rows x $cols matrix by a vector of ${other.components.size} components: " +
                    "the matrix needs ${other.components.size} columns"
            )
            val values = (0 until rows).map { r ->
                var sum = 0f
                for (c in 0 until cols) sum += this[r, c] * other.components[c]
                sum
            }
            VectorValue(values)
        }
        else -> throw EvaluationException("Can't multiply a matrix and a $other")
    }

    override fun div(other: Value): Value = when (other) {
        is IntegerValue -> scaled(1f / other.value)
        is FloatValue -> scaled(1f / other.value)
        else -> throw EvaluationException(
            "Can't divide a matrix by a $other: only a scalar, and matrix division has no meaning"
        )
    }

    override fun rem(other: Value): Value =
        throw EvaluationException("Can't take the remainder of a matrix")

    override fun and(other: Value): Value =
        throw EvaluationException("A matrix is not a boolean: and applies to booleans")

    override fun or(other: Value): Value =
        throw EvaluationException("A matrix is not a boolean: or applies to booleans")

    override fun xor(other: Value): Value =
        throw EvaluationException("A matrix is not a boolean: xor applies to booleans")

    override fun compareTo(other: Value): Int {
        val o = same(other, "compare")
        for (i in components.indices) {
            val order = components[i].compareTo(o.components[i])
            if (order != 0) return order
        }
        return 0
    }

    override fun not(): Value =
        throw EvaluationException("A matrix is not a boolean: not applies to booleans")

    override fun pow(other: Value): Value =
        throw EvaluationException("Can't raise a matrix to a power: use the product m * n")

    /** `abs(m)` : le déterminant d'une matrice carrée. */
    override fun abs(): Value = MatrixMath.determinant(this).toFloat().v

    override val int: Int get() = throw EvaluationException("A matrix is not a number")
    override val float: Float get() = throw EvaluationException("A matrix is not a number")
    override val boolean: Boolean get() = throw EvaluationException("A matrix is not a boolean")

    fun scaled(factor: Float): MatrixValue = MatrixValue(rows, cols, components.map { it * factor })

    fun negated(): MatrixValue = scaled(-1f)

    override fun toString(): String =
        components.chunked(cols).joinToString(", ", "[", "]") { row ->
            row.joinToString(", ", "[", "]")
        }
}

fun matrixOf(rows: Int, cols: Int, vararg components: Float) =
    MatrixValue(rows, cols, components.toList())

/** Opérations matricielles communes : déterminant, transposée, inverse. */
object MatrixMath {
    fun determinant(matrix: MatrixValue): Double {
        if (matrix.rows != matrix.cols) throw EvaluationException(
            "det expects a square matrix, got ${matrix.rows} x ${matrix.cols}"
        )
        return when (matrix.rows) {
            2 -> matrix[0, 0] * matrix[1, 1] - matrix[0, 1] * matrix[1, 0]
            3 -> matrix[0, 0] * (matrix[1, 1] * matrix[2, 2] - matrix[1, 2] * matrix[2, 1]) -
                matrix[0, 1] * (matrix[1, 0] * matrix[2, 2] - matrix[1, 2] * matrix[2, 0]) +
                matrix[0, 2] * (matrix[1, 0] * matrix[2, 1] - matrix[1, 1] * matrix[2, 0])
            else -> throw EvaluationException("det expects a 2 x 2 or 3 x 3 matrix")
        }.toDouble()
    }

    fun transpose(matrix: MatrixValue): MatrixValue {
        val values = ArrayList<Float>(matrix.components.size)
        for (c in 0 until matrix.cols) for (r in 0 until matrix.rows) values.add(matrix[r, c])
        return MatrixValue(matrix.cols, matrix.rows, values)
    }

    fun inverse(matrix: MatrixValue): MatrixValue {
        if (matrix.rows != matrix.cols) throw EvaluationException(
            "inverse expects a square matrix, got ${matrix.rows} x ${matrix.cols}"
        )
        val det = determinant(matrix)
        if (det == 0.0) throw EvaluationException("inverse: the matrix is singular (determinant is zero)")
        return when (matrix.rows) {
            2 -> MatrixValue(
                2, 2,
                listOf(
                    (matrix[1, 1] / det).toFloat(), (-matrix[0, 1] / det).toFloat(),
                    (-matrix[1, 0] / det).toFloat(), (matrix[0, 0] / det).toFloat()
                )
            )
            3 -> {
                val cofactors = List(3) { r ->
                    List(3) { c ->
                        val minor = MatrixValue(
                            2, 2,
                            (0 until 3).filter { it != r }.flatMap { rr ->
                                (0 until 3).filter { it != c }.map { cc -> matrix[rr, cc] }
                            }
                        )
                        val sign = if ((r + c) % 2 == 0) 1.0 else -1.0
                        (sign * determinant(minor)).toFloat()
                    }
                }
                // inverse = transposée de la comatrice / déterminant
                val values = ArrayList<Float>(9)
                for (r in 0 until 3) for (c in 0 until 3) {
                    values.add((cofactors[c][r] / det).toFloat())
                }
                MatrixValue(3, 3, values)
            }
            else -> throw EvaluationException("inverse expects a 2 x 2 or 3 x 3 matrix")
        }
    }
}

inline val Int.v get() = IntegerValue(this)
inline val Float.v get() = FloatValue(this)
inline val Boolean.v get() = BooleanValue(this)

@JvmInline
value class IntegerValue(val value: Int): Value {

    override fun plus(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value + other.value)
        is IntegerValue -> IntegerValue(value + other.value)
        is BooleanValue -> throw EvaluationException("Can't add boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun minus(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value - other.value)
        is IntegerValue -> IntegerValue(value - other.value)
        is BooleanValue -> throw EvaluationException("Can't minus boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun times(other: Value): Value = when (other) {
        // scalaire * vecteur : la multiplication d'un vecteur par un nombre, dans ce sens-ci
        is VectorValue -> VectorValue(other.components.map { value * it })
        is MatrixValue -> other.scaled(value.toFloat())
        is FloatValue -> FloatValue(value * other.value)
        is IntegerValue -> IntegerValue(value * other.value)
        is BooleanValue -> throw EvaluationException("Can't times boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    }

    override fun div(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value / other.value)
        is IntegerValue -> FloatValue(value.toFloat() / other.value)
        is BooleanValue -> throw EvaluationException("Can't div boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun rem(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value % other.value)
        is IntegerValue -> IntegerValue(value % other.value)
        is BooleanValue -> throw EvaluationException("Can't rem boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun or(other: Value): Value =
        throw EvaluationException("Can't or to a number")

    override fun and(other: Value): Value =
        throw EvaluationException("Can't and to a number")

    override fun xor(other: Value): Value =
        throw EvaluationException("Can't xor a number: xor applies to booleans")

    override fun compareTo(other: Value): Int = when (other) {
        is FloatValue -> value.toDouble().compareTo(other.value)
        is IntegerValue -> value.compareTo(other.value)
        is BooleanValue -> throw EvaluationException("Can't compare boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun not(): Value =
        throw EvaluationException("Can't not a number")

    override fun pow(other: Value): Value = when(other) {
        is FloatValue -> float.pow(other.value).v
        is IntegerValue -> value.toDouble().pow(other.value).roundToInt().v
        is BooleanValue -> throw EvaluationException("Can't power boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun abs(): Value = value.absoluteValue.v

    override val int: Int
        get() = value

    override val float: Float
        get() = value.toFloat()

    override val boolean: Boolean
        get() = throw EvaluationException("Can't translate an int to a boolean")

    override fun toString(): String = "$value"
}

@JvmInline
value class FloatValue(val value: Float): Value {

    override fun plus(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value + other.value)
        is IntegerValue -> FloatValue(value + other.value)
        is BooleanValue -> throw EvaluationException("Can't add boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun minus(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value - other.value)
        is IntegerValue -> FloatValue(value - other.value)
        is BooleanValue -> throw EvaluationException("Can't minus boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun times(other: Value): Value = when (other) {
        is VectorValue -> VectorValue(other.components.map { value * it })
        is MatrixValue -> other.scaled(value)
        is FloatValue -> FloatValue(value * other.value)
        is IntegerValue -> FloatValue(value * other.value)
        is BooleanValue -> throw EvaluationException("Can't times boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    }

    override fun div(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value / other.value)
        is IntegerValue -> FloatValue(value / other.value)
        is BooleanValue -> throw EvaluationException("Can't div boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun rem(other: Value): Value = when (other) {
        is FloatValue -> FloatValue(value % other.value)
        is IntegerValue -> FloatValue(value % other.value)
        is BooleanValue -> throw EvaluationException("Can't rem boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun or(other: Value): Value =
        throw EvaluationException("Can't or to a number")

    override fun and(other: Value): Value =
        throw EvaluationException("Can't and to a number")

    override fun xor(other: Value): Value =
        throw EvaluationException("Can't xor a number: xor applies to booleans")

    override fun compareTo(other: Value): Int = when (other) {
        is FloatValue -> value.compareTo(other.value)
        is IntegerValue -> value.compareTo(other.value.toDouble())
        is BooleanValue -> throw EvaluationException("Can't compare boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun not(): Value =
        throw EvaluationException("Can't not a number")

    override fun pow(other: Value): Value = when(other) {
        is FloatValue ->  FloatValue(value.pow(other.value))
        is IntegerValue -> FloatValue(value.pow(other.value))
        is BooleanValue -> throw EvaluationException("Can't power boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun abs(): Value = value.absoluteValue.v

    override val int: Int
        get() = throw EvaluationException("Can't translate a double to an int")

    override val float: Float
        get() = value

    override val boolean: Boolean
        get() = throw EvaluationException("Can't translate a double to a boolean")

    override fun toString(): String = "$value"
}

@JvmInline
value class BooleanValue(val value: Boolean): Value {

    override fun plus(other: Value): Value =
        throw EvaluationException("Can't add to a boolean")

    override fun minus(other: Value): Value =
        throw EvaluationException("Can't minus to a boolean")

    override fun times(other: Value): Value =
        throw EvaluationException("Can't times to a boolean")

    override fun div(other: Value): Value =
        throw EvaluationException("Can't div to a boolean")

    override fun rem(other: Value): Value =
        throw EvaluationException("Can't rem to a boolean")

    override fun or(other: Value): Value = when(other) {
        is BooleanValue -> BooleanValue(value || other.value)
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
        else -> throw EvaluationException("Can't or of a number")
    }

    override fun xor(other: Value): Value = when (other) {
        is BooleanValue -> BooleanValue(value xor other.value)
        is StringValue -> throw EvaluationException("A string is not a boolean: xor applies to booleans")
        else -> throw EvaluationException("Can't xor a number: xor applies to booleans")
    }

    override fun and(other: Value): Value = when(other) {
        is BooleanValue -> BooleanValue(value && other.value)
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
        else -> throw EvaluationException("Can't and of a number")
    }

    override fun compareTo(other: Value): Int = when (other) {
        is BooleanValue -> value.compareTo(other.value)
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
        else -> throw EvaluationException("Can't compare boolean to number")
    }

    override fun not(): Value = BooleanValue(!value)

    override fun pow(other: Value): Value =
        throw EvaluationException("Can't power a boolean")

    override fun abs(): Value =
        throw EvaluationException("Can't get absolute value for boolean")

    override val int: Int
        get() = throw EvaluationException("Can't translate a boolean to an int")

    override val float: Float
        get() = throw EvaluationException("Can't translate a boolean to a double")

    override val boolean: Boolean
        get() = value

    override fun toString(): String = "$value"
}


class EvaluationException(
    override val message: String
): Exception(message)

open class Evaluator(
    val variables: Map<String, Value> = emptyMap(),
    val functions: Map<String, (values: List<Value>) -> Value> = emptyMap()
) {

    fun check(node: Expression): List<ParsingError> {
        val check = CheckVisitor(this)
        node.accept(check)
        return check.errors.toList()
    }

    /** True if a function with the given name is available (including dynamic functions) */
    open fun hasFunction(name: String): Boolean = functions.containsKey(name)

    /** True if a variable with the given name is available (including dynamic variables) */
    open fun hasVariable(name: String): Boolean = variables.containsKey(name)

    open fun function(name: String, args: List<Value>): Value =
        functions[name]?.let { it(args) } ?: throw EvaluationException("Can't find function '$name'")

    open fun variable(name: String): Value =
        variables[name] ?: throw EvaluationException("Can't find variable '$name'")

    /**
     * Evaluates [node]. Open so that a model evaluator can answer the calls that need the
     * expression tree itself rather than the values of their arguments (the set predicates
     * over the neighbourhood take a list, which has no value of its own).
     */
    open fun evaluate(node: Expression): Value {
        return when (node) {
            is StringLiteral -> node.value
            is TernaryExpression -> {
                val condition = evaluate(node.condition)
                if (condition == Value.True) evaluate(node.ifThen)
                else evaluate(node.orElse)
            }

            is BinaryExpression -> {
                val left = evaluate(node.left)
                val right = evaluate(node.right)

                when (node.operator) {
                    Plus -> left + right
                    Minus -> left - right
                    Times -> left * right
                    Div -> left / right
                    DivInt -> integerDivision(left, right)
                    Rem -> left % right
                    // `v . w` : produit scalaire de deux vecteurs de même dimension
                    Dot -> {
                        if (left !is VectorValue || right !is VectorValue) throw EvaluationException(
                            "v . w is the scalar product of two vectors"
                        )
                        if (left.components.size != right.components.size) throw EvaluationException(
                            "v . w: a vector of ${left.components.size} components and one of " +
                                "${right.components.size}"
                        )
                        left.components.indices
                            .sumOf { (left.components[it] * right.components[it]).toDouble() }
                            .toFloat().v
                    }
                    Or -> left.or(right)
                    And -> left.and(right)
                    GreaterOrEqualThan -> BooleanValue(left >= right)
                    GreaterThan -> BooleanValue(left > right)
                    LesserOrEqualThan -> BooleanValue(left <= right)
                    LesserThan -> BooleanValue(left < right)
                    Equal -> BooleanValue(left == right)
                    NotEqual -> BooleanValue(left != right)
                }
            }

            is UnaryExpression -> {
                val child = evaluate(node.child)
                when (node.operator) {
                    UnaryOperator.Plus -> when (child) {
                        is MatrixValue -> child
                        else -> Value.Zero + child
                    }
                    UnaryOperator.Minus -> when (child) {
                        is MatrixValue -> child.negated()
                        else -> Value.Zero - child
                    }
                    UnaryOperator.Not -> !child
                }
            }

            is ExponentExpression -> {
                val decimal = evaluate(node.decimal)
                val exponent = evaluate(node.exponent)
                decimal.pow(exponent)
            }

            is ParenthesisExpression -> evaluate(node.child)

            is FunctionCall -> function(node.name.content, node.arguments.map { evaluate(it) })

            is VariableCall -> variable(node.name.content)

            is BooleanLiteral -> node.value
            is NumberLiteral -> node.value
            // a list is a syntax for one argument of the set predicates, never a value
            is ListLiteral -> throw EvaluationException(
                "A list {…} has no value of its own: it may only be the argument of a set predicate over the neighbourhood"
            )
        }
    }
}

/**
 * Chaîne de caractères : un nom de propriété, ou la valeur d'une propriété de type `string`.
 *
 * Aucune arithmétique n'est définie : les opérations lèvent une exception explicite plutôt que de
 * convertir silencieusement. Deux chaînes se comparent (ordre alphabétique) et se testent avec
 * `==` / `!=` ; `int`, `float` et `boolean` refusent la conversion.
 */
@JvmInline
value class StringValue(val value: String) : Value {

    private fun no(operator: String): Nothing =
        throw EvaluationException("Can't $operator a string and a number: write a string where a number is expected, or remove the quotes")

    override fun plus(other: Value): Value = when (other) {
        is StringValue -> StringValue(value + other.value)
        // un nombre ou un booléen s'écrit tel quel : « point » + 3 donne « point3 »
        is IntegerValue -> StringValue(value + other.value)
        is FloatValue -> StringValue(value + other.value)
        is BooleanValue -> StringValue(value + other.value)
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }

    override fun minus(other: Value): Value = no("subtract")
    override fun times(other: Value): Value = no("multiply")
    override fun div(other: Value): Value = no("divide")
    override fun rem(other: Value): Value = no("take the remainder of")
    override fun and(other: Value): Value = no("combine")
    override fun or(other: Value): Value = no("combine")
    override fun xor(other: Value): Value = no("combine")
    override fun pow(other: Value): Value = no("raise")
    override fun abs(): Value = no("take the absolute value of")

    override fun compareTo(other: Value): Int = when (other) {
        is StringValue -> value.compareTo(other.value)
        else -> no("compare")
    }

    override fun not(): Value = no("negate")

    override val int: Int get() = no("convert").let { 0 }
    override val float: Float get() = no("convert").let { 0f }
    override val boolean: Boolean get() = no("convert").let { false }

    override fun toString(): String = value
}

inline val String.v get() = StringValue(this)

/**
 * Division entière `x // y` : quotient tronqué vers zéro, quel que soit le type des opérandes.
 * `x / y` divise toujours en flottant (comme en Python depuis la version 3) ; `x // y` garde la
 * division entière d'avant.
 */
private fun integerDivision(left: Value, right: Value): Value {
    fun number(value: Value): Double = when (value) {
        is IntegerValue -> value.value.toDouble()
        is FloatValue -> value.value.toDouble()
        is BooleanValue -> throw EvaluationException("Can't divide boolean to number")
        is StringValue -> throw EvaluationException("A string is not a number: use it where a string is expected")
    is VectorValue -> throw EvaluationException("a vector is not a number")
        is MatrixValue -> throw EvaluationException("a matrix is not a number")
    }
    val divisor = number(right)
    if (divisor == 0.0) throw EvaluationException("Division by zero")
    return IntegerValue((number(left) / divisor).toInt())
}
