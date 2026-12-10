package io.github.ac50.pintodo

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.ac50.pintodo.ui.PinTodoTheme
import io.github.ac50.pintodo.ui.TodoRows
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The foreground service that holds the floating panel; the notification it has to carry is the ongoing one. */
class OverlayService : Service() {
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var panel: Panel? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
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
        return START_STICKY
    }

    override fun onDestroy() {
        removePanel()
        instance = null
        super.onDestroy()
    }

    /** Shows the panel while the overlay is on and allowed, and removes it otherwise. */
    fun updateOverlay() {
        if (!model.overlayOn || !Settings.canDrawOverlays(this)) removePanel() else if (panel == null) addPanel()
    }

    private fun addPanel() {
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Keep the window between the bars even when the app below hides them, as the drag clamp assumes.
            isFitInsetsIgnoringVisibility = true
            x = model.overlayX
            y = model.overlayY
        }
        val view = ComposeView(this)
        val onTitle = titleTouches(view, params)
        view.setContent { PinTodoTheme { Content(onTitle) } }
        val panel = Panel(view)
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
     * A drag on the title moves the window with the finger, in screen coordinates and kept between the system bars,
     * so the position it keeps and saves is always where the window is; a tap expands or collapses the list.
     */
    private fun titleTouches(view: View, params: LayoutParams): (MotionEvent) -> Boolean {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var fromX = 0
        var fromY = 0
        var moved = false
        fun moveTo(x: Int, y: Int) {
            val metrics = windows.currentWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            params.x = x.coerceAtMost(metrics.bounds.width() - bars.left - bars.right - view.width).coerceAtLeast(0)
            params.y = y.coerceAtMost(metrics.bounds.height() - bars.top - bars.bottom - view.height).coerceAtLeast(0)
            windows.updateViewLayout(view, params)
        }
        fun follow(event: MotionEvent) {
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            if (hypot(dx, dy) > slop) moved = true
            if (moved) moveTo(fromX + dx.roundToInt(), fromY + dy.roundToInt())
        }
        return { event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    moveTo(params.x, params.y)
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
                        model.overlayX = params.x
                        model.overlayY = params.y
                    } else if (up) {
                        model.overlayExpanded = !model.overlayExpanded
                    }
                }
            }
            true
        }
    }

    @Composable
    private fun Content(onTitle: (MotionEvent) -> Boolean) {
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
                        model.list.headline,
                        Modifier
                            .weight(1f)
                            // At the screen's edge a drag would otherwise start the system's back gesture.
                            .systemGestureExclusion()
                            .pointerInteropFilter(onTouchEvent = onTitle)
                            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton({
                        startActivity(Intent(this@OverlayService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("＋") }
                }
                if (model.overlayExpanded) TodoRows(model, Modifier.heightIn(max = 240.dp))
            }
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
                service != null -> service.updateOverlay()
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
private class Panel(val view: ComposeView) : SavedStateRegistryOwner {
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
