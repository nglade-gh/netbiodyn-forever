package com.centyllion.client.controller.utils

import bulma.ElementColor
import bulma.Icon
import bulma.iconButton
import kotlin.properties.Delegates.observable

class UndoRedoSupport<T>(
    initial: T, val set: (T) -> Unit
) {

    private var original: T = initial

    private var undoModel = false

    /** Verrou de l'aperçu NISMA : boutons désactivés et opérations sans effet. */
    var locked: Boolean = false
        set(value) {
            field = value
            undoButton.disabled = value || history.isEmpty()
            redoButton.disabled = value || future.isEmpty()
        }

    private var history: List<T> by observable(emptyList()) { _, _, new ->
        undoButton.disabled = locked || new.isEmpty()
    }

    private var future: List<T> by observable(emptyList()) { _, _, new ->
        redoButton.disabled = locked || new.isEmpty()
    }

    val undoButton = iconButton(Icon("undo"), ElementColor.Warning, rounded = true) {
        if (locked || history.isEmpty()) return@iconButton
        val restoredModel = history.last()
        history = history.dropLast(1)
        undoModel = true
        set(restoredModel)
        undoModel = false
    }

    val redoButton = iconButton(Icon("redo"), ElementColor.Warning, rounded = true) {
        if (locked || future.isEmpty()) return@iconButton
        val restoredModel = future.last()
        set(restoredModel)
    }

    fun changed(model: T) = model != original

    fun update(old: T, new: T) {
        if (undoModel) {
            future += old
        } else {
            history += old
            if (future.lastOrNull() == new) {
                future = future.dropLast(1)
            } else {
                future = emptyList()
            }
        }
    }

    fun refresh() {
        undoButton.disabled = history.isEmpty()
        redoButton.disabled = future.isEmpty()
    }

    fun reset(new: T) {
        original = new
        set(new)
        history = emptyList()
        future = emptyList()
    }
}
