package com.centyllion.model

import com.benasher44.uuid.Uuid
import com.benasher44.uuid.uuid4
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlin.math.abs

/**
 * Mesures et capteurs — voir `MESURES.md` (§20 pour le capteur-masque).
 *
 * Une mesure est un éditeur de masque **calculé à la conception** : une liste ordonnée de formes
 * géométriques, chacune en mode Add ou Sub. Leur repli donne le masque de design
 * ([Measure.designMask]). À l'exécution, le simulateur en garde une copie mutable — le **masque
 * d'exécution** ([SensorMask]), dont les cases vraies sont les capteurs élémentaires — que les
 * modificateurs peuvent modifier et que le rewind ramène au design.
 */

/** Comment une forme se compose avec celles qui la précèdent : elle ajoute ou retire ses cases. */
@Serializable
enum class MeasureShapeMode {
    @SerialName("add") ADD,
    @SerialName("sub") SUB,
}

/** Une forme géométrique du capteur. Les coordonnées sont celles de la grille. */
@Serializable
@JsonClassDiscriminator("type")
sealed class MeasureShape {

    /** Mode de composition : ADD ajoute les cases de la forme, SUB les retire. */
    abstract val mode: MeasureShapeMode

    /**
     * Appelle [block] avec l'indice de chaque case de la forme dans une grille de [width] ×
     * [height] cases ; les cases hors grille sont ignorées. Les indices sont ceux de la grille :
     * `y * width + x`.
     */
    abstract fun forEachCell(width: Int, height: Int, block: (Int) -> Unit)

    /** Un point : une seule case. */
    @Serializable
    @SerialName("point")
    data class Point(
        val x: Int, val y: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER) override val mode: MeasureShapeMode = MeasureShapeMode.ADD,
    ) : MeasureShape() {
        override fun forEachCell(width: Int, height: Int, block: (Int) -> Unit) {
            if (x in 0 until width && y in 0 until height) block(y * width + x)
        }
    }

    /**
     * Une ligne de (x, y) à (x + w, y + h) : [w] et [h] sont les déplacements, signés, jusqu'à
     * l'autre extrémité.
     */
    @Serializable
    @SerialName("line")
    data class Line(
        val x: Int, val y: Int, val w: Int, val h: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER) override val mode: MeasureShapeMode = MeasureShapeMode.ADD,
    ) : MeasureShape() {
        override fun forEachCell(width: Int, height: Int, block: (Int) -> Unit) {
            val endX = x + w
            val endY = y + h
            val deltaX = abs(endX - x)
            val deltaY = -abs(endY - y)
            val stepX = if (x < endX) 1 else -1
            val stepY = if (y < endY) 1 else -1
            var cx = x
            var cy = y
            var error = deltaX + deltaY
            while (true) {
                if (cx in 0 until width && cy in 0 until height) block(cy * width + cx)
                if (cx == endX && cy == endY) break
                val doubled = 2 * error
                if (doubled >= deltaY) {
                    error += deltaY
                    cx += stepX
                }
                if (doubled <= deltaX) {
                    error += deltaX
                    cy += stepY
                }
            }
        }
    }

    /**
     * Un rectangle, coins inclus. [fill] le donne plein ; `false` n'en garde que le contour
     * (`rectangleRows`, comme la barre de dessin). Absent du fichier : plein, ce qu'il était
     * avant que le drapeau n'existe.
     */
    @Serializable
    @SerialName("rect")
    data class Rect(
        val x1: Int, val y1: Int, val x2: Int, val y2: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER) override val mode: MeasureShapeMode = MeasureShapeMode.ADD,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val fill: Boolean = true,
    ) : MeasureShape() {
        private val left = minOf(x1, x2)
        private val right = maxOf(x1, x2)
        private val top = minOf(y1, y2)
        private val bottom = maxOf(y1, y2)

        val area: Int get() = (right - left + 1) * (bottom - top + 1)

        override fun forEachCell(width: Int, height: Int, block: (Int) -> Unit) {
            rectangleRows(left, top, right, bottom, fill).forEachCell(width, height) { x, y -> block(y * width + x) }
        }
    }

    /**
     * Un disque de rayon [radius] autour de (cx, cy), cases entières. [fill] le donne plein ;
     * `false` n'en garde que l'anneau (`circleRows`). Absent du fichier : plein.
     */
    @Serializable
    @SerialName("circle")
    data class Circle(
        val cx: Int, val cy: Int, val radius: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER) override val mode: MeasureShapeMode = MeasureShapeMode.ADD,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val fill: Boolean = true,
    ) : MeasureShape() {
        override fun forEachCell(width: Int, height: Int, block: (Int) -> Unit) {
            if (radius < 1) return
            circleRows(cx, cy, radius, fill).forEachCell(width, height) { x, y -> block(y * width + x) }
        }
    }

    /**
     * Un motif (stencil) posé en (x, y) : son texte est analysé par [parseStencil], ses cases
     * pleines — quel que soit le type de entity qui y figure — deviennent des capteurs
     * élémentaires. Un texte illisible ne couvre aucune case ; le diagnostic le signale.
     */
    @Serializable
    @SerialName("stencil")
    data class Stencil(
        val x: Int, val y: Int, val text: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER) override val mode: MeasureShapeMode = MeasureShapeMode.ADD,
    ) : MeasureShape() {
        private val parsed: StencilParse by lazy { parseStencil(text) }

        override fun forEachCell(width: Int, height: Int, block: (Int) -> Unit) {
            val stencil = (parsed as? StencilParse.Parsed)?.stencil ?: return
            for (row in 0 until stencil.height) {
                val gy = y + row
                if (gy !in 0 until height) continue
                for (column in 0 until stencil.width) {
                    if (stencil.cells[row * stencil.width + column] == STENCIL_EMPTY) continue
                    val gx = x + column
                    if (gx in 0 until width) block(gy * width + gx)
                }
            }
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
 * Une propriété de mesure : un nom, une opération, et l'argument de l'opération — un type de entity
 * pour `count`/`density`, un nom de propriété d'agent pour `sum`/`mean`/`min`/`max`.
 *
 * `area` ne prend aucun argument et rend la surface du capteur en cases.
 */
@Serializable
data class MeasureProperty(
    val name: String = "",
    val operation: MeasureOperation = MeasureOperation.COUNT,
    /** Identifiant de entity pour `count`/`density`. */
    @SerialName("grain") val entity: Int? = null,
    /** Nom de la propriété d'agent pour `sum`/`mean`/`min`/`max`. */
    val property: String? = null,
)

/**
 * Le masque d'exécution d'une mesure : les capteurs élémentaires de la grille à cet instant.
 *
 * Les cases vraies sont les capteurs élémentaires (TRUE/1), les autres n'en portent pas. Le design
 * de la mesure (ses formes) n'est que l'état de départ : un modificateur peut dessiner dans le
 * masque pendant la simulation, et le rewind (`Simulator.reset`) le ramène au design.
 *
 * Deux vues du même masque : [contains] répond en O(1) pour une case, [cells] rend les indices des
 * capteurs élémentaires, recalculés seulement après une édition — l'échantillonnage ne balaie donc
 * que les cases captées.
 */
class SensorMask(val dataSize: Int) {
    private val bits = BooleanArray(dataSize)
    private var indices = IntArray(0)
    private var dirty = false

    /** Nombre de capteurs élémentaires. */
    var count: Int = 0
        private set

    /** Vrai quand la case [index] porte un capteur élémentaire. */
    fun contains(index: Int): Boolean = index in bits.indices && bits[index]

    /** Pose (true) ou retire (false) le capteur élémentaire de [index] ; true si l'état a changé. */
    fun set(index: Int, captured: Boolean): Boolean {
        if (index !in bits.indices || bits[index] == captured) return false
        bits[index] = captured
        count += if (captured) 1 else -1
        dirty = true
        return true
    }

    /** Retire tous les capteurs élémentaires. */
    fun clear() {
        if (count == 0) return
        bits.fill(false)
        count = 0
        dirty = true
    }

    /** Indices des capteurs élémentaires, en ordre croissant. */
    val cells: IntArray
        get() {
            if (dirty) {
                val result = IntArray(count)
                var at = 0
                for (index in bits.indices) if (bits[index]) result[at++] = index
                indices = result
                dirty = false
            }
            return indices
        }

    /** Charge le masque depuis une liste d'indices (l'état de départ : le design). */
    fun load(cells: IntArray) {
        bits.fill(false)
        var kept = 0
        for (index in cells) if (index in bits.indices) {
            bits[index] = true
            kept += 1
        }
        count = kept
        dirty = true
    }
}

/**
 * Une mesure : un identifiant, un nom, les formes de son capteur, ses propriétés.
 *
 * C'est un **élément de modèle** au même niveau qu'un agent, un comportement ou un modificateur :
 * il a une identité stable ([uuid]) qui permet à l'explorateur de le sélectionner et à l'éditeur de
 * le retrouver sans confondre deux mesures de même nom.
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
    /**
     * Actif : la mesure est échantillonnée. Éteinte (`Set(S, id, OFF)`), son échantillonnage
     * s'arrête mais son masque reste éditable — la simulation peut servir de stencil
     * (MESURES.md §20).
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) override val description: String = "",
    @Transient override val uuid: Uuid = uuid4(),
) : ModelElement {

    /** Nom affiché dans l'explorateur : le nom, ou à défaut le numéro. */
    val label: String get() = name.ifBlank { "Sensor $id" }

    // --------------------------------------------------------------- masque de design

    // caches de calcul : jamais écrits dans le fichier
    @Transient private var designWidth = -1
    @Transient private var designHeight = -1
    @Transient private var designMaskCache: BooleanArray? = null
    @Transient private var designCellsCache: IntArray? = null

    /**
     * Masque de **design** : le repli ordonné des formes, de la première à la dernière — ADD pose
     * la case, SUB la retire. C'est l'état de départ du masque d'exécution, et ce que dessine
     * l'aperçu de l'éditeur. Calculé une fois par instance et par taille de grille.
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
        designCellsCache = null
        return mask
    }

    /** Indices des cases du masque de design, en ordre croissant. */
    fun designCells(simulation: Simulation): IntArray {
        val mask = designMask(simulation.width, simulation.height)
        designCellsCache?.let { return it }
        var count = 0
        for (bit in mask) if (bit) count += 1
        val cells = IntArray(count)
        var at = 0
        for (index in mask.indices) if (mask[index]) cells[at++] = index
        designCellsCache = cells
        return cells
    }

    /**
     * Valeur d'une propriété de mesure sur le **masque courant** de [simulator], ou null quand la
     * propriété n'existe pas dans cette mesure, ou quand son argument est inutilisable.
     */
    fun value(simulator: Simulator, property: String): Double? {
        val measure = properties.firstOrNull { it.name == property } ?: return null
        return compute(simulator, measure)
    }

    private fun compute(simulator: Simulator, measure: MeasureProperty): Double? {
        val cells = simulator.sensorCells(this)
        return when (measure.operation) {
            MeasureOperation.AREA -> cells.size.toDouble()

            MeasureOperation.COUNT -> {
                val entity = measure.entity ?: return null
                cells.count { simulator.agents[it] == entity }.toDouble()
            }

            MeasureOperation.DENSITY -> {
                val entity = measure.entity ?: return null
                if (cells.isEmpty()) 0.0
                else cells.count { simulator.agents[it] == entity }.toDouble() / cells.size
            }

            else -> {
                val name = measure.property ?: return null
                val values = ArrayList<Double>(cells.size)
                for (cell in cells) {
                    val entity = simulator.model.entityForId(simulator.agents[cell]) ?: continue
                    if (entity.property(name) == null) continue
                    // l'âge n'a pas de magasin de propriétés : il se lit par ageAt, comme partout
                    if (name == AGE_PROPERTY) {
                        values.add(simulator.ageAt(cell).toDouble())
                        continue
                    }
                    val value = (simulator.propertyValue(cell, name) as? PropertyValue.Real)?.value
                        ?: (simulator.propertyValue(cell, name) as? PropertyValue.Integer)?.value?.toDouble()
                    if (value != null) values.add(value)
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
    }
}
