package com.appthere.loki.kit

import android.app.Activity
import android.content.Context

/**
 * The app's running activity, which the kit's clipboard and printing act through. The app attaches each activity
 * as it is created and as it comes to the front (the visible window, not the one created last), and detaches it as
 * it is destroyed. Null before the first activity and after the last.
 */
object HostActivity {
    @Volatile
    var current: Activity? = null
        private set

    /**
     * The application's context, kept from the first activity attached: it lasts as long as the process, so a save
     * that outlives its window ([usersFiles]) still reaches the app's storage.
     */
    @Volatile
    var context: Context? = null
        private set

    /** [activity] is the one in front now. */
    fun attach(activity: Activity) {
        current = activity
        context = activity.applicationContext
    }

    /** [activity] is going away; the holder keeps another that has since come to the front. */
    fun detach(activity: Activity) {
        if (current === activity) current = null
    }
}
