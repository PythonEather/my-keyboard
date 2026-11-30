package com.expressive.keyboard

/**
 * Keyboard safe mode, the decision part (the part that touches files is in SafeMode.kt). A start is "in flight" from the moment the
 * keyboard begins to start until it has been on screen for a moment. If the process dies while a start is in flight, the next start
 * finds the flag still set and counts a failure. Pure logic, see SafeModeLogicTest.
 */
internal object SafeModeLogic {
    /** Two failed starts in a row: start without plugins. */
    const val PLUGINS_OFF_AT = 2
    /** Four: also put the settings back to their defaults (a copy is kept and can be restored). */
    const val RESET_AT = 4

    data class Decision(val failures: Int, val pluginsOff: Boolean, val resetSettings: Boolean)

    fun decide(wasInFlight: Boolean, failures: Int): Decision {
        val f = if (wasInFlight) failures + 1 else 0
        return Decision(f, f >= PLUGINS_OFF_AT, f >= RESET_AT)
    }
}
