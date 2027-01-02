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
    @SerialName("matrix2") MATRIX2,
    @SerialName("matrix3") MATRIX3,
    @SerialName("string") STRING;

    /** Vrai pour les types qui portent un nombre (vecteurs et matrices compris). */
    val numeric: Boolean get() = this != BOOL && this != STRING

    /** Vrai pour les deux types entiers. */
    val integer: Boolean get() = this == UINT || this == INT

    /** Vrai pour les types qui refusent une valeur négative. */
    val nonNegative: Boolean get() = this == UINT || this == POSITIVE_DOUBLE

    /** Nombre de composantes stockées : 1 pour un scalaire, 2 ou 3 pour un vecteur, 4 ou 9 pour une matrice. */
    val arity: Int
        get() = when (this) {
            VECTOR2 -> 2
            VECTOR3 -> 3
            MATRIX2 -> 4
            MATRIX3 -> 9
            else -> 1
        }

    /** Vrai pour les types vecteur. */
    val vector: Boolean get() = this == VECTOR2 || this == VECTOR3

    /** Vrai pour les types matrice. */
    val matrix: Boolean get() = this == MATRIX2 || this == MATRIX3

    /** Côté d'une matrice carrée (2 ou 3), 0 pour les autres types. */
    val dimension: Int
        get() = when (this) {
            MATRIX2 -> 2
            MATRIX3 -> 3
            else -> 0
        }
}

/** Nom de la propriété intégrée : toujours présente, non supprimable, de type entier non signé. */
const val AGE_PROPERTY: String = "age"

/**
 * Propriété spéciale « toutes » : une ligne « Propriétés » qui la porte applique son opération à
 * **toutes** les propriétés communes aux deux types (même nom, même type), `age` compris. C'est
 * l'héritage de plusieurs propriétés en une seule ligne ; les noms restent ceux du produit, donc
 * deux types qui ne partagent qu'une partie de leurs propriétés ne se copient que celle-là.
 */
const val ALL_PROPERTIES: String = "*"

/** Vrai pour une ligne qui vise toutes les propriétés communes. */
val PropertyTransfer.isAllProperties: Boolean get() = property == ALL_PROPERTIES

/** Âge d'un agent de ce type au moment où il apparaît (0 si le type n'existe pas). */
fun EntityModel.initialAgeOf(entityId: Int): Int = entityForId(entityId)?.initialAge ?: 0

/** Un nom de propriété : une lettre (ou `_`) puis des lettres, des chiffres ou `_`. */
val propertyNamePattern = Regex("[A-Za-z_][A-Za-z0-9_]*")

fun isPropertyName(name: String): Boolean = propertyNamePattern.matches(name)

/**
 * `to + from` ou `to - from`, composante par composante. Les types `bool` et `string` ne se
 * combinent pas : la valeur du produit est rendue inchangée (le diagnostic refuse l'opération).
 */
fun combinePropertyValues(from: PropertyValue, to: PropertyValue, add: Boolean): PropertyValue {
    fun one(a: Double, b: Double) = if (add) b + a else b - a
    return when {
        from is PropertyValue.Integer && to is PropertyValue.Integer ->
            PropertyValue.Integer(one(from.value.toDouble(), to.value.toDouble()).toInt())
        from is PropertyValue.Real && to is PropertyValue.Real -> PropertyValue.Real(one(from.value, to.value))
        from is PropertyValue.Integer && to is PropertyValue.Real -> PropertyValue.Real(one(from.value.toDouble(), to.value))
        from is PropertyValue.Real && to is PropertyValue.Integer -> PropertyValue.Real(one(from.value, to.value.toDouble()))
        from is PropertyValue.Vector && to is PropertyValue.Vector ->
            PropertyValue.Vector(to.components.mapIndexed { i, v -> one(from.components.getOrElse(i) { 0.0 }, v) })
        from is PropertyValue.Matrix && to is PropertyValue.Matrix &&
            from.rows == to.rows && from.cols == to.cols ->
            PropertyValue.Matrix(
                to.rows, to.cols,
                to.components.mapIndexed { i, v -> one(from.components.getOrElse(i) { 0.0 }, v) }
            )
        else -> to
    }
}

/** Valeur typée d'une propriété : valeur par défaut, et plus tard valeur lue ou écrite. */
/**
 * Valeur numérique d'une propriété, pour une somme sur tous les agents : un booléen compte 1 ou 0,
 * un vecteur sa première composante ; un texte n'est pas sommable et donne null.
 */
fun PropertyValue.numberOrNull(): Double? = when (this) {
    is PropertyValue.Real -> value
    is PropertyValue.Integer -> value.toDouble()
    is PropertyValue.Bool -> if (value) 1.0 else 0.0
    is PropertyValue.Vector -> x
    is PropertyValue.Matrix -> null
    is PropertyValue.Text -> null
}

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

    /** Matrice 2 x 2 ou 3 x 3, coefficients ligne par ligne. */
    data class Matrix(val rows: Int, val cols: Int, val components: List<Double>) : PropertyValue() {
        init {
            require(rows in 2..3 && cols in 2..3) { "a matrix has 2 or 3 rows and columns, got $rows x $cols" }
            require(components.size == rows * cols) {
                "a $rows x $cols matrix needs ${rows * cols} coefficients, got ${components.size}"
            }
        }
    }

    /**
     * Écriture lisible, celle que l'utilisateur retrouve dans l'éditeur. Les sous-classes sont des
     * `data class` : leur `toString()` l'emporte sur celui de la classe scellée, d'où cette
     * méthode explicite, seule façon d'obtenir la valeur seule (`2.5` et non `Real(value=2.5)`).
     */
    fun readableText(): String = when (this) {
        is Integer -> value.toString()
        is Bool -> value.toString()
        is Text -> value
        is Real -> if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString()
        } else value.toString()
        is Vector -> "vec${components.size}(${components.joinToString(", ")})"
        is Matrix -> components.chunked(cols).joinToString(", ", "[", "]") { row ->
            row.joinToString(", ", "[", "]")
        }
    }

    /** Écriture lisible, celle que l'utilisateur retrouve dans l'éditeur. */
    override fun toString(): String = readableText()
}

/** Opération appliquée à une propriété entre deux agents. */
@Serializable
enum class PropertyOperation {
    @SerialName("copy") COPY,
    @SerialName("transfer") TRANSFER,
    @SerialName("add") ADD,
    @SerialName("sub") SUB;

    /** Vrai pour les deux opérations qui calculent une valeur (elles refusent bool et string). */
    val arithmetic: Boolean get() = this == ADD || this == SUB

    /** Nom de l'opération tel qu'il s'écrit dans une action et s'affiche dans l'éditeur. */
    val label: String
        get() = when (this) {
            COPY -> "copy"
            TRANSFER -> "transfer"
            ADD -> "add"
            SUB -> "sub"
        }
}

/** Sens d'une ligne « Propriétés » : de quel côté se trouve la source de la valeur. */
@Serializable
enum class TransferSide {
    /** La valeur vient du réactif et va au produit (comportement historique). */
    @SerialName("reactive") REACTIVE,
    /** La valeur vient du produit et va au réactif. */
    @SerialName("product") PRODUCT;

    val other: TransferSide get() = if (this == REACTIVE) PRODUCT else REACTIVE
}

/**
 * Une ligne « Propriétés » d'un produit : quelle propriété, quelle opération, quel réactif source.
 *
 * La destination est le produit de la ligne (le produit principal du comportement, ou celui de
 * la réaction). [sourceReactive] suit la numérotation de `age(n)` : 1 = agent principal, 2 à N+1
 * = voisins des réactions.
 */
@Serializable
data class PropertyTransfer(
    val property: String = AGE_PROPERTY,
    val operation: PropertyOperation = PropertyOperation.COPY,
    val sourceReactive: Int = 1,
    /**
     * Ancienne direction « depuis le produit ». Elle n'est plus écrite : la valeur va toujours
     * du réactif vers le produit. Conservée pour relire les fichiers existants, signalée comme
     * problème dans l'éditeur.
     */
    @Deprecated("la valeur va toujours du réactif vers le produit")
    val source: TransferSide = TransferSide.REACTIVE,
    /**
     * Produit visé, dans la numérotation de `product(n)` : 1 = produit principal, 2 à M+1 =
     * produits des lignes de réaction. `-1` garde le produit de la ligne (cas par défaut).
     */
    val targetProduct: Int = -1
)

/** Identifiant du type d'agent du réactif [index] (1 = agent principal, 2 à N+1 = voisins). */
fun Behaviour.reactiveEntityId(index: Int): Int = when {
    index == 1 -> mainReactiveId
    index >= 2 -> reaction.getOrNull(index - 2)?.reactiveId ?: -1
    else -> -1
}

/** Nombre de réactifs du comportement : l'agent principal et les lignes de réaction. */
val Behaviour.reactiveCount: Int get() = reaction.size + 1

/**
 * Migration de l'ancienne forme « Avec l'âge de ».
 *
 * `sourceReactive` portait l'héritage d'âge d'un produit (0 = agent principal, k = k-ème voisin).
 * Il devient une ligne `copy("age", …)` dans [PropertyTransfer.transfers], avec la numérotation de
 * `age(n)` (1 = agent principal), et l'ancien champ repasse à -1. Un produit déjà migré, ou sans
 * héritage d'âge, n'est pas touché : la fonction est idempotente.
 */
fun Reaction.migrateAgeInheritance(): Reaction =
    if (sourceReactive < 0 || transfers.isNotEmpty()) this
    else copy(
        sourceReactive = -1,
        transfers = listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, sourceReactive + 1))
    )

fun Behaviour.migrateAgeInheritance(): Behaviour = copy(
    sourceReactive = -1,
    transfers = if (sourceReactive < 0 || transfers.isNotEmpty()) transfers
    else listOf(PropertyTransfer(AGE_PROPERTY, PropertyOperation.COPY, sourceReactive + 1)),
    reaction = reaction.map { it.migrateAgeInheritance() }
)

/** Applique la migration à tout le modèle ; rend le modèle inchangé s'il n'y a rien à migrer. */
fun EntityModel.migrateAgeInheritance(): EntityModel {
    val migrated = behaviours.map { it.migrateAgeInheritance() }
    return if (migrated == behaviours) this else copy(behaviours = migrated)
}

/**
 * Une propriété déclarée sur un type d'agent : un nom, un type, une valeur par défaut.
 *
 * La propriété `age` n'apparaît pas ici : elle est intégrée à tout type d'agent, de type `uint`,
 * et sa valeur par défaut est [Entity.initialAge].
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
        PropertyType.MATRIX2 -> readMatrix(trimmed, 2)?.let { PropertyValue.Matrix(2, 2, it) }
        PropertyType.MATRIX3 -> readMatrix(trimmed, 3)?.let { PropertyValue.Matrix(3, 3, it) }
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
        PropertyType.VECTOR2 -> "\"$text\" is not a vector of 2 numbers: write [x, y] or (x, y) (vec2(x, y) is also accepted)"
        PropertyType.VECTOR3 -> "\"$text\" is not a vector of 3 numbers: write [x, y, z] or (x, y, z) (vec3(x, y, z) is also accepted)"
        PropertyType.MATRIX2 -> "\"$text\" is not a 2 x 2 matrix: write [[a, b], [c, d]] or ((a, b), (c, d))"
        PropertyType.MATRIX3 -> "\"$text\" is not a 3 x 3 matrix: write [[a, b, c], [d, e, f], [g, h, i]] or ((a, b, c), (d, e, f), (g, h, i))"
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

/** `vec2(1, 2)`, `vec3(1, 2, 3)`, `[1, 2]`, `(1, 2)`, `1, 2` : exactement [arity] nombres. */
private fun readVector(text: String, arity: Int): List<Double>? {
    val wrapped = text.trim()
    val body = when {
        (wrapped.startsWith("vec$arity(", ignoreCase = true)) && wrapped.endsWith(')') ->
            wrapped.substring(wrapped.indexOf('(') + 1, wrapped.length - 1)
        (wrapped.startsWith('[') && wrapped.endsWith(']')) ||
            (wrapped.startsWith('(') && wrapped.endsWith(')')) ->
            wrapped.substring(1, wrapped.length - 1)
        else -> wrapped
    }
    val parts = body.split(',').map { it.trim() }
    if (parts.size != arity) return null
    val values = parts.map { readReal(it) ?: return null }
    return values
}

/**
 * Matrice [size] x [size] : `[[a, b], [c, d]]` ou `((a, b), (c, d))`. Les deux familles de
 * délimiteurs sont acceptées, ligne par ligne, avec exactement [size] lignes de [size] nombres.
 */
private fun readMatrix(text: String, size: Int): List<Double>? {
    val trimmed = text.trim()
    if (trimmed.length < 2) return null
    val open = trimmed.first()
    val close = trimmed.last()
    if ((open != '[' && open != '(') || (close != ']' && close != ')')) return null
    if ((open == '[') != (close == ']')) return null
    val inner = trimmed.substring(1, trimmed.length - 1).trim()
    if (inner.isEmpty()) return null
    val rows = splitTopLevelCommas(inner) ?: return null
    if (rows.size != size) return null
    val values = ArrayList<Double>(size * size)
    for (row in rows) {
        val parsed = readVector(row, size) ?: return null
        values.addAll(parsed)
    }
    return values
}

/** Découpe sur les virgules de profondeur zéro ; null si les délimiteurs sont mal appariés. */
private fun splitTopLevelCommas(text: String): List<String>? {
    val parts = ArrayList<String>()
    var depth = 0
    var start = 0
    var quote = false
    for (i in text.indices) {
        val c = text[i]
        if (quote) {
            if (c == '\\' && i + 1 < text.length) continue
            if (c == '"') quote = false
            continue
        }
        when (c) {
            '"' -> quote = true
            '[', '(' -> depth += 1
            ']', ')' -> {
                depth -= 1
                if (depth < 0) return null
            }
            ',' -> if (depth == 0) {
                parts.add(text.substring(start, i).trim())
                start = i + 1
            }
        }
    }
    if (depth != 0 || quote) return null
    parts.add(text.substring(start).trim())
    return parts
}
