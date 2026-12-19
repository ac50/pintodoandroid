package io.github.ac50.pintodo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.style.StrikethroughSpan
import android.widget.RemoteViews
import android.widget.RemoteViews.RemoteCollectionItems
import io.github.ac50.pintodo.core.SyncTrigger
import io.github.ac50.pintodo.core.Todo
import io.github.ac50.pintodo.core.isDoneAt
import io.github.ac50.pintodo.core.status
import io.github.ac50.pintodo.core.timeLabel
import io.github.ac50.pintodo.ui.statusColor
import java.util.UUID

/** The home screen widget: the same list as the app, with the circles ticking todos done. */
class TodoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, context.model)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE) return super.onReceive(context, intent)
        val id = runCatching { UUID.fromString(intent.getStringExtra(EXTRA_ID)) }.getOrNull() ?: return
        // The tick is saved first, without waiting for the network; then one sync attempt (5.9 点小组件).
        finishLater { done ->
            context.model.toggle(id)
            context.model.syncEngine.syncFromBroadcast(SyncTrigger.WIDGET, done)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "io.github.ac50.pintodo.TOGGLE"
        const val EXTRA_ID = "id"

        fun update(context: Context, model: Model) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodoWidget::class.java))
            if (ids.isEmpty()) return
            val toggle = Intent(context, TodoWidget::class.java).setAction(ACTION_TOGGLE)
            val items = RemoteCollectionItems.Builder().setViewTypeCount(1).setHasStableIds(true)
            model.rows.forEach { items.addItem(it.id.mostSignificantBits, row(context, model, it)) }
            val views = RemoteViews(context.packageName, R.layout.widget).apply {
                setTextViewText(R.id.headline, model.headline)
                setOnClickPendingIntent(R.id.header, context.openAppIntent())
                setPendingIntentTemplate(
                    R.id.list,
                    PendingIntent.getBroadcast(context, 0, toggle, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE),
                )
                setRemoteAdapter(R.id.list, items.build())
            }
            manager.updateAppWidget(ids, views)
        }

        private fun row(context: Context, model: Model, todo: Todo) = RemoteViews(context.packageName, R.layout.widget_row).apply {
            val done = todo.isDoneAt(model.now, model.zone)
            val title = SpannableStringBuilder(todo.title)
            if (done) title.setSpan(StrikethroughSpan(), 0, title.length, 0)
            if (todo.isDaily) title.append(" ↻")
            setTextViewText(R.id.mark, if (done) "✓" else "○")
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.time, todo.timeLabel(model.now, model.zone).orEmpty())
            val color = statusColor(todo.status(model.now, model.zone))
            for (view in intArrayOf(R.id.mark, R.id.title, R.id.time)) setColorStateList(view, "setTextColor", color)
            setOnClickFillInIntent(R.id.mark, Intent().putExtra(EXTRA_ID, todo.id.toString()))
        }
    }
}
