package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.GeometryEditController
import com.centyllion.client.controller.model.MeasureEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.AgentProperty
import com.centyllion.model.Behaviour
import com.centyllion.model.BoundaryTarget
import com.centyllion.model.Direction
import com.centyllion.model.Geometry
import com.centyllion.model.Entity
import com.centyllion.model.EntityModel
import com.centyllion.model.Measure
import com.centyllion.model.MeasureOperation
import com.centyllion.model.MeasureProperty
import com.centyllion.model.MeasureShape
import com.centyllion.model.MeasureShapeMode
import com.centyllion.model.ModelAndSimulation
import com.centyllion.model.PropertyType
import com.centyllion.model.Reaction
import com.centyllion.model.createSimulation
import kotlinx.html.*

/**
 * Tutorial on the sensors (measures) and the geometries, built from the Mass model
 * (`MASS_geom2.nbd2`): two agents — preys and predators — carrying a mass property, three
 * measures (total mass, number of predators, mean age) and two geometries (a cell boundary and
 * a membrane that stops the preys above 15 of mass).
 *
 * The model is created complete by [prepare]: every step asks for one small gesture on an
 * object that already exists — create a sensor, open the mass sensor, add a shape, add a sensor
 * property, open the cell geometry, add a shape, open the membrane geometry, add a target,
 * then run the simulation and watch the curves. Each step advances on the real change of the
 * model.
 */
class MeasuresGeometriesTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("Measures and geometries")

    private val circle = MeasureShape.Circle(49, 53, 19)
    private val removedRect = MeasureShape.Rect(40, 70, 59, 72, mode = MeasureShapeMode.SUB)

    private var baseMeasures = 0
    private var baseShapes = 0
    private var baseProperties = 0
    private var baseGeometryShapes = 0
    private var baseTargets = 0

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("This tutorial drives the sensors (measures) and the geometries on a copy of the Mass model: preys and predators carry a mass property; three measures read total mass, predator count and mean age; two geometries draw a cell boundary and a membrane that only lets the lightest preys through.")),
        p(i18n("Every step waits for one small gesture: create a sensor, add a shape or a property, open a geometry, add a target, then run the simulation and watch the curves.")),
        p(i18n("The model you have open is replaced; the Undo button brings it back."))
    )

    override fun prepare() {
        val mass20 = AgentProperty("masse", PropertyType.DOUBLE, "20")
        val mass20d = AgentProperty("masse", PropertyType.DOUBLE, "20.0")
        val prey = Entity(
            id = 0, name = "Proie", color = "hsv(120.0,0.6,0.8)",
            properties = listOf(mass20), movementProbability = 0.8
        )
        val predator = Entity(
            id = 1, name = "Prédateur", color = "hsv(0.0,0.7,0.8)",
            properties = listOf(mass20d), movementProbability = 1.0,
            allowedDirection = Direction.entries.toSet()
        )

        val predation = Behaviour(
            name = "Prédation", id = 0,
            mainReactiveId = 1, mainProductId = 1,
            reaction = listOf(Reaction(reactiveId = 0, productId = 0)),
            actions = "set(\"masse\", product(1), get(\"masse\", reactive(1)) + " +
                "get(\"masse\", reactive(2)) * 0.25); " +
                "set(\"masse\", product(2), get(\"masse\", reactive(2)) * 0.75)"
        )
        val dividePredator = Behaviour(
            name = "Division (prédateur)", id = 2,
            mainReactiveId = 1, mainProductId = 1,
            formula = "get(\"masse\", reactive(1)) >= 30.0",
            reaction = listOf(Reaction(productId = 1)),
            actions = "set(\"masse\", product(2), get(\"masse\", reactive(1)) / 2.0); " +
                "set(\"masse\", product(1), get(\"masse\", reactive(1)) / 2.0)"
        )
        val death = Behaviour(
            name = "Mort (proie)", id = 3,
            mainReactiveId = 1, mainProductId = 1,
            formula = "get(\"masse\", reactive(2)) < 5.0",
            reaction = listOf(Reaction(reactiveId = 0, productId = -1)),
            actions = "set(\"masse\", product(1), get(\"masse\", reactive(1)) + " +
                "get(\"masse\", reactive(2)))"
        )

        val massSensor = Measure(
            id = 0, name = "Mesure masses",
            shapes = listOf(circle, removedRect),
            properties = listOf(MeasureProperty("mesure_masses", operation = MeasureOperation.SUM, property = "masse"))
        )
        val predatorSensor = Measure(
            id = 1, name = "Mesure predateurs",
            shapes = listOf(circle, removedRect),
            properties = listOf(MeasureProperty("mesure_predateurs", operation = MeasureOperation.COUNT, entity = 1))
        )
        val ageSensor = Measure(
            id = 2, name = "Mesure Age moyen",
            shapes = listOf(circle, removedRect),
            properties = listOf(MeasureProperty("age_moyen", operation = MeasureOperation.MEAN, property = "age"))
        )

        val cellGeometry = Geometry(
            id = 0, name = "Géométrie_Cell",
            shapes = listOf(
                MeasureShape.Rect(29, 30, 69, 69),
                MeasureShape.Circle(49, 53, 19, mode = MeasureShapeMode.SUB)
            ),
            targets = listOf(
                BoundaryTarget.Agent(entity = 0, predicate = "get(\"masse\")>=15"),
                BoundaryTarget.Agent(entity = 1)
            )
        )
        val membraneGeometry = Geometry(
            id = 1, name = "Géométrie_Mb",
            shapes = listOf(MeasureShape.Line(38, 70, 22, 0)),
            targets = listOf(
                BoundaryTarget.Agent(entity = 0, predicate = "get(\"masse\")>=20"),
                BoundaryTarget.Agent(entity = 1)
            )
        )

        page.model = ModelAndSimulation(
            model = EntityModel(
                name = "Mass",
                description = "Preys and predators with mass, measures and geometries",
                entities = listOf(prey, predator),
                behaviours = listOf(predation, dividePredator, death),
                measures = listOf(massSensor, predatorSensor, ageSensor),
                geometries = listOf(cellGeometry, membraneGeometry)
            ),
            simulation = createSimulation("Mass", size = 100) { index ->
                val x = index % 100
                val y = index / 100
                when {
                    x in 44..54 && y in 48..58 -> if ((x + y) % 5 == 0) 1 else 0
                    else -> -1
                }
            }
        )
        page.mode = ExpertiseMode.Advanced
        page.modelController.editionTabPages.selectedPage = page.modelController.simulationItem
        baseMeasures = page.model.model.measures.size
        baseShapes = massSensor.shapes.size
        baseProperties = massSensor.properties.size
        baseGeometryShapes = cellGeometry.shapes.size
        baseTargets = membraneGeometry.targets.size
    }

    // ------------------------------------------------------------------ helpers

    private fun measure(name: String) = page.model.model.measures.firstOrNull { it.name == name }
    private fun geometry(name: String) = page.model.model.geometries.firstOrNull { it.name == name }

    private fun measureRow(name: String) =
        page.modelController.measuresController.dataControllers.find { it.data.name == name }?.root
            ?: page.modelController.addMeasureButton.root

    private fun geometryRow(name: String) =
        page.modelController.geometriesController.dataControllers.find { it.data.name == name }?.root
            ?: page.modelController.addGeometryButton.root

    private fun measureEditorRoot() = page.modelController.editorController
        .takeInstance<MeasureEditController>()?.container?.root
        ?: page.modelController.leftColumn.root

    private fun geometryEditorRoot() = page.modelController.editorController
        .takeInstance<GeometryEditController>()?.container?.root
        ?: page.modelController.leftColumn.root

    // -------------------------------------------------------------------- steps

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            title = i18n("Open the model page"),
            content = listOf(
                p(i18n("The model has two agents, Proie and Prédateur, with a mass property, three measures and two geometries. Open the Model tab to edit them."))
            ),
            selector = { page.modelController.editionItem.title.root },
            validated = { page.modelController.editionTabPages.selectedPage == page.modelController.editionItem }
        ),
        TutorialStep(
            title = i18n("Create a sensor"),
            content = listOf(
                p(i18n("A sensor (mesure) is a mask of shapes — point, line, rectangle, circle, stencil, added or removed in order — and a list of measured properties.")),
                p(i18n("Click the + of the Sensors section in the explorer to create a new sensor. A row appears with its identifier S, and its editor opens."))
            ),
            selector = { page.modelController.addMeasureButton.root },
            validated = { page.model.model.measures.size > baseMeasures }
        ),
        TutorialStep(
            title = i18n("Open the mass sensor"),
            content = listOf(
                p(i18n("Select « Mesure masses » (S,0): its mask is a circle of radius 19 minus a rectangle, and its property sums the mass of the preys and predators captured by the mask.")),
                p(i18n("Click the row of « Mesure masses » in the explorer."))
            ),
            selector = { measureRow("Mesure masses") },
            validated = {
                page.modelController.editorController.takeInstance<MeasureEditController>()?.data?.id == 0
            }
        ),
        TutorialStep(
            title = i18n("Add a shape to the sensor"),
            content = listOf(
                p(i18n("The mask is the ordered fold of its shapes: Add adds cells, Sub removes them. The order decides what a removal takes away.")),
                p(i18n("Click the Rectangle button of the sensor editor to add a shape to « Mesure masses »."))
            ),
            selector = {
                page.modelController.editorController.takeInstance<MeasureEditController>()?.addRectButton?.root
                    ?: measureEditorRoot()
            },
            validated = { (measure("Mesure masses")?.shapes?.size ?: 0) > baseShapes }
        ),
        TutorialStep(
            title = i18n("Add a sensor property"),
            content = listOf(
                p(i18n("Each property has a name, an operation (count, density, sum, mean, min, max, area) and its argument: an agent for count or density, an agent property for sum, mean, min and max.")),
                p(i18n("Click « Add a sensor property » to add one to « Mesure masses »."))
            ),
            selector = {
                page.modelController.editorController.takeInstance<MeasureEditController>()?.addPropertyButton?.root
                    ?: measureEditorRoot()
            },
            validated = { (measure("Mesure masses")?.properties?.size ?: 0) > baseProperties }
        ),
        TutorialStep(
            title = i18n("Open the cell geometry"),
            content = listOf(
                p(i18n("A geometry is a mask (the same shapes as a sensor) and a table of targets that says what happens to agents or fields on its cells. A closed agent cannot enter or leave; an open one crosses freely.")),
                p(i18n("Select « Géométrie_Cell » (G,0): a rectangle minus a circle — a frame — around the centre of the grid.")),
                p(i18n("Click the row of « Géométrie_Cell » in the explorer."))
            ),
            selector = { geometryRow("Géométrie_Cell") },
            validated = {
                page.modelController.editorController.takeInstance<GeometryEditController>()?.data?.id == 0
            }
        ),
        TutorialStep(
            title = i18n("Add a shape to the geometry"),
            content = listOf(
                p(i18n("The geometry editor builds its mask like the sensor one: a list of shapes in Add or Sub mode, with the same fields.")),
                p(i18n("Click the Shape button of the geometry editor to add a point to « Géométrie_Cell »."))
            ),
            selector = {
                page.modelController.editorController.takeInstance<GeometryEditController>()?.addShapeButton?.root
                    ?: geometryEditorRoot()
            },
            validated = { (geometry("Géométrie_Cell")?.shapes?.size ?: 0) > baseGeometryShapes }
        ),
        TutorialStep(
            title = i18n("Open the membrane geometry"),
            content = listOf(
                p(i18n("Select « Géométrie_Mb » (G,1): a line across the grid. Its targets stop the preys whose mass is at least 20 — the predicate get(\"masse\") >= 20 — and the predators; the lightest preys cross freely.")),
                p(i18n("Click the row of « Géométrie_Mb » in the explorer."))
            ),
            selector = { geometryRow("Géométrie_Mb") },
            validated = {
                page.modelController.editorController.takeInstance<GeometryEditController>()?.data?.id == 1
            }
        ),
        TutorialStep(
            title = i18n("Add a target to the geometry"),
            content = listOf(
                p(i18n("The table of targets works like the reactions of a behaviour: only the last matching target applies, and what is not named gets the default rule.")),
                p(i18n("Click the + button beside « Targets » in the geometry editor to add an agent target."))
            ),
            selector = {
                page.modelController.editorController.takeInstance<GeometryEditController>()?.addAgentButton?.root
                    ?: geometryEditorRoot()
            },
            validated = { (geometry("Géométrie_Mb")?.targets?.size ?: 0) > baseTargets }
        ),
        TutorialStep(
            title = i18n("Open the simulation page"),
            content = listOf(
                p(i18n("Sensors sample their properties at each step (or at their cadence) and feed the curves; geometries act on the grid during the simulation.")),
                p(i18n("Open the Simulation tab to run the model."))
            ),
            selector = { page.modelController.simulationItem.title.root },
            validated = { page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem }
        ),
        TutorialStep(
            title = i18n("Run the simulation"),
            content = listOf(
                p(i18n("Start the run and watch the step counter: the curves of « Mesure masses », « Mesure predateurs » and « Mesure Age moyen » appear and move, while the membrane stops the heavy preys.")),
                p(i18n("Press Run in the run bar."))
            ),
            selector = { page.simulationController.runButton.root },
            validated = { page.simulationController.simulator.step > 15 },
            nextCallback = { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("You know how to use sensors and geometries, well done 👍.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Change the operation of a measure property from sum to mean, or its agent.") }
                li { +i18n("Give a measure a cadence above 1 so that it samples every N steps.") }
                li { +i18n("Turn a geometry off with its On/Off radio and watch the agents cross its cells again.") }
                li { +i18n("Set a field target to N (Neumann), T (transparent) or D (Dirichlet) on a geometry.") }
            }
        }
    )

    override val next: Tutorial<ShowPage>? get() = null
}
