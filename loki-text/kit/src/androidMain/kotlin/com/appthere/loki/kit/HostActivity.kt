package com.appthere.loki.kit

import android.app.Activity
import android.content.Context
import java.lang.ref.WeakReference

/**
 * The app's running activity, which the kit's clipboard and printing act through. The app attaches each activity
 * as it is created and as it comes to the front (the visible window, not the one created last), and detaches it as
 * it is destroyed. Null before the first activity and after the last. Both are held weakly, so the holder never keeps
 * a window alive that Android has finished with, even one whose detach never came.
 */
object HostActivity {
    @Volatile
    private var currentRef: WeakReference<Activity>? = null

    @Volatile
    private var contextRef: WeakReference<Context>? = null

    val current: Activity? get() = currentRef?.get()

    /**
     * The application's context, kept from the first activity attached: it lasts as long as the process, so a save
     * that outlives its window ([usersFiles]) still reaches the app's storage.
     */
    val context: Context? get() = contextRef?.get()

    /** [activity] is the one in front now. */
    fun attach(activity: Activity) {
        currentRef = WeakReference(activity)
        contextRef = WeakReference(activity.applicationContext)
    }

    /** [activity] is going away; the holder keeps another that has since come to the front. */
    fun detach(activity: Activity) {
        if (current === activity) currentRef = null
    }
}
