package io.github.ac50.pintodo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.timeLabel

object Notifications {
    const val ONGOING_ID = 1
    private const val ALERT_ID = 2
    private const val ONGOING = "ongoing"
    private const val ALERT = "alert"

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(ONGOING, "常驻", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(ALERT, "提醒", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    /** The silent, lasting notification that lists the undone todos. */
    fun ongoing(context: Context, model: Model): Notification {
        val undone = model.list.undone
        val lines = Notification.InboxStyle()
        for (todo in undone) {
            lines.addLine(listOfNotNull(todo.title, todo.timeLabel(model.now, model.zone)).joinToString("  "))
        }
        return Notification.Builder(context, ONGOING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(model.list.headline)
            .setContentText(undone.joinToString("、") { it.title })
            .setStyle(lines)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(context.openAppIntent())
            .build()
    }

    /** Shows the ongoing notification while the overlay or the notification itself is on, and removes it otherwise. */
    fun updateOngoing(context: Context, model: Model) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (model.overlayOn || model.ongoingOn) manager.notify(ONGOING_ID, ongoing(context, model)) else manager.cancel(ONGOING_ID)
    }

    /** Announces the todos that came due, replacing the previous announcement. */
    fun showAlert(context: Context, todos: List<Todo>) {
        val notification = Notification.Builder(context, ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("该做了")
            .setContentText(todos.joinToString("、") { it.title })
            .setAutoCancel(true)
            .setContentIntent(context.openAppIntent())
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
    }
}
