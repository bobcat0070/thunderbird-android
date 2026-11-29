package com.fsck.k9.activity.compose

import android.app.Dialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * What the questions asked before a message is sent have in common.
 */
internal object SendChecks {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * Runs [work] off the main thread and hands its result to [onResult] on it, unless the activity is gone by then.
     */
    fun <T> run(activity: AppCompatActivity, work: () -> T, onResult: (T) -> Unit) {
        executor.execute {
            val result = work()
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) onResult(result)
            }
        }
    }

    /**
     * Takes [dialog] down when the activity goes away. The question is asked again the next time Send is pressed.
     */
    fun dismissWith(activity: AppCompatActivity, dialog: Dialog) {
        val observer = object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                dialog.dismiss()
            }
        }
        activity.lifecycle.addObserver(observer)
        dialog.setOnDismissListener { activity.lifecycle.removeObserver(observer) }
    }
}
