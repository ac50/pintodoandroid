package io.github.ac50.pintodo

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Instant

/** Runs a check when the alarm goes off, after booting or updating, and when the clock or time zone changes. Its
 *  step-1 sync tries once (5.9); after booting or updating the periodic sync is set again. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = finishLater { done ->
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            SyncAlarm.update(context, context.model.syncSettings.enabled)
        }
        context.model.check(fromBroadcast = true, then = done)
    }

    companion object {
        /** Sets the one alarm, replacing any earlier one, to run a check at [at]. */
        fun schedule(context: Context, at: Instant) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val check = PendingIntent.getBroadcast(
                context, 0, Intent(context, CheckReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), check)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), check)
            }
        }
    }
}
