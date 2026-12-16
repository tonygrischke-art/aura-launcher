package com.aetheria.aura.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the user is currently looking at (Chat20 feature B).
 *
 * Published by the accessibility service from real window-change events and
 * consumed by the home screen's context chip. It is a lightweight signal —
 * foreground app label plus a few raw text samples — never a model judgement.
 */
data class ScreenContext(
    val packageName: String,
    val appLabel: String,
    /** Raw visible text samples from the window-change event. */
    val samples: List<String> = emptyList()
)

object ScreenContextState {

    private val _current = MutableStateFlow<ScreenContext?>(null)
    val current: StateFlow<ScreenContext?> = _current.asStateFlow()

    fun update(context: ScreenContext?) {
        _current.value = context
    }
}