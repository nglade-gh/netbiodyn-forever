package com.centyllion.expression

import kotlin.math.*

/**
 * Registers `pi` and `e` constant.
 */
fun MutableMap<String, Value>.registerConstants() {
    put("pi", PI.toFloat().v)
    put("e", E.toFloat().v)
}

fun defaultConstants() = buildMap { registerConstants() }

fun MutableMap<String, (List<Value>) -> Value>.unaryFunction(name: String, block: (Value) -> Value) {
    put(name) {
        require(it.size == 1) { "Function '$name' only accept one parameter" }
        block(it.first())
    }
}

fun MutableMap<String, (List<Value>) -> Value>.function(name: String, block: (List<Value>) -> Value) {
    put(name, block)
}

/**
 * Registers math functions:
 *
 * - `abs(v)` for absolute value
 * - `cos(v)`, `sin(v)`, `tan(v)`, `acos(v)`, `asin(v)`, `atan(v)` for trigonometry
 * - `floor(v)`, `ceil(v)` and `round(v)` to round doubles
 * - `sum(v...)`, `avg(v...)`, `min(v...)`, `max(v...)` for sum, average, min and max
 * - `ln(x)`, `log(x, base)` for logs
 *
 */
fun MutableMap<String, (List<Value>) -> Value>.registerFunctions() {
    unaryFunction("abs") { it.abs() }

    unaryFunction("cos") { cos(it.float).v }
    unaryFunction("sin") { sin(it.float).v }
    unaryFunction("tan") { tan(it.float).v }
    unaryFunction("acos") { acos(it.float).v }
    unaryFunction("asin") { asin(it.float).v }
    unaryFunction("atan") { atan(it.float).v }

    unaryFunction("floor") { if (it is IntegerValue) it else floor(it.float).roundToInt().v }
    unaryFunction("ceil") { if (it is IntegerValue) it else ceil(it.float).roundToInt().v }
    unaryFunction("round") { if (it is IntegerValue) it else round(it.float).roundToInt().v }

    //function("avg") { values -> (values.sumOf { it.float }/values.size).v }
    //function("sum") { values -> (values.sumOf { it.float }).v }
    function("min") { values ->
        if (values.none { it !is IntegerValue }) values.filterIsInstance<IntegerValue>().minOf { it.value }.v
        else (values.minOf { it.float }).v
    }

    function("max") { values ->
        if (values.none { it !is IntegerValue }) values.filterIsInstance<IntegerValue>().maxOf { it.value }.v
        else (values.maxOf { it.float }).v
    }

    unaryFunction("ln") { ln(it.float).v }
    function("log") {
        require(it.size == 2) { "Function 'log' requires two parameters" }
        val x = it[0].float
        val base = it[1].float
        log(x, base).v
    }
}

/**
 * Encodage d'une chaîne en nombre, pour `asNumeric(texte, "encodage")`.
 *
 * - [Parse] : la chaîne entière est un nombre (`"12.5"` → 12,5) ; une chaîne qui n'en est pas un
 *   est une erreur, pour ne pas masquer une faute de frappe ;
 * - [Prefix] : le nombre en tête de chaîne (`"12abc"` → 12), 0 quand il n'y en a pas ;
 * - [Hash] : empreinte déterministe ramenée dans [0, 1) — c'est l'encodage à utiliser pour
 *   colorer des agents par une propriété de type chaîne (saturation) ;
 * - [Length] : longueur de la chaîne.
 */
enum class NumericEncoding(val key: String) {
    Parse("parse"), Prefix("prefix"), Hash("hash"), Whole("whole"), Length("length");

    companion object {
        fun of(key: String): NumericEncoding =
            entries.firstOrNull { it.key == key } ?: throw EvaluationException(
                "asNumeric: unknown encoding « $key » (expected \"parse\", \"prefix\", \"hash\", \"whole\" or \"length\")"
            )
    }
}

/**
 * Applique un [NumericEncoding] à un texte. C'est **la** conversion texte → nombre : la fonction
 * `asNumeric` et l'affichage par saturation s'en servent tous les deux, si bien qu'un encodage ne
 * peut pas diverger entre une formule et l'écran.
 */
fun NumericEncoding.applyTo(text: String): Double = when (this) {
    NumericEncoding.Parse -> text.trim().toDoubleOrNull() ?: throw EvaluationException(
        "asNumeric: « $text » is not a number (use \"prefix\" to read the leading number)"
    )

    NumericEncoding.Prefix -> {
        val match = Regex("^[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)").find(text.trim())
        match?.value?.toDoubleOrNull() ?: 0.0
    }

    // FNV-1a 32 bits, ramené dans [0, 1) : stable d'une exécution à l'autre
    NumericEncoding.Hash -> {
        var hash = 2166136261u
        for (character in text) {
            hash = hash xor character.code.toUInt()
            hash *= 16777619u
        }
        hash.toDouble() / 4294967296.0
    }

    // empreinte FNV-1a 32 bits **non normalisée** : un entier de 0 à 4 294 967 295. C'est
    // l'encodage « texte entier » de l'affichage, qui doit varier d'un texte à l'autre sans être
    // ramené dans [0, 1) comme « hash »
    NumericEncoding.Whole -> {
        var hash = 2166136261u
        for (character in text) {
            hash = hash xor character.code.toUInt()
            hash *= 16777619u
        }
        hash.toDouble()
    }

    NumericEncoding.Length -> text.length.toDouble()
}

/** Texte d'un [Value], tel qu'il s'écrit dans une concaténation. */
private fun Value.text(): String = when (this) {
    is StringValue -> value
    is IntegerValue -> value.toString()
    is FloatValue -> value.toString()
    is BooleanValue -> value.toString()
    // un vecteur s'écrit comme il s'affiche : (1.0, 2.0)
    is VectorValue -> toString()
    is MatrixValue -> toString()
}

/** Entier demandé par une fonction de texte : refus explicite d'un nombre décimal. */
private fun Value.wholeArgument(function: String, label: String): Int {
    val amount = float
    if (amount != floor(amount)) throw EvaluationException(
        "$function: $label must be a whole number, got $amount"
    )
    return amount.toInt()
}

/** Fonctions de texte, de booléens et de conversion nombre ↔ chaîne. */
fun MutableMap<String, (List<Value>) -> Value>.registerTextFunctions() {
    // --- booléens : les opérateurs && et || existent, xor non
    function("and") { values ->
        require(values.size == 2) { "Function 'and' requires two parameters" }
        (values[0].boolean && values[1].boolean).v
    }

    function("or") { values ->
        require(values.size == 2) { "Function 'or' requires two parameters" }
        (values[0].boolean || values[1].boolean).v
    }

    function("xor") { values ->
        require(values.size == 2) { "Function 'xor' requires two parameters" }
        (values[0].boolean xor values[1].boolean).v
    }

    unaryFunction("not") { (!it.boolean).v }

    // --- vecteurs : produits scalaire et vectoriel
    /**
     * `dot(a, b)` : produit scalaire de deux vecteurs de même dimension, un nombre.
     *
     * `sum(ai * bi)`. Pour deux vecteurs de deux ou trois composantes.
     */
    function("dot") { values ->
        require(values.size == 2) { "Function 'dot' requires two parameters" }
        val left = values[0]
        val right = values[1]
        if (left !is VectorValue || right !is VectorValue) throw EvaluationException(
            "dot expects two vectors, got ${if (left is VectorValue) "a vector" else left} and " +
                "${if (right is VectorValue) "a vector" else right}"
        )
        if (left.components.size != right.components.size) throw EvaluationException(
            "dot: a vector of ${left.components.size} components and one of " +
                "${right.components.size}"
        )
        left.components.indices.sumOf { (left.components[it] * right.components[it]).toDouble() }
            .toFloat().v
    }

    /**
     * `cross(a, b)` : produit vectoriel de deux vecteurs **à trois composantes**, un vecteur.
     *
     * `(a2*b3 - a3*b2, a3*b1 - a1*b3, a1*b2 - a2*b1)`. En deux dimensions, le produit vectoriel
     * n'existe pas : le message le dit plutôt que de rendre un vecteur à deux composantes faux.
     */
    function("cross") { values ->
        require(values.size == 2) { "Function 'cross' requires two parameters" }
        val left = values[0]
        val right = values[1]
        if (left !is VectorValue || right !is VectorValue) throw EvaluationException(
            "cross expects two vectors"
        )
        if (left.components.size != 3 || right.components.size != 3) throw EvaluationException(
            "cross: the vector product needs two three-component vectors, got " +
                "${left.components.size} and ${right.components.size} components"
        )
        val a = left.components
        val b = right.components
        VectorValue(
            listOf(
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0],
            )
        )
    }

    /** `transpose(m)` : transposée d'une matrice. */
    unaryFunction("transpose") { value ->
        if (value !is MatrixValue) throw EvaluationException("transpose expects a matrix")
        MatrixMath.transpose(value)
    }

    /** `det(m)` : déterminant d'une matrice carrée. */
    unaryFunction("det") { value ->
        if (value !is MatrixValue) throw EvaluationException("det expects a matrix")
        MatrixMath.determinant(value).toFloat().v
    }

    /** `inverse(m)` : inverse d'une matrice carrée inversible. */
    unaryFunction("inverse") { value ->
        if (value !is MatrixValue) throw EvaluationException("inverse expects a matrix")
        MatrixMath.inverse(value)
    }

    // --- chaînes : extraction, insertion, concaténation
    val substring: (List<Value>) -> Value = { values ->
        if (values.size < 2 || values.size > 3)
            throw EvaluationException("subStr: expected subStr(text, start[, length])")
        val text = values[0].text()
        // 1-based comme R : subStr("abcdef", 2, 3) donne « bcd »
        val start = values[1].wholeArgument("subStr", "start").coerceIn(1, text.length + 1)
        val length = if (values.size == 3)
            values[2].wholeArgument("subStr", "length").coerceAtLeast(0)
        else text.length - start + 1
        val from = start - 1
        val to = (from + length).coerceAtMost(text.length)
        StringValue(if (from >= text.length) "" else text.substring(from, to))
    }
    function("subStr", substring)
    // même fonction sous le nom de R et de nombreux langages
    function("extract", substring)

    function("insert") { values ->
        require(values.size == 3) { "Function 'insert' requires three parameters: insert(text, position, added)" }
        val text = values[0].text()
        val position = values[1].wholeArgument("insert", "position").coerceIn(1, text.length + 1)
        StringValue(text.substring(0, position - 1) + values[2].text() + text.substring(position - 1))
    }

    /** `length(texte)` : nombre de caractères. */
    unaryFunction("length") { it.text().length.v }

    /**
     * `texte[i]` : le i-ème caractère, à partir de 1. Hors bornes, la chaîne vide — une case
     * manquante ne doit pas arrêter une simulation.
     */
    function("elementAt") { values ->
        require(values.size == 2) { "Function 'elementAt' requires two parameters: text, index" }
        val text = values[0].text()
        val index = values[1].wholeArgument("elementAt", "index")
        if (index < 1 || index > text.length) StringValue("") else StringValue(text[index - 1].toString())
    }

    /**
     * `add(a, b)` : somme de deux nombres, concaténation dès qu'un opérande est une chaîne —
     * même résultat que l'opérateur `+`, sous une forme fonctionnelle.
     */
    function("add") { values ->
        require(values.size == 2) { "Function 'add' requires two parameters" }
        val left = values[0]
        val right = values[1]
        if (left is StringValue || right is StringValue) StringValue(left.text() + right.text())
        else left.plus(right)
    }

    // --- conversion chaîne -> nombre
    val asNumeric: (List<Value>) -> Value = { values ->
        if (values.isEmpty() || values.size > 2)
            throw EvaluationException("asNumeric: expected asNumeric(text[, encoding])")
        val text = values[0].text()
        val encoding = if (values.size == 2) {
            val mode = values[1]
            if (mode !is StringValue) throw EvaluationException(
                "asNumeric: encoding must be a string, e.g. asNumeric(code, \"hash\")"
            )
            NumericEncoding.of(mode.value)
        } else NumericEncoding.Parse

        encoding.applyTo(text).toFloat().v
    }
    function("asNumeric", asNumeric)
    // R écrit as.numeric : le point est accepté dans les noms de fonction
    function("as.numeric", asNumeric)
}

fun defaultFunctions() = buildMap {
    registerFunctions()
    registerTextFunctions()
}
