package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonClassDiscriminator

/**
 * Géométries — voir `GEOMETRY.md`.
 *
 * Une géométrie est un élément de modèle composé de **boundaries** éditables : chacune est un
 * masque de cases (mêmes formes que les mesures) plus une table de cibles qui dit ce qui traverse
 * la frontière ou ce qui y est bloqué. Un type fermé ne peut ni entrer sur une case-frontière ni
 * en sortir — un agent qui s'y trouve déjà y reste immobile ; un type ouvert la traverse ; les
 * champs y voient une paroi (Neumann, transparente ou valeur imposée).
 */

/** État d'un champ sur une case-frontière (GEOMETRY.md §1). */
@Serializable
enum class BoundaryFieldMode {
    /** Aucun flux entre la case-frontière et ses voisines. */
    @SerialName("n") NEUMANN,

    /** La case se comporte comme une case ordinaire : le champ la traverse. */
    @SerialName("t") TRANSPARENT,

    /** La case est un ghost maintenu à la valeur imposée. */
    @SerialName("d") DIRICHLET,
}

/** Ce qu'une boundary fait d'un agent ou d'un champ. Absent de la table : la règle par défaut. */
@Serializable
@JsonClassDiscriminator("type")
sealed class BoundaryTarget {
    /** Un type d'agent (ou tous, `grain` nul) : il passe (`open`) ou il est bloqué. */
    @Serializable
    @SerialName("agent")
    data class Agent(val grain: Int? = null, val open: Boolean = false) : BoundaryTarget()

    /** Un champ (ou tous, `field` nul) : son état sur la case-frontière. */
    @Serializable
    @SerialName("field")
    data class Field(
        val field: Int? = null,
        val mode: BoundaryFieldMode = BoundaryFieldMode.NEUMANN,
        val value: Double? = null,
    ) : BoundaryTarget()
}

/**
 * Une boundary : un masque de cases et sa table de cibles. Ce qui n'est pas nommé dans [targets]
 * reçoit la règle par défaut : imperméable, des deux côtés (GEOMETRY.md §1).
 */
@Serializable
data class Boundary(
    /** Nom court, pour reconnaître l'entrée dans la géométrie ; vide accepté. */
    val name: String = "",
    val shapes: List<MeasureShape> = emptyList(),
    val targets: List<BoundaryTarget> = emptyList(),
) {
    /** Nom affiché au diagnostic : le nom, ou « ? » pour une entrée anonyme. */
    val label: String get() = name.ifBlank { "?" }

    // caches de calcul : jamais écrits dans le fichier (propriétés à champ de stockage, donc
    // sérialisées par kotlinx.serialization si elles ne sont pas @Transient)
    @Transient private var designWidth = -1
    @Transient private var designHeight = -1
    @Transient private var designMaskCache: BooleanArray? = null

    /**
     * Masque propre de la boundary : repli ordonné de ses formes (ADD pose la case, SUB la
     * retire), mis en cache. Le masque effectif de la géométrie les replie toutes (§ mask).
     */
    fun designMask(width: Int, height: Int): BooleanArray {
        if (width == designWidth && height == designHeight) designMaskCache?.let { return it }
        val mask = BooleanArray(width * height)
        for (shape in shapes) {
            val captured = shape.mode == MeasureShapeMode.ADD
            shape.forEachCell(width, height) { index -> mask[index] = captured }
        }
        designWidth = width
        designHeight = height
        designMaskCache = mask
        return mask
    }

    /**
     * Ce que la boundary fait du type d'agent [grainId] : la dernière cible d'agent qui le
     * nomme l'emporte ; sans cible correspondante, il est bloqué.
     */
    fun agentBlocked(grainId: Int): Boolean {
        var blocked = true
        for (target in targets) {
            if (target !is BoundaryTarget.Agent) continue
            if (target.grain == null || target.grain == grainId) blocked = !target.open
        }
        return blocked
    }

    /** L'état du champ [fieldId] sur la case-frontière : la dernière cible qui le nomme l'emporte. */
    fun fieldState(fieldId: Int): Pair<BoundaryFieldMode, Double> {
        var mode = BoundaryFieldMode.NEUMANN
        var value = 0.0
        for (target in targets) {
            if (target !is BoundaryTarget.Field) continue
            if (target.field == null || target.field == fieldId) {
                mode = target.mode
                value = target.value ?: 0.0
            }
        }
        return mode to value
    }
}

/**
 * Une géométrie : un identifiant, un nom, et ses boundaries dans l'ordre de priorité (la dernière
 * qui couvre une case l'emporte). `enabled` la désactive toute entière : ses cases redeviennent
 * ordinaires.
 */
@Serializable
data class Geometry(
    val id: Int = 0,
    override val name: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) override val description: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    val boundaries: List<Boundary> = emptyList(),
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /** Nom affiché dans l'explorateur : le nom, ou à défaut le numéro. */
    val label: String get() = name.ifBlank { "Geometry $id" }

    /**
     * Masque effectif de la géométrie : repli ordonné des formes de toutes ses boundaries, dans
     * l'ordre (boundaries puis formes). ADD donne la case à sa boundary, SUB la retire de la
     * géométrie — y compris depuis une boundary ultérieure qui ne porte qu'elle : un disque en
     * retrait perce un trou dans un rectangle plein. La priorité entre géométries est résolue
     * par le simulateur, qui construit la table des cases une fois pour toutes.
     */
    fun mask(width: Int, height: Int): BooleanArray {
        val result = BooleanArray(width * height)
        for (boundary in boundaries) for (shape in boundary.shapes) {
            val captured = shape.mode == MeasureShapeMode.ADD
            shape.forEachCell(width, height) { index -> result[index] = captured }
        }
        return result
    }
}
