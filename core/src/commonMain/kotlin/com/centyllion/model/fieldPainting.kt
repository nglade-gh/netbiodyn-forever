package com.centyllion.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Forme de la brosse utilisée pour peindre un champ. */
enum class FieldBrushShape { Round, Square, Stencil, Point }

/** Forme géométrique d'une méta-action de peinture de champ. */
enum class FieldPaintShape { Point, Line, Rect, Circle, World }

/** Effet d'une méta-action de peinture : remplacer, ajouter, ou gommer (ramener au minimum). */
enum class FieldPaintMode { Replace, Add, Erase }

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
    erasing: Boolean = false,
    baseValue: Float = minField,
    project: (Float) -> Float = { it.coerceIn(minField, 1f) }
): Float {
    val w = weight.coerceIn(0.0, 1.0)
    val f = if (force.isFinite()) force.toFloat() else 0f
    val v = when {
        erasing -> current + w * (baseValue - current)
        effect == FieldPaintEffect.Replace -> current + w * (f - current)
        else -> current + w * f
    }
    return project(v.toFloat())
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

/**
 * Poids par case d'une forme de peinture de champ, dans `[0, 1]`, pour les méta-actions et les
 * outils de dessin (mêmes formules que la vue).
 *
 * - `Point` : tampon rond de diamètre `size` centré sur `(x1, y1)`.
 * - `Line` : cellules Bresenham de `(x1, y1)` à `(x2, y2)`, chacune tamponnée par la brosse ronde
 *   de diamètre `size` (l'union des tampons donne l'épaisseur).
 * - `Rect` : rectangle `(x1, y1)-(x2, y2)`, plein avec dégradé de dureté ou contour (`fill = false`).
 * - `Circle` : disque de centre `(x1, y1)` et de rayon `x2`, plein avec dégradé radial ou contour.
 * - `World` : grille entière, plein ou contour (`fill = false`).
 *
 * Une case hors grille est ignorée (coordonnées absolues, jamais repliées). Les poids qui se
 * recouvrent sont combinés par le maximum, comme un seul geste de brosse.
 */
fun fieldShapeWeights(
    width: Int,
    height: Int,
    shape: FieldPaintShape,
    x1: Int,
    y1: Int,
    x2: Int,
    y2: Int,
    size: Int,
    hardness: Double,
    fill: Boolean
): Map<Int, Double> {
    if (width <= 0 || height <= 0) return emptyMap()
    val weights = LinkedHashMap<Int, Double>()
    fun put(i: Int, j: Int, weight: Double) {
        if (weight <= 0.0 || i !in 0 until width || j !in 0 until height) return
        val index = j * width + i
        if (weight > (weights[index] ?: 0.0)) weights[index] = weight
    }
    fun stampRound(cx: Int, cy: Int) {
        val brushSize = size.coerceAtLeast(1)
        val radius = brushSize / 2
        for (dy in -radius..radius) for (dx in -radius..radius) {
            val weight = fieldBrushWeight(FieldBrushShape.Round, dx, dy, brushSize, hardness)
            if (weight > 0.0) put(cx + dx, cy + dy, weight)
        }
    }
    when (shape) {
        FieldPaintShape.Point -> stampRound(x1, y1)
        FieldPaintShape.Line -> {
            // Bresenham complet, extrémités incluses et pente exacte dans les huit octants.
            var cx = x1
            var cy = y1
            val dx = abs(x2 - x1)
            val dy = -abs(y2 - y1)
            val sx = if (x1 < x2) 1 else -1
            val sy = if (y1 < y2) 1 else -1
            var err = dx + dy
            while (true) {
                stampRound(cx, cy)
                if (cx == x2 && cy == y2) break
                val e2 = 2 * err
                if (e2 >= dy) { err += dy; cx += sx }
                if (e2 <= dx) { err += dx; cy += sy }
            }
        }
        FieldPaintShape.Rect, FieldPaintShape.World -> {
            val left = if (shape == FieldPaintShape.World) 0 else min(x1, x2)
            val right = if (shape == FieldPaintShape.World) width - 1 else max(x1, x2)
            val top = if (shape == FieldPaintShape.World) 0 else min(y1, y2)
            val bottom = if (shape == FieldPaintShape.World) height - 1 else max(y1, y2)
            // Coordinates stay absolute: a rectangle partly or wholly outside the grid keeps its
            // real edges, so its outside cells are dropped instead of being clamped onto the
            // border (which would draw a false line along the grid edge).
            if (right >= 0 && left < width && bottom >= 0 && top < height) {
                val cx = (left + right) / 2.0
                val cy = (top + bottom) / 2.0
                val halfW = max(1.0, (right - left) / 2.0)
                val halfH = max(1.0, (bottom - top) / 2.0)
                for (j in max(0, top)..min(height - 1, bottom)) {
                    for (i in max(0, left)..min(width - 1, right)) {
                        val border = i == left || i == right || j == top || j == bottom
                        if (!fill && !border) continue
                        val weight = if (fill) {
                            val d = max(abs((i - cx) / halfW), abs((j - cy) / halfH))
                            fieldFalloffWeight(d, hardness)
                        } else 1.0
                        put(i, j, weight)
                    }
                }
            }
        }
        FieldPaintShape.Circle -> {
            val radius = x2
            circleRows(x1, y1, radius, fill).forEachCell(width, height) { i, j ->
                val weight = if (fill && radius > 0) {
                    val d = sqrt(((i - x1) * (i - x1) + (j - y1) * (j - y1)).toDouble()) / radius
                    fieldFalloffWeight(d, hardness)
                } else 1.0
                put(i, j, weight)
            }
        }
    }
    return weights
}
