package com.rimasbac.roadprint.pro

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The driver's entitlement (core `Entitlement`). Always free until Play billing arrives with batch B6, which
 * waits for the board's Play products after the iOS launch. Debug builds can switch it on for screenshots.
 */
object Pro {
    private val state = MutableStateFlow(false)
    val isPro: StateFlow<Boolean> = state

    /** Debug only (CI smoke test `--ez rp.pro true`). */
    fun setDebug(pro: Boolean) { state.value = pro }
}
