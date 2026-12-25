package com.android.launcher3.util

import java.util.concurrent.ExecutorService

/**
 * JVM stand-in for Launcher3's TestUtil, which needs TAPL and UiAutomator.
 * Only what the Lunch Heir tests and their harness call.
 */
object TestUtil {
    /** Runs [task] on [executor] and waits; a failure in the task fails the caller. */
    @JvmStatic
    fun runOnExecutorSync(executor: ExecutorService, task: Runnable) {
        executor.submit(task).get()
    }
}
