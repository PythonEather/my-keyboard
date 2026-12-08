package com.expressive.keyboard

/*
 * 12.1.0 beta 53, PocketLight Phase 3: the numbers of the PocketLight contract (docs/POCKETLIGHT.md).
 *
 *   engine   a whole number in the plugin header. Missing means 1. This app has engine 1.
 *   version  a whole number in a kb-map or kb-entity file. Missing means 1. This app reads version 1.
 *
 * A higher number is refused with a message telling the user to update the app. Nothing else about old plugins changes.
 * No Android classes here, so it is unit-tested on a plain JVM.
 */
object PocketLightContract {
    /** The engine this app has. Scripts read it with `kb.engine()`. */
    const val ENGINE = 1

    /** The version of map and entity files this app reads. */
    const val FILE_VERSION = 1

    /** A whole number of 1 or more, or null for anything else (text, true/false, 0, negative, 1.5). */
    fun wholeNumber(v: Any?): Long? {
        val n = when (v) {
            is Int -> v.toLong()
            is Long -> v
            is Short -> v.toLong()
            is Double -> if (v.isFinite() && v == Math.floor(v) && v < 9.0e15) v.toLong() else return null
            is Float -> if (v.isFinite() && v == Math.floor(v.toDouble()).toFloat() && v < 9.0e15f) v.toLong() else return null
            else -> return null
        }
        return n.takeIf { it >= 1 }
    }

    /** The header's `engine` (null when the field is missing). Throws the message the user sees when the plugin cannot be installed. */
    fun checkEngine(v: Any?): Int {
        if (v == null) return 1
        val n = wholeNumber(v) ?: throw IllegalArgumentException("engine: expected a whole number, 1 or more")
        if (n > ENGINE) {
            throw IllegalArgumentException(
                "This plugin needs a newer Expressive Keyboard Pro (it asks for engine $n, this app has engine $ENGINE). Update the app to use it"
            )
        }
        return n.toInt()
    }

    /**
     * The `version` of a map or entity file (null when the field is missing). Returns true when the file may be read.
     * A higher version is refused: it adds a problem that names the file. A value that is not a whole number adds a problem too,
     * but the file is still read as version 1, so a file that already used the word for something else keeps working.
     */
    fun checkFileVersion(path: String, v: Any?, problems: MutableList<String>): Boolean {
        if (v == null) return true
        val n = wholeNumber(v)
        if (n == null) {
            problems += "$path: \"version\" must be a whole number, 1 or more; read as version $FILE_VERSION"
            return true
        }
        if (n > FILE_VERSION) {
            problems += "$path: needs a newer Expressive Keyboard Pro (this file is version $n, this app reads version $FILE_VERSION). Update the app to use it"
            return false
        }
        return true
    }
}
