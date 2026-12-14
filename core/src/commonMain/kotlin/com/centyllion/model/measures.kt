package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonClassDiscriminator

/**
 * Mesures — voir `MESURES.md` pour la conception.
 *
 * Le cœur : une mesure de type **zone**, ses formes, ses propriétés de mesure, et le calcul de
 * leurs valeurs sur un état de simulation. L'échantillonnage a lieu en fin de pas
 * (`Simulator.sampleMeasures`), l'évaluateur les lit par `measure(id, "propriété")` et l'éditeur les
 * crée. Les capteurs de type population (grille propre, règles propres) ne sont pas encore là : une
 * mesure n'observe pour l'instant que l'union de ses formes.
 */

/** Une forme d'un capteur de zone. L'union des formes est le domaine observé. */
@Serializable
@JsonClassDiscriminator("type")
sealed class MeasureShape {

    /** Vrai quand la case (x, y) appartient à la forme. Les coordonnées sont celles de la grille. */
    abstract fun contains(x: Int, y: Int): Boolean

    /** Une forme rectangulaire, coins inclus. */
    @Serializable
    @SerialName("rect")
    data class Rect(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : MeasureShape() {
        private val left = minOf(x1, x2)
        private val right = maxOf(x1, x2)
        private val top = minOf(y1, y2)
        private val bottom = maxOf(y1, y2)

        override fun contains(x: Int, y: Int) = x in left..right && y in top..bottom

        val area: Int get() = (right - left + 1) * (bottom - top + 1)
    }

    /** Un disque de rayon [radius] autour de (cx, cy), cases entières. */
    @Serializable
    @SerialName("circle")
    data class Circle(val cx: Int, val cy: Int, val radius: Int) : MeasureShape() {
        override fun contains(x: Int, y: Int): Boolean {
            val dx = x - cx
            val dy = y - cy
            return dx * dx + dy * dy <= radius * radius
        }
    }
}

/** Opérations de mesure disponibles dans cet essai. */
@Serializable
enum class MeasureOperation {
    @SerialName("count") COUNT,
    @SerialName("sum") SUM,
    @SerialName("mean") MEAN,
    @SerialName("min") MIN,
    @SerialName("max") MAX,
    @SerialName("density") DENSITY,
    @SerialName("area") AREA,
}

/**
 * Une propriété de mesure : un nom, une opération, et l'argument de l'opération — un type de grain
 * pour `count`/`density`, un nom de propriété d'agent pour `sum`/`mean`/`min`/`max`.
 *
 * `area` ne prend aucun argument et rend la surface du capteur en cases.
 */
@Serializable
data class MeasureProperty(
    val name: String = "",
    val operation: MeasureOperation = MeasureOperation.COUNT,
    /** Identifiant de grain pour `count`/`density`. */
    val grain: Int? = null,
    /** Nom de la propriété d'agent pour `sum`/`mean`/`min`/`max`. */
    val property: String? = null,
)

/**
 * Une mesure : un identifiant, un nom, les formes de son capteur, ses propriétés.
 *
 * C'est un **élément de modèle** au même niveau qu'un agent, un comportement ou un modificateur :
 * il a une identité stable ([uuid]) qui permet à l'explorateur de le sélectionner et à l'éditeur de
 * le retrouver sans confondre deux mesures de même nom.
 *
 * Dans cet état la mesure ne connaît qu'un capteur de zone.
 */
@Serializable
data class Measure(
    val id: Int = 0,
    override val name: String = "",
    val shapes: List<MeasureShape> = emptyList(),
    val properties: List<MeasureProperty> = emptyList(),
    /** Pas entre deux échantillons ; 1 = chaque pas. Un pas non échantillonné garde la valeur et
     *  la date du dernier échantillon (MESURES.md §8). */
    val cadence: Int = 1,
    @EncodeDefault(EncodeDefault.Mode.NEVER) override val description: String = "",
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /** Nom affiché dans l'explorateur : le nom, ou à défaut le numéro. */
    val label: String get() = name.ifBlank { "Measure $id" }

    /** Vrai quand la case (x, y) est dans le capteur — l'union des formes. */
    fun contains(x: Int, y: Int): Boolean = shapes.any { it.contains(x, y) }

    /**
     * Valeur d'une propriété de mesure sur l'état courant de [simulator], ou null quand la
     * propriété n'existe pas dans cette mesure, ou quand son argument est inutilisable.
     */
    fun value(simulator: Simulator, property: String): Double? {
        val measure = properties.firstOrNull { it.name == property } ?: return null
        return compute(simulator, measure)
    }

    private fun compute(simulator: Simulator, measure: MeasureProperty): Double? =
        when (measure.operation) {
            MeasureOperation.AREA -> cells(simulator).size.toDouble()

            MeasureOperation.COUNT -> {
                val grain = measure.grain ?: return null
                cells(simulator).count { simulator.agents[it] == grain }.toDouble()
            }

            MeasureOperation.DENSITY -> {
                val grain = measure.grain ?: return null
                val cells = cells(simulator)
                if (cells.isEmpty()) 0.0
                else cells.count { simulator.agents[it] == grain }.toDouble() / cells.size
            }

            else -> {
                val name = measure.property ?: return null
                val values = cells(simulator).mapNotNull { cell ->
                    val grain = simulator.model.grainForId(simulator.agents[cell]) ?: return@mapNotNull null
                    if (grain.property(name) == null) return@mapNotNull null
                    // l'âge n'a pas de magasin de propriétés : il se lit par ageAt, comme partout
                    if (name == AGE_PROPERTY) return@mapNotNull simulator.ageAt(cell).toDouble()
                    (simulator.propertyValue(cell, name) as? PropertyValue.Real)?.value
                        ?: (simulator.propertyValue(cell, name) as? PropertyValue.Integer)?.value?.toDouble()
                }
                when {
                    values.isEmpty() -> null
                    measure.operation == MeasureOperation.SUM -> values.sum()
                    measure.operation == MeasureOperation.MEAN -> values.sum() / values.size
                    measure.operation == MeasureOperation.MIN -> values.min()
                    measure.operation == MeasureOperation.MAX -> values.max()
                    else -> null
                }
            }
        }

    /** Indices des cases du capteur, sur la grille courante. */
    fun cells(simulator: Simulator): List<Int> {
        val simulation = simulator.simulation
        val result = ArrayList<Int>()
        for (y in 0 until simulation.height) {
            for (x in 0 until simulation.width) {
                if (contains(x, y)) result.add(simulation.toIndex(x, y))
            }
        }
        return result
    }
}
