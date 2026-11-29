package com.puneet.friday.actions

import android.app.Activity

/** The Settings-panel accessibility trial ships only in debug. */
internal object VolumePanel {
    fun available(activity: Activity) = false
    fun open(owner: Activity, before: Int, target: Int) = false
    fun cancel(owner: Activity) = Unit
}
