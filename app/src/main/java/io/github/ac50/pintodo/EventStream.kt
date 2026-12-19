package io.github.ac50.pintodo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.ac50.pintodo.core.Backoff
import io.github.ac50.pintodo.core.SseEvent
import io.github.ac50.pintodo.core.SseParser
import io.github.ac50.pintodo.core.SyncOutcome
import io.github.ac50.pintodo.core.SyncSettings
import io.github.ac50.pintodo.core.SyncTiming
import io.github.ac50.pintodo.core.SyncTrigger
import io.github.ac50.pintodo.core.asksForSync
import io.github.ac50.pintodo.core.streamWanted
import java.net.HttpURLConnection
import java.net.URI

/** GET /v1/events on its own thread while wanted (5.9 实时连接). Every member runs on the main thread, except [read],
 *  which runs on the reader thread. */
class EventStream(private val context: Context, private val model: Model) {
    private val main = Handler(Looper.getMainLooper())
    private val backoff = Backoff()

    /** The settings of the connection open now or of the reconnect waiting; null after stop(). */
    private var opened: SyncSettings? = null

    /** Set by the reader thread; stop() disconnects it from the main thread. */
    @Volatile
    private var connection: HttpURLConnection? = null

    /** One more on every connect() and every stop(): what an older reader still posts is dropped. The reader thread
     *  reads it too, to end a connection it made after a stop(). */
    @Volatile
    private var generation = 0

    /** The screenOn of the last update(), so that ended() can tell whether the stream is still wanted. */
    private var screenOn = false

    /** Checks wanted() again: a /v1/sync 401 sets BadToken without a refresh, so update() may not have run since. */
    private val reconnect = Runnable { if (wanted()) connect() else stop() }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        // On a system thread.
        override fun onAvailable(network: Network) {
            main.post { reconnectNow() }
        }
    }
    private var callbackRegistered = false

    /** Opens, keeps or closes the stream so that it is open exactly while streamWanted(screenOn, model.syncSettings,
     *  model.syncOutcome); reopens it when syncSettings differ from those it opened with. */
    fun update(screenOn: Boolean) {
        this.screenOn = screenOn
        if (!wanted()) {
            stop()
            return
        }
        // Every refresh comes here: an open stream stays open, and a waiting reconnect keeps its interval.
        if (opened != model.syncSettings) {
            stop()
            connect()
        }
    }

    /** Screen on or network available: the backoff to zero and, when a reconnect is waiting, connect now. */
    fun reconnectNow() {
        backoff.reset()
        if (!main.hasCallbacks(reconnect)) return
        main.removeCallbacks(reconnect)
        if (wanted()) connect() else stop()
    }

    /** Closes the connection (disconnect()), drops a waiting reconnect, unregisters the network callback when it
     *  is registered (stop() also runs when nothing was ever opened), model.streamConnected = false. */
    fun stop() {
        generation += 1
        main.removeCallbacks(reconnect)
        // A blocked read on the reader thread throws at once.
        connection?.disconnect()
        connection = null
        opened = null
        unregisterCallback()
        model.streamConnected = false
    }

    private fun wanted(): Boolean = streamWanted(screenOn, model.syncSettings, model.syncOutcome)

    /** Starts a reader for model.syncSettings; only while wanted, so the address is valid. */
    private fun connect() {
        val settings = model.syncSettings
        val url = settings.eventsUrl ?: error("streamWanted checks addressIsValid")
        val token = settings.token
        opened = settings
        generation += 1
        val gen = generation
        registerCallback()
        Thread({ read(gen, url, token) }, "events").apply { isDaemon = true }.start()
    }

    /** Main thread: the server answered 200 (5.9: sync when the stream connects or reconnects). */
    private fun connected(gen: Int) {
        if (gen != generation) return
        // Unwanted since it opened (a /v1/sync 401 without a refresh): close it now.
        if (!wanted()) {
            stop()
            return
        }
        model.streamConnected = true
        model.syncEngine.request(SyncTrigger.STREAM_OPENED)
    }

    /** Main thread: an event came. The server sends one on connecting (5.8): only now has the connection worked. */
    private fun received(gen: Int, event: SseEvent) {
        if (gen != generation) return
        if (!wanted()) {
            stop()
            return
        }
        backoff.reset()
        if (event.asksForSync(model.board.state)) model.syncEngine.request(SyncTrigger.NOTICE)
    }

    /** Main thread: a 401 or a 3xx, handled as one from /v1/sync (5.9). No backoff reconnect follows. */
    private fun failed(gen: Int, outcome: SyncOutcome) {
        if (gen != generation) return
        model.syncOutcome = outcome
        stop()
    }

    /** Main thread: the reader ended. While still wanted, reconnect after the backoff; [opened] stays. */
    private fun ended(gen: Int) {
        if (gen != generation) return
        model.streamConnected = false
        if (wanted()) main.postDelayed(reconnect, backoff.next()) else stop()
    }

    /** Reader thread: one GET until the server closes it, no byte comes for LIVENESS_MS, or stop() disconnects it.
     *  What it learns goes to the main thread tagged with [gen]. Logs only the status code or the exception's class
     *  name. */
    private fun read(gen: Int, url: String, token: String) {
        var http: HttpURLConnection? = null
        try {
            http = URI(url).toURL().openConnection() as HttpURLConnection
            connection = http
            http.requestMethod = "GET"
            http.connectTimeout = SyncTiming.CONNECT_TIMEOUT_MS
            // No byte for this long, not even a ": ping": read throws SocketTimeoutException, the stream is gone (5.9).
            http.readTimeout = SyncTiming.LIVENESS_MS.toInt()
            http.useCaches = false
            http.instanceFollowRedirects = false
            http.setRequestProperty("Authorization", "Bearer $token")
            http.setRequestProperty("Accept", "text/event-stream")
            // Compressed, the bytes would be held back by proxies and HttpURLConnection, and no ping would arrive.
            http.setRequestProperty("Accept-Encoding", "identity")
            when (val code = http.responseCode) {
                200 -> {
                    main.post { connected(gen) }
                    val parser = SseParser()
                    val buffer = ByteArray(8192)
                    val input = http.inputStream
                    // A stop() before the connection existed found nothing to disconnect: this ends it.
                    while (gen == generation) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        for (event in parser.feed(buffer, n)) main.post { received(gen, event) }
                    }
                }
                401, in 300..399 -> main.post { failed(gen, SyncOutcome.ofStatus(code)) }
                // Ended like a lost connection: reconnect after the backoff.
                else -> Log.w("PinTodo", "Event stream not opened: HTTP $code")
            }
        } catch (e: Exception) {
            // IOException: no network, the liveness timeout, stop()'s disconnect. Any other exception (a system that
            // denies the app the network, a control character in the token) must not end the process either.
            if (gen == generation) Log.w("PinTodo", "Event stream ended: ${e.javaClass.simpleName}")
        } finally {
            // This reader's own connection: the field may already hold a newer one.
            http?.disconnect()
            main.post { ended(gen) }
        }
    }

    /** Registering again throws, as does unregistering one never registered: both go through the flag. */
    private fun registerCallback() {
        if (callbackRegistered) return
        connectivity.registerDefaultNetworkCallback(networkCallback)
        callbackRegistered = true
    }

    private fun unregisterCallback() {
        if (!callbackRegistered) return
        connectivity.unregisterNetworkCallback(networkCallback)
        callbackRegistered = false
    }
}
