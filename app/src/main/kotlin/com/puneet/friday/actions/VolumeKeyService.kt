package com.puneet.friday.actions

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Shizuku starts this binder in its own process after the user grants Friday access. */
class VolumeKeyService : IVolumeKeys.Stub() {
    override fun step(raise: Boolean): Boolean {
        val key = if (raise) "KEYCODE_VOLUME_UP" else "KEYCODE_VOLUME_DOWN"
        val process = try {
            ProcessBuilder("/system/bin/input", "keyevent", key).start()
        } catch (_: IOException) {
            return false
        }
        return try {
            process.waitFor(2, TimeUnit.SECONDS) && process.exitValue() == 0
        } finally {
            process.destroyForcibly()
        }
    }

    override fun destroy() {
        exitProcess(0)
    }
}
