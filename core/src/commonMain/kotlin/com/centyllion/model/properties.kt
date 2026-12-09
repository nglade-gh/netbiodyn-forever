package com.centyllion.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Types proposés pour une propriété d'agent.
 *
 * Le nom sérialisé (`uint`, `positiveDouble`, `vector2`…) est stable : c'est lui qui apparaît
 * dans les fichiers `.nbd2`. Les libellés affichés sont traduits par l'interface.
 */
@Serializable
enum class PropertyType {
    @SerialName("uint") UINT,
    @SerialName("int") INT,
    @SerialName("bool") BOOL,
    @SerialName("double") DOUBLE,
    @SerialName("positiveDouble") POSITIVE_DOUBLE,
    @SerialName("vector2") VECTOR2,
    @SerialName("vector3") VECTOR3,
    @SerialName("string") STRING;

    /** Vrai pour les types qui portent un nombre (vecteurs compris). */
    val numeric: Boolean get() = this != BOOL && this != STRING

    /** Vrai pour les deux types entiers. */
    val integer: Boolean get() = this == UINT || this == INT

    /** Vrai pour les types qui refusent une valeur négative. */
    val nonNegative: Boolean get() = this == UINT || this == POSITIVE_DOUBLE

    /** Nombre de composantes : 1 pour un scalaire, 2 ou 3 pour un vecteur. */
    val arity: Int
        get() = when (this) {
            VECTOR2 -> 2
            VECTOR3 -> 3
            else -> 1
        }
}

/** Nom de la propriété intégrée : toujours présente, non supprimable, de type entier non signé. */
const val AGE_PROPERTY: String = "age"

/** Âge d'un agent de ce type au moment où il apparaît (0 si le type n'existe pas). */
fun GrainModel.initialAgeOf(grainId: Int): Int = grainForId(grainId)?.initialAge ?: 0

/** Un nom de propriété : une lettre (ou `_`) puis des lettres, des chiffres ou `_`. */
val propertyNamePattern = Regex("[A-Za-z_][A-Za-z0-9_]*")

fun isPropertyName(name: String): Boolean = propertyNamePattern.matches(name)

/** Valeur typée d'une propriété : valeur par défaut, et plus tard valeur lue ou écrite. */
sealed class PropertyValue {

    data class Integer(val value: Int) : PropertyValue()
    data class Real(val value: Double) : PropertyValue()
    data class Bool(val value: Boolean) : PropertyValue()
    data class Text(val value: String) : PropertyValue()

    /** Vecteur à deux ou trois composantes. */
    data class Vector(val components: List<Double>) : PropertyValue() {
        val x: Double get() = components[0]
        val y: Double get() = components[1]
        val z: Double get() = components.getOrElse(2) { 0.0 }
    }

    /** Écriture lisible, celle que l'utilisateur retrouve dans l'éditeur. */
    override fun toString(): String = when (this) {
        is Integer -> value.toString()
        is Bool -> value.toString()
        is Text -> value
        is Real -> if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString()
        } else value.toString()
        is Vector -> "vec${components.size}(${components.joinToString(", ")})"
    }
}

/**
 * Une propriété déclarée sur un type d'agent : un nom, un type, une valeur par défaut.
 *
 * La propriété `age` n'apparaît pas ici : elle est intégrée à tout type d'agent, de type `uint`,
 * et sa valeur par défaut est [Grain.initialAge].
 */
@Serializable
data class AgentProperty(
    val name: String = "",
    val type: PropertyType = PropertyType.DOUBLE,
    /**
     * Valeur par défaut, écrite comme dans une formule : `12.5`, `-3`, `true`, `texte`,
     * `vec2(1, 2)`. Analysée par [readDefault].
     */
    val default: String = ""
) {

    /** Valeur par défaut, ou null quand le littéral ne convient pas au type. */
    val defaultValue: PropertyValue? get() = readDefault(default, type)

    /** Message d'erreur du littéral par défaut, null quand il convient. */
    val defaultProblem: String? get() = defaultError(default, type)
}

/**
 * Valeur du type [type] écrite dans [text], ou null si elle ne convient pas.
 *
 * Les formes acceptées sont celles qu'un modélisateur écrit dans une formule, pour qu'une valeur
 * par défaut puisse être relue telle quelle plus tard : un nombre, `true`/`false`, un texte
 * (entre guillemets ou non), `vec2(x, y)` / `x, y` pour un vecteur à deux composantes,
 * `vec3(x, y, z)` / `x, y, z` pour un vecteur à trois composantes.
 */
fun readDefault(text: String, type: PropertyType): PropertyValue? {
    val trimmed = text.trim()
    return when (type) {
        PropertyType.UINT -> trimmed.toIntOrNull()?.takeIf { it >= 0 }?.let { PropertyValue.Integer(it) }
        PropertyType.INT -> trimmed.toIntOrNull()?.let { PropertyValue.Integer(it) }
        PropertyType.DOUBLE -> readReal(trimmed)?.let { PropertyValue.Real(it) }
        PropertyType.POSITIVE_DOUBLE -> readReal(trimmed)?.takeIf { it >= 0.0 }?.let { PropertyValue.Real(it) }
        PropertyType.BOOL -> when (trimmed.lowercase()) {
            "true" -> PropertyValue.Bool(true)
            "false" -> PropertyValue.Bool(false)
            else -> null
        }
        PropertyType.STRING -> PropertyValue.Text(unquote(trimmed))
        PropertyType.VECTOR2 -> readVector(trimmed, 2)?.let { PropertyValue.Vector(it) }
        PropertyType.VECTOR3 -> readVector(trimmed, 3)?.let { PropertyValue.Vector(it) }
    }
}

/** Message d'erreur de [text] pour [type], null quand la valeur convient. */
fun defaultError(text: String, type: PropertyType): String? {
    if (readDefault(text, type) != null) return null
    val trimmed = text.trim()
    return when (type) {
        PropertyType.UINT ->
            if (trimmed.toIntOrNull() != null) "\"$text\" is negative: an unsigned integer starts at 0"
            else "\"$text\" is not an unsigned integer"
        PropertyType.INT -> "\"$text\" is not an integer"
        PropertyType.DOUBLE -> "\"$text\" is not a number"
        PropertyType.POSITIVE_DOUBLE ->
            if (readReal(trimmed) != null) "\"$text\" is negative: a positive double starts at 0"
            else "\"$text\" is not a number"
        PropertyType.BOOL -> "\"$text\" is not a boolean: write true or false"
        PropertyType.STRING -> null
        PropertyType.VECTOR2 -> "\"$text\" is not a vector of 2 numbers: write vec2(x, y)"
        PropertyType.VECTOR3 -> "\"$text\" is not a vector of 3 numbers: write vec3(x, y, z)"
    }
}

private fun readReal(text: String): Double? {
    val value = text.toDoubleOrNull() ?: return null
    return if (value.isNaN() || value.isInfinite()) null else value
}

private fun unquote(text: String): String = when {
    text.length >= 2 && text.startsWith('"') && text.endsWith('"') -> text.substring(1, text.length - 1)
    else -> text
}

/** `vec2(1, 2)`, `vec3(1, 2, 3)`, `1, 2` ou `1, 2, 3` : exactement [arity] nombres. */
private fun readVector(text: String, arity: Int): List<Double>? {
    val body = when {
        text.startsWith("vec$arity(", ignoreCase = true) && text.endsWith(')') ->
            text.substring(text.indexOf('(') + 1, text.length - 1)
        else -> text
    }
    val parts = body.split(',').map { it.trim() }
    if (parts.size != arity) return null
    val values = parts.map { readReal(it) ?: return null }
    return values
}
