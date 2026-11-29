package com.puneet.friday.actions

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/** Debug trial. Inspect only Android Settings during the panel this command opened. */
class MediaVolumePanelService : AccessibilityService() {
    private data class Request(val owner: Activity, val target: Int, val before: Int, val deadline: Long, var sent: Boolean = false)
    private var request: Request? = null
    private val handler = Handler(Looper.getMainLooper())
    private val poll = Runnable { inspectPanel() }

    override fun onServiceConnected() { VolumePanel.service = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (request != null && event?.packageName == SETTINGS) schedule(40)
    }
    override fun onInterrupt() = end()
    override fun onDestroy() {
        end()
        if (VolumePanel.service === this) VolumePanel.service = null
        super.onDestroy()
    }

    internal fun open(owner: Activity, before: Int, target: Int): Boolean {
        if (Build.VERSION.SDK_INT < 29 || request != null || !owner.hasWindowFocus() || DeviceLock.isLocked(owner)) return false
        val panel = Intent(Settings.Panel.ACTION_VOLUME).setPackage(SETTINGS)
        val info = owner.packageManager.resolveActivity(panel, 0)?.activityInfo ?: return false
        if (info.packageName != SETTINGS || info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0) return false
        request = Request(owner, target, before, SystemClock.uptimeMillis() + 3500)
        try {
            owner.startActivityForResult(panel.setClassName(info.packageName, info.name), PANEL_REQUEST)
        } catch (_: RuntimeException) {
            request = null
            return false
        }
        schedule(120)
        return true
    }

    internal fun cancel(owner: Activity) {
        if (request?.owner === owner) end()
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, delay)
    }

    private fun inspectPanel() {
        val pending = request ?: return
        val audio = getSystemService(AudioManager::class.java)
        if (pending.owner.isDestroyed || pending.owner.isFinishing || DeviceLock.isLocked(this) ||
            audio == null || audio.mode != AudioManager.MODE_NORMAL || SystemClock.uptimeMillis() >= pending.deadline) {
            end()
            return
        }
        val level = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (level == pending.target || level != pending.before) {
            end()
            return
        }
        if (!pending.sent) {
            val root = rootInActiveWindow
            if (root?.packageName == SETTINGS) {
                val slider = findMediaSlider(root)
                val range = slider?.rangeInfo
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
                if (slider != null && range != null && range.max > range.min && max > min &&
                    (min + (max - min) * (range.current - range.min) / (range.max - range.min)).roundToInt() == level &&
                    slider.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)) {
                    val value = range.min + (range.max - range.min) * (pending.target - min) / (max - min)
                    val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
                    pending.sent = true
                    val accepted = slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args)
                    Log.d("FridayVolumePanel", "setProgress accepted=$accepted before=$level target=${pending.target}")
                    if (!accepted) { end(); return }
                }
            }
        }
        schedule(90)
    }

    private fun findMediaSlider(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val title = root.findAccessibilityNodeInfosByText("Media volume")
            .singleOrNull { it.text?.toString() == "Media volume" && it.isVisibleToUser } ?: return null
        var row = title.parent
        while (row != null) {
            val sliders = ArrayList<AccessibilityNodeInfo>()
            collectSliders(row, sliders)
            if (sliders.isNotEmpty()) return sliders.singleOrNull()
            row = row.parent
        }
        return null
    }

    private fun collectSliders(node: AccessibilityNodeInfo, found: MutableList<AccessibilityNodeInfo>) {
        if (node.className == "android.widget.SeekBar" && node.isVisibleToUser && node.isEnabled) found.add(node)
        for (index in 0 until node.childCount) node.getChild(index)?.let { collectSliders(it, found) }
    }

    private fun end() {
        val pending = request ?: return
        request = null
        handler.removeCallbacks(poll)
        pending.owner.finishActivity(PANEL_REQUEST)
    }
    private companion object {
        const val SETTINGS = "com.android.settings"
        const val PANEL_REQUEST = 407
    }
}

internal object VolumePanel {
    @Volatile var service: MediaVolumePanelService? = null
    fun available(activity: Activity) = service != null && activity.getSharedPreferences("volume_panel", 0).getBoolean("allowed", false)
    fun open(owner: Activity, before: Int, target: Int) = service?.open(owner, before, target) == true
    fun cancel(owner: Activity) { service?.cancel(owner) }
}
