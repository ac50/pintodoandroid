package io.github.ac50.pintodo

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.ac50.pintodo.core.TodoStatus
import io.github.ac50.pintodo.core.hugsRight
import io.github.ac50.pintodo.ui.PinTodoTheme
import io.github.ac50.pintodo.ui.TodoRows
import io.github.ac50.pintodo.ui.statusColor
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The foreground service that holds the floating panel and, while the screen is on, the /v1/events stream (5.9);
 *  the notification it has to carry is the ongoing one. */
class OverlayService : Service() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var panel: Panel? = null

    /** In edge mode, whether the panel hugs the right edge of the screen and not the left. */
    private var right by mutableStateOf(false)

    /** Whether the window was last placed for edge mode. */
    private var edged = false

    private lateinit var stream: EventStream
    private var screenOn = false

    /** Screen on and off, which only a receiver registered at run time gets. */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    // Waking from screen-off is a check (5.7). It runs before the reconnect: streamConnected is still
                    // the false stop() left at screen-off, so its step 1 syncs ("刚醒来一律当作没连着").
                    model.check()
                    stream.reconnectNow()
                    updateStream()
                }
                // 5.9: the stream is closed while the screen is off.
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    updateStream()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        right = model.overlayRight
        stream = EventStream(this, model)
        screenOn = getSystemService(PowerManager::class.java).isInteractive
        registerReceiver(
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
            RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(Notifications.ONGOING_ID, Notifications.ongoing(this, model))
        } catch (e: Exception) {
            Log.w("PinTodo", "Could not run the overlay service in the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        updateOverlay()
        updateStream()
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        // No service, no stream (5.9); stop() also sets streamConnected to false.
        stream.stop()
        removePanel()
        instance = null
        super.onDestroy()
    }

    /**
     * Shows the panel while the overlay is on and allowed, and removes it otherwise. A switch of modes keeps the panel
     * near where it was: into edge mode it takes the nearer edge, out of it the spot that edge gave it.
     */
    fun updateOverlay() {
        val panel = panel
        when {
            !model.overlayOn || !Settings.canDrawOverlays(this) -> removePanel()
            panel == null -> addPanel()
            // Only a switch places the window again: any other refresh may come in the middle of a drag.
            model.edgeOn != edged -> with(panel) {
                if (model.edgeOn) hug(view, params.x) else model.overlayX = edgeLeft(view)
                place(params)
                windows.updateViewLayout(view, params)
            }
        }
    }

    /** Opens, keeps or closes the /v1/events stream for the screen state and the sync settings. */
    fun updateStream() = stream.update(screenOn)

    private fun addPanel() {
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Keep the window between the bars even when the app below hides them, as the drag clamp assumes.
            isFitInsetsIgnoringVisibility = true
        }
        place(params)
        val view = ComposeView(this)
        val onTitle = titleTouches(view, params)
        view.setContent { PinTodoTheme { Content(onTitle) } }
        val panel = Panel(view, params)
        try {
            windows.addView(view, params)
            this.panel = panel
        } catch (e: Exception) {
            Log.w("PinTodo", "Could not show the floating panel", e)
        }
    }

    private fun removePanel() {
        val panel = panel ?: return
        this.panel = null
        windows.removeView(panel.view)
        panel.destroy()
    }

    /**
     * Sets [params] to where the window's mode puts it: against its edge, or at the remembered x; at the remembered y
     * in both. The caller applies them.
     */
    private fun place(params: LayoutParams) {
        edged = model.edgeOn
        params.gravity = Gravity.TOP or if (edged && right) Gravity.RIGHT else Gravity.LEFT
        params.x = if (edged) 0 else model.overlayX
        params.y = model.overlayY
    }

    /** The size of the area between the system bars, in which the window's x and y are measured. */
    private fun area(): Size {
        val metrics = windows.currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
        )
        return Size(metrics.bounds.width() - bars.left - bars.right, metrics.bounds.height() - bars.top - bars.bottom)
    }

    /** Moves the window to [x], [y] from the area's top left, kept inside the area, so its position is where it is. */
    private fun moveTo(view: View, params: LayoutParams, x: Int, y: Int) {
        val area = area()
        params.x = x.coerceAtMost(area.width - view.width).coerceAtLeast(0)
        params.y = y.coerceAtMost(area.height - view.height).coerceAtLeast(0)
        windows.updateViewLayout(view, params)
    }

    /** Where the window's left is while it hugs its edge, measured as [moveTo] does. */
    private fun edgeLeft(view: View): Int = if (right) area().width - view.width else 0

    /** Picks the edge nearer to the window when its left is at [left], and remembers it; the window does not move. */
    private fun hug(view: View, left: Int) {
        right = hugsRight(left, view.width, area().width)
        model.overlayRight = right
    }

    /**
     * A drag on the title moves the window with the finger, in screen coordinates and kept between the system bars,
     * so the position it keeps and saves is always where the window is; a tap expands or collapses the list.
     * In edge mode every touch ends with the window against an edge again: the nearer one after a drag.
     */
    private fun titleTouches(view: View, params: LayoutParams): (MotionEvent) -> Boolean {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var fromX = 0
        var fromY = 0
        var moved = false
        fun follow(event: MotionEvent) {
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            if (hypot(dx, dy) > slop) moved = true
            if (moved) moveTo(view, params, fromX + dx.roundToInt(), fromY + dy.roundToInt())
        }
        return { event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    if (model.edgeOn) {
                        // The same place, measured from the left as the drag needs.
                        params.gravity = Gravity.TOP or Gravity.LEFT
                        params.x = edgeLeft(view)
                    }
                    moveTo(view, params, params.x, params.y)
                    fromX = params.x
                    fromY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> follow(event)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Compose reports a cancel at (0, 0), so a cancelled drag stays where the last move left it.
                    val up = event.actionMasked == MotionEvent.ACTION_UP
                    if (up) follow(event)
                    if (moved) {
                        if (model.edgeOn) hug(view, params.x) else model.overlayX = params.x
                        model.overlayY = params.y
                    } else if (up) {
                        model.overlayExpanded = !model.overlayExpanded
                    }
                    if (model.edgeOn) {
                        // After a tap too: left as the drag measures it, the window would not keep to its edge when it folds.
                        place(params)
                        windows.updateViewLayout(view, params)
                    }
                }
            }
            true
        }
    }

    @Composable
    private fun Content(onTitle: (MotionEvent) -> Boolean) {
        if (model.edgeOn && !model.overlayExpanded) return Tab()
        Surface(
            Modifier.padding(6.dp),
            shape = RoundedCornerShape(12.dp),
            color = colorResource(R.color.panel_background),
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 4.dp,
        ) {
            Column(Modifier.width(220.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        model.headline,
                        Modifier
                            .weight(1f)
                            // At the screen's edge a drag would otherwise start the system's back gesture.
                            .systemGestureExclusion()
                            .pointerInteropFilter(onTouchEvent = onTitle)
                            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    // Narrower than Material's 58dp: beside both, the headline keeps its one line with a two-digit count too.
                    val narrow = Modifier.width(48.dp)
                    TextButton({
                        startActivity(Intent(this@OverlayService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }, narrow) { Text("＋") }
                    if (model.edgeOn) {
                        TextButton({ model.overlayExpanded = false }, narrow.semantics { contentDescription = "折叠" }) {
                            Text(if (right) "›" else "‹")
                        }
                    }
                }
                if (model.overlayExpanded) TodoRows(model, Modifier.heightIn(max = 240.dp))
            }
        }
    }

    /** The panel folded in edge mode: a bar on the edge, as high up as the panel, in the colour of what needs attention. */
    @Composable
    private fun Tab() {
        val status = model.attention
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(24.dp, 64.dp)
                // A swipe in from the screen's edge would otherwise be the system's back gesture.
                .systemGestureExclusion()
                .semantics {
                    contentDescription = "展开待办"
                    onClick {
                        model.overlayExpanded = true
                        true
                    }
                }
                .pointerInteropFilter {
                    // On the touch itself: a swipe in from the edge opens it just as a tap does.
                    if (it.actionMasked == MotionEvent.ACTION_DOWN) model.overlayExpanded = true
                    true
                },
            contentAlignment = if (right) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Surface(
                Modifier.size(8.dp, 64.dp),
                shape = if (right) RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                else RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp),
                color = colorResource(if (status == TodoStatus.NORMAL) R.color.todo_done else statusColor(status)),
                shadowElevation = 2.dp,
            ) {}
        }
    }

    companion object {
        private var instance: OverlayService? = null

        /** Starts, updates or stops the service so that it runs exactly while the overlay or the ongoing notification is on. */
        fun sync(context: Context, model: Model) {
            val service = instance
            val intent = Intent(context, OverlayService::class.java)
            when {
                !model.overlayOn && !model.ongoingOn -> if (service != null) context.stopService(intent)
                service != null -> {
                    service.updateOverlay()
                    service.updateStream()
                }
                else -> try {
                    context.startForegroundService(intent)
                } catch (e: Exception) {
                    Log.w("PinTodo", "Could not start the overlay service", e)
                }
            }
        }
    }
}

/** A window's view with the lifecycle and saved state Compose needs outside an activity; resumed until [destroy]. */
private class Panel(val view: ComposeView, val params: LayoutParams) : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry = saved.savedStateRegistry

    init {
        saved.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
    }

    fun destroy() {
        lifecycle.currentState = Lifecycle.State.DESTROYED
    }
}
