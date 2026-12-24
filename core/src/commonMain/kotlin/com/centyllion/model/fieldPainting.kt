package com.centyllion.model

import kotlin.math.abs
import kotlin.math.sqrt

/** Forme de la brosse utilisée pour peindre un champ. */
enum class FieldBrushShape { Round, Square, Stencil, Point }

/** Effet d'une passe de brosse sur la valeur courante d'une case. */
enum class FieldPaintEffect { Replace, Add }

/**
 * Poids d'une case de la brosse, dans `[0, 1]`, pour un décalage `(dx, dy)` par rapport au centre.
 *
 * Ronde : profil radial sur le rayon `size / 2` (distance euclidienne). Carrée : même profil en
 * distance de Chebyshev. Point et Stencil : poids 1 (le masque du stencil est appliqué par la vue).
 * La dureté `h` règle la largeur du dégradé : `h = 1` donne un bord dur, `h = 0` un dégradé
 * linéaire du centre (1) jusqu'au bord (0).
 */
fun fieldBrushWeight(
    shape: FieldBrushShape,
    dx: Int,
    dy: Int,
    size: Int,
    hardness: Double
): Double {
    if (shape == FieldBrushShape.Point || shape == FieldBrushShape.Stencil) {
        return if (shape == FieldBrushShape.Point && (dx != 0 || dy != 0)) 0.0 else 1.0
    }
    val radius = size / 2
    if (radius <= 0) return if (dx == 0 && dy == 0) 1.0 else 0.0
    val d = when (shape) {
        FieldBrushShape.Round -> {
            val r2 = dx * dx + dy * dy
            if (r2 > radius * radius) return 0.0
            sqrt(r2.toDouble()) / radius
        }
        FieldBrushShape.Square -> maxOf(abs(dx), abs(dy)) / radius.toDouble()
        else -> 0.0
    }
    return fieldFalloffWeight(d, hardness)
}

/**
 * Profil de dureté pour une distance normalisée `d` (0 au centre, 1 au bord) : `hardness = 0`
 * donne un dégradé linéaire jusqu'à zéro au bord, `hardness = 1` un bord dur.
 */
fun fieldFalloffWeight(distance: Double, hardness: Double): Double {
    if (distance > 1.0 + 1e-9) return 0.0
    val h = hardness.coerceIn(0.0, 1.0)
    if (h >= 1.0 - 1e-9) return 1.0
    return ((1.0 - distance) / (1.0 - h)).coerceIn(0.0, 1.0)
}

/** Valeur d'une case après une passe de brosse (ou de remplissage) de poids [weight]. */
fun paintedFieldValue(
    current: Float,
    force: Double,
    weight: Double,
    effect: FieldPaintEffect,
    erasing: Boolean = false
): Float {
    val w = weight.coerceIn(0.0, 1.0)
    val f = force.coerceIn(0.0, 1.0)
    val v = when {
        erasing -> current + w * (minField.toDouble() - current)
        effect == FieldPaintEffect.Replace -> current + w * (f - current)
        else -> current + w * f
    }
    return v.coerceIn(minField.toDouble(), 1.0).toFloat()
}

/**
 * Remplissage 4-connexe depuis [startIndex] dans une grille `width × height` (première couche).
 * Une case dont [blocked] est vrai est un mur : elle n'est ni remplie ni traversée.
 * Sans mur, toutes les cases de la grille sont atteintes.
 */
fun floodFillCells(
    width: Int,
    height: Int,
    startIndex: Int,
    blocked: (Int) -> Boolean
): List<Int> {
    val size = width * height
    if (width <= 0 || height <= 0 || startIndex !in 0 until size || blocked(startIndex)) return emptyList()
    val seen = BooleanArray(size)
    val queue = IntArray(size)
    var head = 0
    var tail = 0
    queue[tail++] = startIndex
    seen[startIndex] = true
    while (head < tail) {
        val index = queue[head++]
        val y = index / width
        val x = index - y * width
        if (x > 0) {
            val next = index - 1
            if (!seen[next] && !blocked(next)) { seen[next] = true; queue[tail++] = next }
        }
        if (x + 1 < width) {
            val next = index + 1
            if (!seen[next] && !blocked(next)) { seen[next] = true; queue[tail++] = next }
        }
        if (y > 0) {
            val next = index - width
            if (!seen[next] && !blocked(next)) { seen[next] = true; queue[tail++] = next }
        }
        if (y + 1 < height) {
            val next = index + width
            if (!seen[next] && !blocked(next)) { seen[next] = true; queue[tail++] = next }
        }
    }
    return queue.copyOf(tail).toList()
}
