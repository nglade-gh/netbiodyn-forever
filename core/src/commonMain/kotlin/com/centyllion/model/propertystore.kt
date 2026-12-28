package com.centyllion.model

/**
 * Valeurs d'une propriété déclarée, une par case.
 *
 * Comme les âges (`Simulator.ages`), les valeurs sont portées par la **case** : un agent n'a pas
 * d'identité propre dans le moteur, il est identifié par son indice de grille, et tout déplacement
 * transporte ses valeurs. Un second jeu de tampons sert à la mise à jour parallèle : on écrit
 * dans `next`, on lit dans `current`, et les deux sont échangés à la fin du pas.
 *
 * Seul le tableau du type de la propriété est alloué ; les autres sont vides. Les valeurs sont
 * remises à la valeur par défaut du type de l'agent à chaque apparition ([reset]).
 */
class PropertyStore(val type: PropertyType, val cells: Int) {

    private var ints = IntArray(if (type.integer) cells else 0)
    private var reals = DoubleArray(
        if (type == PropertyType.DOUBLE || type == PropertyType.POSITIVE_DOUBLE || type.arity > 1) {
            cells * type.arity
        } else 0
    )
    private var bools = BooleanArray(if (type == PropertyType.BOOL) cells else 0)
    private var texts = arrayOfNulls<String>(if (type == PropertyType.STRING) cells else 0)

    private var nextInts = ints.copyOf()
    private var nextReals = reals.copyOf()
    private var nextBools = bools.copyOf()
    private var nextTexts = texts.copyOf()

    /** Vrai quand aucun agent du modèle ne porte cette propriété : rien n'est alloué. */
    val isEmpty: Boolean get() = ints.isEmpty() && reals.isEmpty() && bools.isEmpty() && texts.isEmpty()

    /** Vrai pour un scalaire réel : accès direct sans allouer de [PropertyValue]. */
    val isRealDouble: Boolean
        get() = type == PropertyType.DOUBLE || type == PropertyType.POSITIVE_DOUBLE

    /** Lecture directe d'un scalaire réel (même valeur que `get`, sans boîte). */
    fun doubleAt(index: Int, readNext: Boolean = false): Double {
        if (index < 0 || index >= cells) return 0.0
        return (if (readNext) nextReals else reals)[index]
    }

    /** Écriture directe d'un scalaire réel, avec la même coercition que `set`. */
    fun setDoubleAt(index: Int, value: Double, writeNext: Boolean = false) {
        if (index < 0 || index >= cells) return
        (if (writeNext) nextReals else reals)[index] = coerceReal(value)
    }

    // --- lecture / écriture -----------------------------------------------------------------

    fun get(index: Int, readNext: Boolean = false): PropertyValue? = when {
        index < 0 || index >= cells -> null
        type.integer -> PropertyValue.Integer((if (readNext) nextInts else ints)[index])
        type == PropertyType.BOOL -> PropertyValue.Bool((if (readNext) nextBools else bools)[index])
        type == PropertyType.STRING -> PropertyValue.Text((if (readNext) nextTexts else texts)[index] ?: "")
        type.matrix -> {
            val array = if (readNext) nextReals else reals
            val base = index * type.arity
            PropertyValue.Matrix(type.dimension, type.dimension, List(type.arity) { array[base + it] })
        }
        type.arity > 1 -> {
            val array = if (readNext) nextReals else reals
            val base = index * type.arity
            PropertyValue.Vector(List(type.arity) { array[base + it] })
        }
        else -> PropertyValue.Real((if (readNext) nextReals else reals)[index])
    }

    fun set(index: Int, value: PropertyValue, writeNext: Boolean = false) {
        if (index < 0 || index >= cells) return
        when {
            type.integer && value is PropertyValue.Integer ->
                (if (writeNext) nextInts else ints)[index] = coerce(value.value.toDouble())
            type.integer && value is PropertyValue.Real ->
                (if (writeNext) nextInts else ints)[index] = coerce(value.value)
            type == PropertyType.BOOL && value is PropertyValue.Bool ->
                (if (writeNext) nextBools else bools)[index] = value.value
            type == PropertyType.STRING && value is PropertyValue.Text ->
                (if (writeNext) nextTexts else texts)[index] = value.value
            type.matrix && value is PropertyValue.Matrix && value.rows == type.dimension && value.cols == type.dimension -> {
                val array = if (writeNext) nextReals else reals
                val base = index * type.arity
                for (component in 0 until type.arity) array[base + component] = value.components.getOrElse(component) { 0.0 }
            }
            type.arity > 1 && value is PropertyValue.Vector -> {
                val array = if (writeNext) nextReals else reals
                val base = index * type.arity
                for (component in 0 until type.arity) array[base + component] = value.components.getOrElse(component) { 0.0 }
            }
            (type == PropertyType.DOUBLE || type == PropertyType.POSITIVE_DOUBLE) && value is PropertyValue.Real ->
                (if (writeNext) nextReals else reals)[index] = coerceReal(value.value)
            // un entier s'écrit dans un double (une formule entière peut alimenter une propriété réelle)
            (type == PropertyType.DOUBLE || type == PropertyType.POSITIVE_DOUBLE) && value is PropertyValue.Integer ->
                (if (writeNext) nextReals else reals)[index] = coerceReal(value.value.toDouble())
            // un type qui ne correspond pas ne s'écrit pas : le diagnostic l'a déjà signalé
        }
    }

    /** Remet la case [index] à [default] (l'apparition d'un agent). */
    fun reset(index: Int, default: PropertyValue, writeNext: Boolean = false) = set(index, default, writeNext)

    /** Recopie toutes les valeurs de [from] en [to] (déplacement, transformation). */
    fun copyValues(from: Int, to: Int, writeNext: Boolean = false) {
        if (from < 0 || to < 0 || from >= cells || to >= cells) return
        val target = if (writeNext) nextInts else ints
        if (target.isNotEmpty()) target[to] = target[from]
        val targetReals = if (writeNext) nextReals else reals
        if (targetReals.isNotEmpty()) {
            val arity = maxOf(type.arity, 1)
            for (component in 0 until arity) {
                targetReals[to * arity + component] = targetReals[from * arity + component]
            }
        }
        val targetBools = if (writeNext) nextBools else bools
        if (targetBools.isNotEmpty()) targetBools[to] = targetBools[from]
        val targetTexts = if (writeNext) nextTexts else texts
        if (targetTexts.isNotEmpty()) targetTexts[to] = targetTexts[from]
    }

    /**
     * Copie la valeur **courante** de [from] dans le tampon suivant de [to].
     *
     * Pendant un pas parallèle, `copyValues(..., writeNext = true)` lit et écrit le même tampon :
     * une case déjà modifiée ce pas-ci par un autre agent fournissait alors une valeur qui ne lui
     * appartenait plus (une proie héritait de la masse d'un prédateur voisin). Ici la lecture se
     * fait toujours dans l'état du début du pas.
     */
    fun copyCurrentToNext(from: Int, to: Int) {
        if (from < 0 || to < 0 || from >= cells || to >= cells) return
        if (nextInts.isNotEmpty()) nextInts[to] = ints[from]
        if (nextReals.isNotEmpty()) {
            val arity = maxOf(type.arity, 1)
            for (component in 0 until arity) {
                nextReals[to * arity + component] = reals[from * arity + component]
            }
        }
        if (nextBools.isNotEmpty()) nextBools[to] = bools[from]
        if (nextTexts.isNotEmpty()) nextTexts[to] = texts[from]
    }

    /** Échange les valeurs de deux cases. */
    fun swapValues(a: Int, b: Int, writeNext: Boolean = false) {
        if (a < 0 || b < 0 || a >= cells || b >= cells) return
        val target = if (writeNext) nextInts else ints
        if (target.isNotEmpty()) { val tmp = target[a]; target[a] = target[b]; target[b] = tmp }
        val targetReals = if (writeNext) nextReals else reals
        if (targetReals.isNotEmpty()) {
            val arity = maxOf(type.arity, 1)
            for (component in 0 until arity) {
                val tmp = targetReals[a * arity + component]
                targetReals[a * arity + component] = targetReals[b * arity + component]
                targetReals[b * arity + component] = tmp
            }
        }
        val targetBools = if (writeNext) nextBools else bools
        if (targetBools.isNotEmpty()) { val tmp = targetBools[a]; targetBools[a] = targetBools[b]; targetBools[b] = tmp }
        val targetTexts = if (writeNext) nextTexts else texts
        if (targetTexts.isNotEmpty()) { val tmp = targetTexts[a]; targetTexts[a] = targetTexts[b]; targetTexts[b] = tmp }
    }

    // --- tampons du mode parallèle ----------------------------------------------------------

    /** Recopie l'état courant dans le tampon suivant, au début d'un pas. */
    fun copyToNext() {
        if (ints.isNotEmpty()) ints.copyInto(nextInts)
        if (reals.isNotEmpty()) reals.copyInto(nextReals)
        if (bools.isNotEmpty()) bools.copyInto(nextBools)
        if (texts.isNotEmpty()) texts.copyInto(nextTexts)
    }

    /** Échange les deux tampons, à la fin d'un pas. */
    fun swapBuffers() {
        var swap = ints; ints = nextInts; nextInts = swap
        var realsSwap = reals; reals = nextReals; nextReals = realsSwap
        var boolsSwap = bools; bools = nextBools; nextBools = boolsSwap
        var textsSwap = texts; texts = nextTexts; nextTexts = textsSwap
    }

    /** Valeur écrite dans les deux tampons (réinitialisation complète). */
    fun setEverywhere(index: Int, value: PropertyValue) {
        set(index, value, writeNext = false)
        set(index, value, writeNext = true)
    }

    private fun coerce(value: Double): Int = when {
        type == PropertyType.UINT -> value.toInt().coerceAtLeast(0)
        else -> value.toInt()
    }

    private fun coerceReal(value: Double): Double =
        if (type == PropertyType.POSITIVE_DOUBLE) value.coerceAtLeast(0.0) else value
}
