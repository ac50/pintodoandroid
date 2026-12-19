package io.github.ac50.pintodo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.github.ac50.pintodo.core.SyncTiming

/** The ~15-minute sync (5.9 安卓的定时同步): a check, whose step 1 is the sync. Its own component, so its
 *  PendingIntent never equals CheckReceiver's reminder alarm (request code 0, FLAG_UPDATE_CURRENT). */
class SyncAlarm : BroadcastReceiver() {
    /** Sets the next one first (one-shot alarms, 5.9), then runs a check whose sync tries once. */
    override fun onReceive(context: Context, intent: Intent) = finishLater { done ->
        val model = context.model
        update(context, model.syncSettings.enabled)
        model.check(fromBroadcast = true, then = done)
    }

    companion object {
        /** setAndAllowWhileIdle(RTC_WAKEUP, now + PERIODIC_MS), one-shot, replacing the earlier one. Not exact:
         *  "about" 15 minutes, and it still fires in Doze. */
        fun arm(context: Context) {
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + SyncTiming.PERIODIC_MS, pendingIntent(context),
            )
        }

        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context))
        }

        /** arm when [on], cancel otherwise. */
        fun update(context: Context, on: Boolean) = if (on) arm(context) else cancel(context)

        private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, SyncAlarm::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** goAsync(), then [work]; the PendingResult finishes exactly once: when work calls done, or after
 *  BROADCAST_BUDGET_MS (5.9: 总时长不超过 8 秒), whichever is first. */
internal fun BroadcastReceiver.finishLater(work: (done: () -> Unit) -> Unit) {
    val pending = goAsync()
    val main = Handler(Looper.getMainLooper())
    // One runnable is both the budget timer and done, so either way it is removed and finishes once (main thread).
    val finish = object : Runnable {
        private var finished = false

        override fun run() {
            if (finished) return
            finished = true
            main.removeCallbacks(this)
            pending.finish()
        }
    }
    main.postDelayed(finish, SyncTiming.BROADCAST_BUDGET_MS)
    work(finish::run)
}
