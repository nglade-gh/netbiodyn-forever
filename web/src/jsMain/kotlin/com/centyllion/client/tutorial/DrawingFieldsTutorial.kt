package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.FieldEditController
import com.centyllion.client.controller.model.GrainEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.EditTool
import com.centyllion.model.GrainModel
import com.centyllion.model.ModelAndSimulation
import com.centyllion.model.createSimulation
import org.w3c.dom.HTMLElement
import kotlinx.html.*

/**
 * Tutoriel de dessin des cadres d'agents et des champs.
 *
 * Il part d'une fenêtre vide : l'utilisateur crée le type d'agent, le premier champ, règle
 * l'imperméabilité de l'agent et la demi-vie du champ, puis dessine deux cadres d'agents
 * (rectangle et cercle), remplit les deux intérieurs avec un seul champ en excluant les
 * agents, crée un second champ et peint une ligne avec les deux champs sélectionnés ensemble
 * (Ctrl/Cmd + clic dans l'explorateur). Enfin il lance la simulation et vérifie que le champ
 * reste enfermé dans les cadres imperméables.
 */
class DrawingFieldsTutorial(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("Draw agent frames and fields")

    private val view get() = page.simulationController.simulationViewController
    private val simulator get() = page.simulationController.simulator

    private var startStep = 0
    private var rectangleCount = 0
    private var field0Before = FloatArray(0)

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("This tutorial starts from an empty window. You will create an agent type and two fields, draw closed agent frames, make the agents impermeable, paint a field inside the frames with the agents excluded, then paint with two fields selected together with Ctrl/Cmd + click.")),
        p(i18n("The model you have open is replaced. Each step waits for the gesture it asks for: click, select, draw on the grid or run the simulation."))
    )

    override fun prepare() {
        page.model = ModelAndSimulation(
            model = GrainModel(name = "Frames and fields", grains = emptyList(), fields = emptyList()),
            simulation = createSimulation("Frames and fields", size = 100) { -1 }
        )
        page.mode = ExpertiseMode.Advanced
        page.modelController.editionTabPages.selectedPage = page.modelController.editionItem
        page.simulationController.showDrawingMode()
        view.selectedGrain = null
        view.fillShapes = true
        startStep = simulator.step
        rectangleCount = 0
        field0Before = FloatArray(0)
    }

    // ------------------------------------------------------------------ targets

    private val grid = {
        targetOr(view.simulationCanvas.root, page.modelController.editionTabs.root)
    }

    private fun grainRow(): HTMLElement {
        val root = page.modelController.grainsController.dataControllers.firstOrNull()?.root
            ?: page.modelController.grainsController.root
        return (root.querySelector(".box") as? HTMLElement) ?: root
    }

    private fun fieldRow(fieldId: Int): HTMLElement {
        val root = page.modelController.fieldsController.dataControllers
            .find { it.data.id == fieldId }?.root
            ?: page.modelController.fieldsController.root
        return (root.querySelector(".box") as? HTMLElement) ?: root
    }

    private fun toolButton(tool: EditTool): HTMLElement =
        view.toolButtons[tool.ordinal].root

    private fun agentFrameCount(): Int = simulator.agents.count { it >= 0 }

    private fun agentFrameBounds(): Pair<Int, Int> {
        val width = page.model.simulation.width
        var minX = width
        var maxX = -1
        var minY = width
        var maxY = -1
        simulator.agents.forEachIndexed { index, id ->
            if (id >= 0) {
                val x = index % width
                val y = index / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        return (maxX - minX) to (maxY - minY)
    }

    private fun fieldAt(fieldId: Int, x: Int, y: Int): Float {
        val width = page.model.simulation.width
        return simulator.field(fieldId).getOrElse(y * width + x) { 0f }
    }

    /** Vrai quand aucun agent ne porte de champ dans le raster courant (exclusion). */
    private fun agentCellsAreEmpty(fieldId: Int): Boolean {
        val field = simulator.field(fieldId)
        val agents = simulator.agents
        for (index in agents.indices) {
            if (agents[index] >= 0 && field.getOrElse(index) { 0f } > 0.001f) return false
        }
        return true
    }

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            title = i18n("Create the agent type"),
            content = listOf(
                p(i18n("The model is empty. Click the + button of the Agents section to create an agent type."))
            ),
            selector = { page.modelController.addGrainButton.root },
            validated = { page.model.model.grains.isNotEmpty() }
        ),
        TutorialStep(
            title = i18n("Create the first field"),
            content = listOf(
                p(i18n("Click the + button of the Fields section to create the first field. It will be the only field used for the first drawings."))
            ),
            selector = { page.modelController.addFieldButton.root },
            validated = { page.model.model.fields.size == 1 }
        ),
        TutorialStep(
            title = i18n("Set the field half-life to 0"),
            content = listOf(
                p(i18n("The field is selected in the editor. Set Half-life to 0 and press Enter: the field will not decay during the simulation, so you can check that the impermeable frames keep it inside."))
            ),
            selector = {
                page.modelController.editorController
                    .takeInstance<FieldEditController>()
                    ?.halfLifeController?.input?.root
                    ?: page.modelController.addFieldButton.root
            },
            validated = { page.model.model.fields.firstOrNull()?.halfLife == 0 }
        ),
        TutorialStep(
            title = i18n("Select the agent type"),
            content = listOf(
                p(i18n("Click the agent row in the explorer to open its editor and make its permeability visible."))
            ),
            selector = { grainRow() },
            validated = {
                page.modelController.selected
                    ?.takeInstance<com.centyllion.model.Grain>()?.id == 0
            }
        ),
        TutorialStep(
            title = i18n("Make the agents impermeable"),
            content = listOf(
                p(i18n("Drag the permeability slider of the first field to 0 (all the way left). The agents of this type will then neither receive nor let the field cross them, and their cells still act as a mask when you paint."))
            ),
            selector = {
                page.modelController.editorController
                    .takeInstance<GrainEditController>()
                    ?.fieldPermeableController?.dataControllers?.firstOrNull()?.root
                    ?: page.modelController.addGrainButton.root
            },
            validated = { (page.model.model.grains.firstOrNull()?.fieldPermeable?.get(0) ?: 1f) <= 0f }
        ),
        TutorialStep(
            title = i18n("Open the simulation"),
            content = listOf(
                p(i18n("Open the Simulation tab to draw on the grid."))
            ),
            selector = { page.modelController.simulationItem.title.root },
            validated = { page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem }
        ),
        TutorialStep(
            title = i18n("Choose the rectangle tool"),
            content = listOf(
                p(i18n("The drawing bar is in Agent mode. Click the rectangle tool. The next step turns the Fill? switch off so that the rectangle is only a frame."))
            ),
            selector = { toolButton(EditTool.Square) },
            validated = { !view.drawingModeIsField && view.tool == EditTool.Square }
        ),
        TutorialStep(
            title = i18n("Turn Fill? off"),
            content = listOf(
                p(i18n("Click the Fill? switch to turn it off: the rectangle and the circle will draw their outline only, making frames."))
            ),
            selector = { view.fillSwitchControl },
            validated = { !view.fillShapes }
        ),
        TutorialStep(
            title = i18n("Draw the square frame"),
            content = listOf(
                p(i18n("Drag on the grid from (20, 20) to (45, 45) to draw the first closed frame of agents."))
            ),
            selector = grid,
            validated = {
                val count = agentFrameCount()
                val (width, height) = agentFrameBounds()
                count >= 50 && width >= 15 && height >= 15
            },
            nextCallback = { rectangleCount = agentFrameCount() }
        ),
        TutorialStep(
            title = i18n("Choose the circle tool"),
            content = listOf(
                p(i18n("Click the circle tool to draw a second frame, round this time."))
            ),
            selector = { toolButton(EditTool.Circle) },
            validated = { !view.drawingModeIsField && view.tool == EditTool.Circle }
        ),
        TutorialStep(
            title = i18n("Draw the circle frame"),
            content = listOf(
                p(i18n("Drag from the centre (72, 65) to a point on the circle, for example (84, 65): the radius is the distance between the two cells. The ring of agents is the second frame."))
            ),
            selector = grid,
            validated = { agentFrameCount() > rectangleCount + 30 },
            nextCallback = { }
        ),
        TutorialStep(
            title = i18n("Select the first field"),
            content = listOf(
                p(i18n("In the explorer, click the first field row. The field tools act on the fields selected in the explorer."))
            ),
            selector = { fieldRow(0) },
            validated = { page.modelController.selectedFieldIds == setOf(0) }
        ),
        TutorialStep(
            title = i18n("Switch to Field drawing"),
            content = listOf(
                p(i18n("In the drawing bar, choose Field in the Agent / Field list. The bar switches to the field tools (brush, rectangle, circle, line, fill and eraser)."))
            ),
            selector = { view.drawingModeControl },
            validated = { view.drawingModeIsField }
        ),
        TutorialStep(
            title = i18n("Exclude all agents"),
            content = listOf(
                p(i18n("In the Exclusion list, choose All agents: an agent cell is then a strict mask, never painted and never crossed by the fill."))
            ),
            selector = { view.fieldExcludeControl },
            validated = { view.fieldExclusionIsAll }
        ),
        TutorialStep(
            title = i18n("Choose the fill tool"),
            content = listOf(
                p(i18n("Click the fill (bucket) tool. It fills the region under the click until the agents excluded; the agent frames are walls."))
            ),
            selector = { toolButton(EditTool.Fill) },
            validated = { view.drawingModeIsField && view.tool == EditTool.Fill }
        ),
        TutorialStep(
            title = i18n("Fill the square frame"),
            content = listOf(
                p(i18n("Click inside the square frame, for example on (32, 32). The first field fills the inside of the frame only; the agent cells stay empty."))
            ),
            selector = grid,
            validated = {
                fieldAt(0, 32, 32) > 0.5f && agentCellsAreEmpty(0) && fieldAt(0, 5, 5) < 0.01f
            }
        ),
        TutorialStep(
            title = i18n("Fill the circle frame"),
            content = listOf(
                p(i18n("Click inside the circle frame, for example on (72, 65). The same field now fills the second closed frame; the agents remain excluded."))
            ),
            selector = grid,
            validated = { fieldAt(0, 72, 65) > 0.5f && agentCellsAreEmpty(0) }
        ),
        TutorialStep(
            title = i18n("Create the second field"),
            content = listOf(
                p(i18n("Click the + button of the Fields section to create a second field. It is empty: it will be painted together with the first one."))
            ),
            selector = { page.modelController.addFieldButton.root },
            validated = { page.model.model.fields.size == 2 }
        ),
        TutorialStep(
            title = i18n("Select the first field again"),
            content = listOf(
                p(i18n("Click the first field row without a modifier to make it the only selected field again."))
            ),
            selector = { fieldRow(0) },
            validated = { page.modelController.selectedFieldIds == setOf(0) }
        ),
        TutorialStep(
            title = i18n("Add the second field with Ctrl"),
            content = listOf(
                p(i18n("Hold Ctrl (or Cmd on macOS) and click the second field row. Both fields are now selected together; every field drawing will apply to both."))
            ),
            selector = { fieldRow(1) },
            validated = { page.modelController.selectedFieldIds == setOf(0, 1) },
            nextCallback = { field0Before = simulator.field(0).copyOf() }
        ),
        TutorialStep(
            title = i18n("Open the simulation again"),
            content = listOf(
                p(i18n("Creating a field opened the Model tab. Open the Simulation tab again to reach the grid and the drawing bar; the two selected fields stay selected."))
            ),
            selector = { page.modelController.simulationItem.title.root },
            validated = { page.modelController.editionTabPages.selectedPage == page.modelController.simulationItem }
        ),
        TutorialStep(
            title = i18n("Choose the line tool"),
            content = listOf(
                p(i18n("Click the line tool in Field mode. The Size, Hardness, Force, Replace/Add and exclusion settings of the current drawing bar apply to the line."))
            ),
            selector = { toolButton(EditTool.Line) },
            validated = { view.drawingModeIsField && view.tool == EditTool.Line }
        ),
        TutorialStep(
            title = i18n("Draw a line with both fields"),
            content = listOf(
                p(i18n("Drag a horizontal line across the grid, for example from (10, 75) to (90, 75). Both selected fields receive the same line; the cells of the agent frames are skipped by the exclusion."))
            ),
            selector = grid,
            validated = {
                val field0 = simulator.field(0)
                val field1 = simulator.field(1)
                var painted = false
                for (index in field0.indices) {
                    if (field1.getOrElse(index) { 0f } > 0.05f &&
                        field0.getOrElse(index) { 0f } > field0Before.getOrElse(index) { 0f } + 0.05f
                    ) {
                        painted = true
                        break
                    }
                }
                painted
            }
        ),
        TutorialStep(
            title = i18n("Run the simulation"),
            content = listOf(
                p(i18n("Click Run and watch the field. The agents are impermeable: the field stays inside the closed frames and does not leak through their walls."))
            ),
            selector = { page.simulationController.runButton.root },
            validated = {
                simulator.step > startStep + 20 && fieldAt(0, 32, 32) > 0.2f
            },
            nextCallback = { page.simulationController.stop() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        SubTitle(i18n("Now you can draw agent frames, make them impermeable, and paint one or several fields while excluding the agents.")),
        wrap("content") {
            p { +i18n("You can now for instance:") }
            ul {
                li { +i18n("Try a soft brush (hardness below 1) and the Replace / Add effect inside a frame.") }
                li { +i18n("Select another field with Ctrl + click and draw a rectangle or a circle affecting both fields.") }
                li { +i18n("Create a second agent type, leave it permeable, and compare how the field crosses its cells.") }
            }
            p {
                +i18n("The same drawing operations exist as meta-actions for simulation modifiers: SetField(rect/circle/line/point/world, ...), AddField(...), EraseField(...) and FillField(...), with force, hardness, fill, effect and exclude options; see ")
                a("help.html#metachamps", "_blank") { +i18n("the help") }
                + "."
            }
        }
    )

    override val next: Tutorial<ShowPage>? get() = null
}
