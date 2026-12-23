package com.centyllion.model

import kotlin.math.roundToInt

/**
 * Palettes used by the normalized field rendering ("Render" mode of the simulation view).
 *
 * Each palette is a list of RGB anchors (`0xRRGGBB`), interpolated linearly. The values are
 * perceptual ramps chosen so that weak variations of a field remain readable once its values
 * are stretched between their current minimum and maximum.
 */
enum class FieldPalette(val label: String, private val anchors: List<Int>) {
    VIRIDIS("Viridis", listOf(
        0x440154, 0x482878, 0x3E4A89, 0x31688E, 0x26828E,
        0x1F9E89, 0x35B779, 0x6DCD59, 0xB4DE2C, 0xFDE725
    )),
    MAGMA("Magma", listOf(
        0x000004, 0x1C1044, 0x4F127B, 0x812581, 0xB5367A,
        0xE55064, 0xFB8761, 0xFEC287, 0xFCFDBF
    )),
    INFERNO("Inferno", listOf(
        0x000004, 0x1B0C41, 0x4A0C6B, 0x781C6D, 0xA52C60,
        0xCF4446, 0xED6925, 0xFB9B06, 0xFCFFA4
    )),
    GREYSCALE("Greyscale", listOf(0x000000, 0xFFFFFF));

    companion object {
        /** Palette whose label matches [label] (case-insensitive), Viridis when absent or unknown. */
        fun fromLabel(label: String?): FieldPalette =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: VIRIDIS
    }

    /** RGB colour at [ratio] in 0..1, linearly interpolated between the anchors. */
    fun colorAt(ratio: Double): Int {
        if (anchors.isEmpty()) return 0
        if (anchors.size == 1) return anchors[0]
        val t = ratio.coerceIn(0.0, 1.0) * (anchors.size - 1)
        val index = t.toInt().coerceIn(0, anchors.size - 2)
        val fraction = t - index
        val low = anchors[index]
        val high = anchors[index + 1]
        val r = lerpChannel((low ushr 16) and 0xff, (high ushr 16) and 0xff, fraction)
        val g = lerpChannel((low ushr 8) and 0xff, (high ushr 8) and 0xff, fraction)
        val b = lerpChannel(low and 0xff, high and 0xff, fraction)
        return (r shl 16) or (g shl 8) or b
    }

    private fun lerpChannel(from: Int, to: Int, fraction: Double): Int =
        (from + (to - from) * fraction).roundToInt().coerceIn(0, 255)
}

/**
 * Normalizes a field value between [min] and [max] to the 0..1 ratio used by a [FieldPalette].
 * A constant field has no variation: it maps to the low end of the palette (0).
 */
fun normalizeFieldValue(value: Float, min: Float, max: Float): Double {
    if (!value.isFinite() || !min.isFinite() || !max.isFinite() || max <= min) return 0.0
    return ((value - min) / (max - min)).toDouble().coerceIn(0.0, 1.0)
}
