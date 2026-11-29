package com.puneet.friday.actions

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.IBinder
import android.os.RemoteException
import android.os.SystemClock
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal object ShizukuVolume {
    const val MANAGER = "moe.shizuku.privileged.api"
    const val PERMISSION_REQUEST = 405
    enum class Access { STOPPED, NEEDS_PERMISSION, GRANTED }

    fun access(): Access = try {
        when {
            !Shizuku.pingBinder() || Shizuku.isPreV11() -> Access.STOPPED
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Access.GRANTED
            else -> Access.NEEDS_PERMISSION
        }
    } catch (_: RuntimeException) {
        Access.STOPPED
    }

    /** Runs on the volume worker. Never requests permission during a spoken command. */
    fun adjust(context: Context, audio: AudioManager, target: Int, current: () -> Boolean) {
        if (access() != Access.GRANTED || !current() || audio.mode != AudioManager.MODE_NORMAL) return
        val args = Shizuku.UserServiceArgs(ComponentName(context, VolumeKeyService::class.java))
            .processNameSuffix("volume_keys").daemon(false).tag("friday_volume").version(1)
        val connected = CountDownLatch(1)
        var keys: IVolumeKeys? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                keys = IVolumeKeys.Stub.asInterface(binder)
                connected.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) {
                connected.countDown()
            }
        }
        try {
            Shizuku.bindUserService(args, connection)
            if (!connected.await(5, TimeUnit.SECONDS)) return
            val service = keys ?: return
            val level = { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }
            stepToVolume(target, level) { raise, before ->
                if (!current() || audio.mode != AudioManager.MODE_NORMAL || level() != before) return@stepToVolume false
                if (!service.step(raise)) return@stepToVolume false
                val deadline = SystemClock.elapsedRealtime() + 350
                while (level() == before && SystemClock.elapsedRealtime() < deadline && current()) {
                    SystemClock.sleep(25)
                }
                true
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: RemoteException) {
            // The companion stopped. The caller reads the final level from Android.
        } catch (_: RuntimeException) {
            // Permission may have been revoked since the initial check.
        } finally {
            try {
                Shizuku.unbindUserService(args, connection, true)
            } catch (_: RuntimeException) {
                // The companion can disappear during a command.
            }
        }
    }
}
