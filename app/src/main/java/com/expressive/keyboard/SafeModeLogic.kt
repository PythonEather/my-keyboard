package com.expressive.keyboard

/**
 * Keyboard safe mode, the decision part (the part that touches files is in BetaRuntime.kt). A start is "in flight" from the moment the
 * keyboard begins to start until it has been on screen for a moment. If the process dies while a start is in flight, the next start
 * finds the flag still set. 12.1.0 beta 5: it is a failed start only if the app also recorded a real crash (an uncaught exception).
 * A process that Android simply ended (out of memory, a swipe away) leaves no crash record and is not counted, not even as a
 * clean start. Two failed starts in a row start without your own plugins. Settings are never reset by safe mode any more.
 * Pure logic, see SafeModeLogicTest.
 */
internal object SafeModeLogic {
    /** Two failed starts in a row: start without plugins. */
    const val PLUGINS_OFF_AT = 2

    data class Decision(val failures: Int, val pluginsOff: Boolean)

    fun decide(wasInFlight: Boolean, crashRecorded: Boolean, failures: Int): Decision {
        val f = when {
            !wasInFlight -> 0
            crashRecorded -> failures + 1
            else -> failures
        }
        // plugins stay off only after a recorded crash: a count left over from an older version, then a kill, must not switch them off
        return Decision(f, wasInFlight && crashRecorded && f >= PLUGINS_OFF_AT)
    }
}
