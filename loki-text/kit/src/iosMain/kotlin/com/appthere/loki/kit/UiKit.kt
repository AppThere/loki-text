@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSThread
import platform.Foundation.NSUUID
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait

/** The view controller on top, which a picker or the print sheet is presented from. Main thread only. */
fun topController(): UIViewController? {
    val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
    var vc = (windows.firstOrNull { it.keyWindow } ?: windows.firstOrNull())?.rootViewController ?: return null
    while (true) vc = vc.presentedViewController ?: return vc
}

/** Runs [block] on the main thread and waits for the value it hands to its callback. Never call on the main thread. */
fun <T> awaitOnMain(block: (done: (T) -> Unit) -> Unit): T? {
    if (NSThread.isMainThread) return null
    val sem = dispatch_semaphore_create(0)
    var out: T? = null
    var finished = false
    dispatch_async(dispatch_get_main_queue()) {
        block { v ->
            // A delegate can be told twice (a pick and then a dismissal); only the first answer counts.
            if (!finished) { finished = true; out = v; dispatch_semaphore_signal(sem) }
        }
    }
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER)
    return out
}

/** Runs [block] on the main thread (UIKit's pasteboard expects it, and asks there for permission to paste). */
fun <T> onMain(block: () -> T): T? = if (NSThread.isMainThread) block() else awaitOnMain<T> { done -> done(block()) }

/** Creates [path] and the folders above it when missing; whether it is there now. */
fun ensureDir(path: String): Boolean =
    NSFileManager.defaultManager.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)

/** A new, empty folder of [kind] under the app's temporary directory, so two documents of one name never share a file. */
fun stagingDir(kind: String): String? {
    val dir = NSTemporaryDirectory() + "$kind/" + NSUUID().UUIDString
    return dir.takeIf { ensureDir(it) }
}
