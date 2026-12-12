package com.expressive.keyboard

import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * 12.1.0 beta 85: has Android compiled the app with its baseline profile? After an install the code runs in the interpreter and the JIT
 * until the system's idle compile has used the profile (it runs when the phone is idle and charging), so a profile taken soon after an
 * install mostly measures that. Read by reflection from androidx.profileinstaller's ProfileVerifier; call it off the main thread (it waits
 * for the check to finish, at most 8 seconds). Says only numbers and yes/no.
 */
internal object CompileStatus {
    fun read(): String = runCatching {
        val cls = Class.forName("androidx.profileinstaller.ProfileVerifier")
        val future = cls.getMethod("getCompilationStatusAsync").invoke(null) as Future<*>
        val st = future.get(8, TimeUnit.SECONDS) ?: return "baseline profile: no answer"
        val c = st.javaClass
        val code = c.getMethod("getProfileInstallResultCode").invoke(st)
        val compiled = c.getMethod("isCompiledWithProfile").invoke(st) as Boolean
        val queued = c.getMethod("hasProfileEnqueuedForCompilation").invoke(st) as Boolean
        "baseline profile: compiled with it " + (if (compiled) "yes" else "no") + ", waiting for the system to compile it " +
            (if (queued) "yes" else "no") + ", result code " + code
    }.getOrElse { "baseline profile: could not be read (" + it.javaClass.simpleName + ")" }
}
