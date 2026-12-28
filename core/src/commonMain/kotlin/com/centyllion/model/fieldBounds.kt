package com.centyllion.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Domaine de valeur des champs : compatibilité historique, signé, ou libre. */
@Serializable
enum class FieldRange {
    /** Ancien domaine `[minField, 1]` : comportement par défaut des fichiers existants. */
    @SerialName("unit") UNIT,
    /** Domaine signé `[-1, 1]`. */
    @SerialName("symmetric") SYMMETRIC,
    /** Aucune borne de domaine. */
    @SerialName("free") FREE,
}

/** Contrainte de signe appliquée après chaque écriture d'un champ. */
@Serializable
enum class FieldSignConstraint {
    @SerialName("none") NONE,
    @SerialName("nonnegative") NON_NEGATIVE,
    @SerialName("positive") POSITIVE,
    @SerialName("nonpositive") NON_POSITIVE,
    @SerialName("negative") NEGATIVE,
}

/**
 * Valeur neutre d'un champ : le plancher historique pour le domaine `UNIT`, zéro pour les
 * domaines signé et libre. Sert à l'initialisation, à l'effacement et à la peinture gomme.
 */
fun Field.baseValue(): Float = if (range == FieldRange.UNIT) minField else 0f

/**
 * Projette [value] dans le domaine et la contrainte de signe du champ.
 *
 * [epsilon] est la valeur utilisée pour les inégalités strictes (`> 0` et `< 0`) ; elle est
 * réglable dans les paramètres du modèle (`SimulationSettings.fieldEpsilon`).
 */
fun Field.project(value: Float, epsilon: Float = minField): Float {
    if (!value.isFinite()) return baseValue()
    var projected = when (range) {
        FieldRange.UNIT -> value.coerceIn(minField, 1f)
        FieldRange.SYMMETRIC -> value.coerceIn(-1f, 1f)
        FieldRange.FREE -> value
    }
    val eps = if (epsilon.isFinite() && epsilon > 0f) epsilon else minField
    projected = when (sign) {
        FieldSignConstraint.NONE -> projected
        FieldSignConstraint.NON_NEGATIVE -> if (projected < 0f) 0f else projected
        FieldSignConstraint.POSITIVE -> if (projected <= 0f) eps else projected
        FieldSignConstraint.NON_POSITIVE -> if (projected > 0f) 0f else projected
        FieldSignConstraint.NEGATIVE -> if (projected >= 0f) -eps else projected
    }
    return projected
}

/** Vrai si [value] respecte déjà le domaine et la contrainte de signe du champ. */
fun Field.allows(value: Float): Boolean {
    if (!value.isFinite()) return false
    val inRange = when (range) {
        FieldRange.UNIT -> value >= 0f && value <= 1f
        FieldRange.SYMMETRIC -> value >= -1f && value <= 1f
        FieldRange.FREE -> true
    }
    if (!inRange) return false
    return when (sign) {
        FieldSignConstraint.NONE -> true
        FieldSignConstraint.NON_NEGATIVE -> value >= 0f
        FieldSignConstraint.POSITIVE -> value > 0f
        FieldSignConstraint.NON_POSITIVE -> value <= 0f
        FieldSignConstraint.NEGATIVE -> value < 0f
    }
}
