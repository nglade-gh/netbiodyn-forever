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
 * Une géométrie est un élément de modèle fait d'un **masque** de cases (mêmes formes que les
 * mesures : point, ligne, stencil, rectangle, cercle, Add/Sub dans l'ordre) et d'une **table de
 * cibles** valable pour tout son masque : ce qu'elle fait des agents (par type, ou tous) et des
 * champs (par champ, ou tous). Un type fermé ne peut ni entrer sur une case-frontière ni en sortir
 * — un agent qui s'y trouve déjà y reste immobile ; un type ouvert la traverse ; les champs y
 * voient une paroi (Neumann, transparente ou valeur imposée). Pour des comportements différents
 * selon l'endroit, on pose plusieurs géométries : la plus basse dans l'explorateur l'emporte là où
 * elles se recouvrent.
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

/**
 * Ce que la géométrie fait d'un type d'agent ou d'un champ. Dans la table, la dernière cible
 * nommée qui correspond l'emporte ; ce qui n'est pas nommé reçoit la règle par défaut
 * (imperméable des deux côtés).
 *
 * Une cible peut porter un **prédicat** facultatif (formule booléenne, vide = aucun) : la cible
 * ne correspond alors qu'aux agents / aux cases où il est vrai (GEOMETRY.md §3). Pour un agent,
 * la formule se lit sur la case où il se tient (`get("masse") < 20 && get("age") > 10`) ; pour un
 * champ, sur la case-frontière (`field(0) > 0.66`). Les prédicats sont évalués par le simulateur.
 */
@Serializable
@JsonClassDiscriminator("type")
sealed class BoundaryTarget {
    /** Un type d'agent (ou tous, `entity` nul) : il passe (`open`) ou il est bloqué. */
    @Serializable
    @SerialName("agent")
    data class Agent(
        @SerialName("grain") val entity: Int? = null,
        val open: Boolean = false,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val predicate: String = "",
    ) : BoundaryTarget()

    /** Un champ (ou tous, `field` nul) : son état sur la case-frontière. */
    @Serializable
    @SerialName("field")
    data class Field(
        val field: Int? = null,
        val mode: BoundaryFieldMode = BoundaryFieldMode.NEUMANN,
        val value: Double? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val predicate: String = "",
    ) : BoundaryTarget()
}

/**
 * Ancienne forme d'une géométrie (une liste de `boundaries` chacune avec ses formes et sa table) :
 * lue pour migrer vers le modèle simple, jamais écrite (GEOMETRY.md §5).
 */
@Serializable
data class LegacyBoundary(
    val name: String = "",
    val shapes: List<MeasureShape> = emptyList(),
    val targets: List<BoundaryTarget> = emptyList(),
)

/**
 * Une géométrie : un masque de cases (repli ordonné de ses formes) et une seule table de cibles
 * pour tout ce masque. `enabled` la désactive toute entière : ses cases redeviennent ordinaires.
 */
@Serializable
data class Geometry(
    val id: Int = 0,
    override val name: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) override val description: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    val shapes: List<MeasureShape> = emptyList(),
    val targets: List<BoundaryTarget> = emptyList(),
    /** Ancienne forme `boundaries`, lue pour migrer (voir [migrated]) ; jamais écrite. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val boundaries: List<LegacyBoundary> = emptyList(),
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /** Nom affiché dans l'explorateur et au diagnostic : le nom, ou à défaut le numéro. */
    val label: String get() = name.ifBlank { "Geometry $id" }

    /**
     * Masque de la géométrie : repli ordonné de ses formes (ADD pose la case, SUB la retire) —
     * un disque en retrait perce un trou dans un rectangle plein.
     */
    fun mask(width: Int, height: Int): BooleanArray {
        val result = BooleanArray(width * height)
        for (shape in shapes) {
            val captured = shape.mode == MeasureShapeMode.ADD
            shape.forEachCell(width, height) { index -> result[index] = captured }
        }
        return result
    }

    /**
     * Ce que la géométrie fait du type d'agent [entityId] : la dernière cible d'agent qui le
     * nomme l'emporte ; sans cible correspondante, il est bloqué.
     */
    fun agentBlocked(entityId: Int): Boolean {
        var blocked = true
        for (target in targets) {
            if (target !is BoundaryTarget.Agent) continue
            if (target.entity == null || target.entity == entityId) blocked = !target.open
        }
        return blocked
    }

    /** Vrai quand au moins une cible porte un prédicat à évaluer (GEOMETRY.md §3). */
    val hasPredicate: Boolean
        get() = targets.any { when (it) {
            is BoundaryTarget.Agent -> it.predicate.isNotBlank()
            is BoundaryTarget.Field -> it.predicate.isNotBlank()
        } }

    /** L'état du champ [fieldId] sur une case-frontière : la dernière cible qui le nomme l'emporte. */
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

    /**
     * Migre l'ancienne forme : les boundaries sont repliées dans l'ordre, leurs formes à la
     * suite dans [shapes] et leurs cibles à la suite dans [targets] (la règle « la dernière
     * nommée l'emporte » conserve alors la priorité de la dernière boundary). Idempotent.
     */
    fun migrated(): Geometry {
        if (boundaries.isEmpty()) return this
        return copy(
            shapes = shapes + boundaries.flatMap { it.shapes },
            targets = targets + boundaries.flatMap { it.targets },
            boundaries = emptyList(),
        )
    }
}
