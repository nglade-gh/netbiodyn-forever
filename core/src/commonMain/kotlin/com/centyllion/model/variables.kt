package com.centyllion.model

import com.centyllion.expression.BooleanValue
import com.centyllion.expression.FloatValue
import com.centyllion.expression.IntegerValue
import com.centyllion.expression.MatrixValue
import com.centyllion.expression.StringValue
import com.centyllion.expression.Value
import com.centyllion.expression.VectorValue
import kotlinx.serialization.Serializable

/**
 * Variable globale typée du modèle, accessible par `get(P, "nom")` dans les formules et par
 * `set(P, "nom", valeur)` dans les actions et les méta-actions.
 *
 * La valeur saisie dans l'onglet Variables est la valeur initiale : un `set` modifie l'état de
 * la simulation en cours, et un rembobinage la remet à cette valeur initiale. Le nom, le type
 * et la valeur sont validés par [valueProblem].
 */
@Serializable
data class GlobalVariable(
    val name: String = "",
    val type: PropertyType = PropertyType.DOUBLE,
    val value: String = "0"
) {
    /** Valeur initiale typée, ou null quand [value] ne convient pas à [type]. */
    val initialValue: PropertyValue? get() = readDefault(value, type)

    /** Message d'erreur de la valeur, ou null quand elle convient. */
    val valueProblem: String? get() = defaultError(value, type)

    /** Type de la valeur pour l'inférence statique des formules (`get(P, nom)`). */
    val expressionType: com.centyllion.expression.ExprType
        get() = when (type) {
            PropertyType.BOOL -> com.centyllion.expression.ExprType.Boolean
            PropertyType.STRING -> com.centyllion.expression.ExprType.String
            else -> com.centyllion.expression.ExprType.Number
        }
}

/** Types d'inférence des variables globales, par nom. */
fun List<GlobalVariable>.expressionTypes(): Map<String, com.centyllion.expression.ExprType> =
    associate { it.name to it.expressionType }

/** Valeur d'une propriété ou d'une variable convertie pour l'évaluateur de formules. */
fun PropertyValue.toExpressionValue(): Value = when (this) {
    is PropertyValue.Integer -> IntegerValue(value)
    is PropertyValue.Real -> FloatValue(value.toFloat())
    is PropertyValue.Bool -> BooleanValue(value)
    is PropertyValue.Text -> StringValue(value)
    is PropertyValue.Vector -> VectorValue(components.map { it.toFloat() })
    is PropertyValue.Matrix -> MatrixValue(rows, cols, components.map { it.toFloat() })
}

/**
 * Convertit une valeur d'expression dans le type déclaré d'une variable ou d'une propriété.
 * Rend null quand la valeur ne convient pas : l'écriture est alors ignorée, comme pour les
 * propriétés d'agent.
 */
fun Value.toPropertyValueOrNull(type: PropertyType): PropertyValue? {
    fun number(): Float? = when (this) {
        is IntegerValue -> value.toFloat()
        is FloatValue -> value
        else -> null
    }
    return when (type) {
        PropertyType.UINT -> number()?.let { PropertyValue.Integer(it.toInt().coerceAtLeast(0)) }
        PropertyType.INT -> number()?.let { PropertyValue.Integer(it.toInt()) }
        PropertyType.DOUBLE -> number()?.let { PropertyValue.Real(it.toDouble()) }
        PropertyType.POSITIVE_DOUBLE -> number()?.let { PropertyValue.Real(it.toDouble().coerceAtLeast(0.0)) }
        PropertyType.BOOL -> (this as? BooleanValue)?.let { PropertyValue.Bool(it.value) }
        PropertyType.STRING -> (this as? StringValue)?.let { PropertyValue.Text(it.value) }
        PropertyType.VECTOR2 -> (this as? VectorValue)?.takeIf { it.components.size == 2 }
            ?.let { PropertyValue.Vector(it.components.map { c -> c.toDouble() }) }
        PropertyType.VECTOR3 -> (this as? VectorValue)?.takeIf { it.components.size == 3 }
            ?.let { PropertyValue.Vector(it.components.map { c -> c.toDouble() }) }
        PropertyType.MATRIX2 -> (this as? MatrixValue)?.takeIf { it.rows == 2 && it.cols == 2 }
            ?.let { v -> PropertyValue.Matrix(2, 2, v.components.map { it.toDouble() }) }
        PropertyType.MATRIX3 -> (this as? MatrixValue)?.takeIf { it.rows == 3 && it.cols == 3 }
            ?.let { v -> PropertyValue.Matrix(3, 3, v.components.map { it.toDouble() }) }
    }
}

/** Vrai quand la valeur est un nombre (entier ou flottant), donc acceptée par un type numérique. */
fun Value.isNumericValue(): Boolean = this is IntegerValue || this is FloatValue

/** Nom d'une variable globale libre dans le modèle, préfixé par `v` (v1, v2…). */
fun EntityModel.availableVariableName(): String {
    var index = variables.size + 1
    while (variables.any { it.name == "v$index" }) index += 1
    return "v$index"
}

fun EntityModel.variableForName(name: String): GlobalVariable? = variables.firstOrNull { it.name == name }

fun EntityModel.variableIndex(variable: GlobalVariable): Int = variables.identityFirstIndexOf(variable)

fun EntityModel.newVariable(): GlobalVariable =
    GlobalVariable(name = availableVariableName(), type = PropertyType.DOUBLE, value = "0")

fun EntityModel.updateVariable(old: GlobalVariable, new: GlobalVariable): EntityModel {
    val index = variableIndex(old)
    if (index < 0) return this
    val list = variables.toMutableList()
    list[index] = new
    return copy(variables = list)
}

fun EntityModel.dropVariable(variable: GlobalVariable): EntityModel {
    val index = variables.indexOf(variable)
    if (index < 0) return this
    return copy(variables = variables.filterIndexed { i, _ -> i != index })
}
