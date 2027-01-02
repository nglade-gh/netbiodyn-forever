package com.centyllion.client.tutorial

import bulma.*
import com.centyllion.client.ExpertiseMode
import com.centyllion.client.controller.model.EntityEditController
import com.centyllion.client.page.ShowPage
import com.centyllion.client.takeInstance
import com.centyllion.model.Entity
import com.centyllion.model.EntityModel
import com.centyllion.model.ModelAndSimulation
import com.centyllion.model.createSimulation
import kotlinx.browser.window
import kotlinx.html.*
import org.w3c.dom.HTMLElement

/**
 * Tour of the first connection: what the screen is, by doing one small action per step.
 *
 * The tour opens by itself on the first visit (see [ShowPage]) and is then the first entry of
 * the Tutorial menu. It creates a small one-entity model so that every gesture can be made at
 * once: switch to the simulation tab, draw an agent, undo and redo it, step and rewind the run,
 * open the agent in the explorer, run a few steps, then clear the grid.
 *
 * A persistent flag ([SEEN_KEY]) is written when the tour is left — close button or last step —
 * and the tour is never started by itself again; the Tutorial menu still replays it.
 */
class GettingStartedTour(
    override val page: ShowPage
) : Tutorial<ShowPage> {

    override val name = i18n("Getting started")

    override val introduction: List<BulmaElement> = listOf(
        p(i18n("This tour shows the screen by doing one small action per step: draw on the grid, run a step, look at the explorer and the curves, then clear the grid.")),
        p(i18n("A small model with one agent is created for you; the model you have open is replaced — the Undo button brings it back."))
    )

    /** Written when the layer is closed, whatever the way out. */
    override fun onLeave() = markSeen()

    /** The tour starts on the Model tab so that the first action is to open the simulation. */
    override fun prepare() {
        val cell = Entity(id = 0, name = "cell", color = "Lime", icon = "square-full", movementProbability = 0.0)
        page.model = ModelAndSimulation(
            model = EntityModel(name = "Getting started", entities = listOf(cell)),
            simulation = createSimulation("Getting started", size = 100)
        )
        page.mode = ExpertiseMode.Beginner
        page.modelController.editionTabPages.selectedPage = page.modelController.editionItem
        page.simulationController.simulationViewController.selectedEntity = page.model.model.entities.firstOrNull()
    }

    // ------------------------------------------------------------------ targets

    private val grid = {
        targetOr(
            page.simulationController.simulationViewController.simulationCanvas.root,
            page.modelController.editionTabs.root
        )
    }
    private val runBar = { page.simulationController.runBar.root }
    private val explorer = { page.modelController.leftColumn.root }

    // -------------------------------------------------------------------- steps

    override val steps: List<TutorialStep> = listOf(
        TutorialStep(
            title = i18n("Run the simulation"),
            content = listOf(
                p(i18n("The right column draws one curve per agent: how many there are at each step, in the colour of its agent. The Fields chart below does the same for the amount of each field, and appears as soon as the model has one.")),
                p(i18n("The CSV button exports the history, and Settings can show a sliding window instead of the whole run.")),
                p(i18n("Click Run and watch the curves and the step counter."))
            ),
            selector = { page.simulationController.runButton.root },
            validated = { page.simulationController.simulator.step > 5 },
            nextCallback = { page.simulationController.stop() }
        ),
        TutorialStep(
            title = i18n("Drawing tools and edit bar"),
            content = listOf(
                p(i18n("The bar under the grid holds the drawing tools — pen, line, square, circle, spray, eraser and move — with their size, the Fill switch of the square and the circle, the random add and the trash button that clears the grid.")),
                p(i18n("The bar under it copies, cuts, pastes, erases, turns and mirrors a selection of cells; a shift + drag selects a rectangle.")),
                p(i18n("Click the trash button to clear the grid. The tutorial « Cut, rotate, paste » takes those gestures one by one."))
            ),
            selector = { targetOr(page.simulationController.simulationViewController.clearAllButton.root, page.modelController.editionTabs.root) },
            validated = { !page.simulationController.simulationViewController.hasAgentsOnGrid },
            // the tour is over: remember it even if the conclusion is closed without Ok
            nextCallback = { markSeen() }
        )
    )

    override val conclusion: List<BulmaElement> = listOf(
        p(
            i18n(
                "That is the whole screen. The other tutorials go further: « Cut, rotate, paste » " +
                    "for the edition, the beginner ones for the agents and the fields, the expert " +
                    "ones for the behaviours, the actions, the modifiers and the formulas."
            )
        )
    )

    override val next: Tutorial<ShowPage> = EditSelectionTutorial(page)

    companion object {

        /** localStorage flag: set once the tour has been seen, never read to hide the menu entry. */
        const val SEEN_KEY = "gettingStartedTourSeen"

        /** True when the tour was already closed once in this browser. */
        fun seen(): Boolean = try {
            window.localStorage.getItem(SEEN_KEY) != null
        } catch (t: Throwable) {
            // a browser refusing localStorage shows the tour again: it is harmless
            false
        }

        /** Remembers that the tour was seen. */
        fun markSeen() {
            try {
                window.localStorage.setItem(SEEN_KEY, "true")
            } catch (t: Throwable) {
                // nothing to do: the tour will be proposed again
            }
        }
    }
}
