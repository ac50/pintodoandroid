package io.github.ac50.pintodo

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.ac50.pintodo.core.Backoff
import io.github.ac50.pintodo.core.PreCheckGate
import io.github.ac50.pintodo.core.SentRecord
import io.github.ac50.pintodo.core.SyncAnswer
import io.github.ac50.pintodo.core.SyncOutcome
import io.github.ac50.pintodo.core.SyncQueue
import io.github.ac50.pintodo.core.SyncRequest
import io.github.ac50.pintodo.core.SyncTiming
import io.github.ac50.pintodo.core.SyncTrigger
import io.github.ac50.pintodo.core.allows
import io.github.ac50.pintodo.core.outgoing
import io.github.ac50.pintodo.core.retriesItself
import io.github.ac50.pintodo.core.syncAnswer
import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant
import java.util.concurrent.Executors

/** The one POST /v1/sync of the process (5.9). Every member runs on the main thread; only the HTTP exchange runs on
 *  its single-thread executor. */
class SyncEngine(private val context: Context, private val model: Model) {
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val queue = SyncQueue()
    private val backoff = Backoff()

    /** The wait of 5.7 step 1, shared by every check in [waiting]; null when no check waits. */
    private var gate: PreCheckGate? = null
    private var gateStart = 0L
    private val waiting = mutableListOf<() -> Unit>()

    /** Only checks no foreground caller waits on (a receiver's, the process-start one) wait at the gate, so its syncs
     *  try once (5.9). */
    private var gateFromBroadcast = false

    /** Receivers waiting for the request in flight to end. */
    private val broadcastDone = mutableListOf<() -> Unit>()

    /** Receivers whose records were saved after the request in flight took its snapshot: the sync after it carries
     *  them, so its end runs them; with no sync after it, the end of the one in flight does. */
    private val broadcastDoneNext = mutableListOf<() -> Unit>()

    /** The request in flight was started for a broadcast: its failure schedules no retry, and step 3's continuation
     *  of it is one too. */
    private var inFlightFromBroadcast = false

    /** One more on every settings change: an answer to a request sent before it speaks for the old settings. */
    private var settingsGen = 0

    private val debounce = Runnable { request(SyncTrigger.LOCAL_CHANGE) }
    private val retry = Runnable { request(SyncTrigger.RETRY) }
    private val gateTimer = Runnable { feedGate(PreCheckGate.Event.TIMER) }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        // On a system thread.
        override fun onAvailable(network: Network) {
            main.post { networkReturned() }
        }
    }
    private var callbackRegistered = false

    init {
        // Set at every process start; booting and updating start the process, and CheckReceiver sets it again.
        SyncAlarm.update(context, model.syncSettings.enabled)
        if (model.syncSettings.enabled) registerCallback()
    }

    /** Starts a sync now or queues the one follow-up. Nothing at all unless syncSettings.enabled, addressIsValid and
     *  syncOutcome.allows(trigger). Cancels a waiting backoff retry when it starts one. */
    fun request(trigger: SyncTrigger) {
        if (!canSync(trigger)) return
        if (!queue.request()) return
        inFlightFromBroadcast = false
        start()
    }

    /** After a local change: request(LOCAL_CHANGE) DEBOUNCE_MS after the last of a burst. Nothing when sync is off. */
    fun localChange() {
        if (!canSync(SyncTrigger.LOCAL_CHANGE)) return
        main.removeCallbacks(debounce)
        main.postDelayed(debounce, SyncTiming.DEBOUNCE_MS)
    }

    /** Model.preCheck (5.7 step 1): PreCheckGate when a sync would start and the stream is not connected; else proceed at once.
     *  [fromBroadcast]: no foreground caller waits on this check, so the requests it starts schedule no backoff retry
     *  (5.9) until a check one does wait on joins it; the gate's RETRY within PRE_CHECK_WAIT_MS stays. */
    fun beforeCheck(fromBroadcast: Boolean, proceed: () -> Unit) {
        if (model.streamConnected || !canSync(SyncTrigger.CHECK)) {
            proceed()
            return
        }
        waiting += proceed
        if (gate != null) {
            // A foreground caller waits now (say the app opened while the process-start check waited): the request
            // in flight and the gate's next ones are ordinary ones, retried on failure (5.9).
            if (!fromBroadcast) {
                // Nothing in flight: the gate's attempt already failed without an answer and, being a broadcast one,
                // left no retry; post the one an ordinary attempt would have.
                if (gateFromBroadcast && !queue.busy && model.syncOutcome.retriesItself && !main.hasCallbacks(retry)) {
                    main.postDelayed(retry, backoff.next())
                }
                gateFromBroadcast = false
                inFlightFromBroadcast = false
            }
            return
        }
        gateStart = SystemClock.elapsedRealtime()
        gate = PreCheckGate(gateStart)
        gateFromBroadcast = fromBroadcast
        main.postDelayed(gateTimer, SyncTiming.PRE_CHECK_WAIT_MS)
        checkSync()
    }

    /** One attempt for a broadcast (5.9): a waiting localChange is sent now, [done] runs once when the attempt ends;
     *  at once when nothing would start. While a request is in flight, the attempt is the sync right after it, which
     *  carries the change that request's snapshot missed (or, with none after it, the one in flight). That attempt
     *  schedules no retry. */
    fun syncFromBroadcast(trigger: SyncTrigger, done: () -> Unit) {
        // The waiting local change (the widget's own tick) goes out in this attempt, so it passes as a local change
        // would: after Refused only a local change syncs (5.9).
        val tick = main.hasCallbacks(debounce)
        if (!canSync(trigger) && !(tick && canSync(SyncTrigger.LOCAL_CHANGE))) {
            done()
            return
        }
        main.removeCallbacks(debounce)
        if (queue.busy) {
            // Its snapshot was taken before this receiver's change; finished hands done to the sync after it.
            broadcastDoneNext += done
            return
        }
        broadcastDone += done
        queue.request()
        inFlightFromBroadcast = true
        start()
    }

    /** After updateSyncSettings: SyncAlarm.update, the network callback registered only while on, and when off: the
     *  queued follow-up, the debounce, the retry and the backoff dropped, waiting checks proceeded. */
    fun settingsChanged() {
        settingsGen += 1
        val on = model.syncSettings.enabled
        SyncAlarm.update(context, on)
        if (on) {
            registerCallback()
            return
        }
        unregisterCallback()
        queue.dropQueued()
        main.removeCallbacks(debounce)
        main.removeCallbacks(retry)
        main.removeCallbacks(gateTimer)
        backoff.reset()
        gate = null
        runAll(waiting)
        // A request in flight runs them when it ends (it still ends normally, 5.9).
        if (!queue.busy) {
            runAll(broadcastDone)
            runAll(broadcastDoneNext)
        }
    }

    private fun canSync(trigger: SyncTrigger): Boolean {
        val s = model.syncSettings
        return s.enabled && s.addressIsValid && model.syncOutcome.allows(trigger)
    }

    /** Sends one request; queue.request() was true and canSync just passed. The snapshot is taken here, on the main
     *  thread; the executor gets only strings. */
    private fun start() {
        main.removeCallbacks(retry)
        val settings = model.syncSettings
        val url = settings.syncUrl ?: error("canSync checks addressIsValid")
        val token = settings.token
        val batch = model.board.outgoing()
        val since = model.board.state.lastSeq
        val body = SyncRequest(model.deviceId(), since, batch.todos, batch.results).toWire().toString()
        val sent = batch.sent
        val gen = settingsGen
        executor.execute {
            val (answer, answered) = exchange(url, token, body)
            main.post { finished(answer, answered, sent, since, gen) }
        }
    }

    /** Main thread: the request in flight ended with [answer]; [answered] when the server gave an HTTP status. */
    private fun finished(answer: SyncAnswer, answered: Boolean, sent: List<SentRecord>, since: Long, gen: Int) {
        // The settings changed while it was out: the answer speaks for the old ones.
        val stale = gen != settingsGen
        var again = false
        when (answer) {
            is SyncAnswer.Ok -> {
                // Applied even when stale or switched off (5.9: the request in flight ends normally).
                again = model.applySync(answer.response, sent, since)
                if (!stale) {
                    model.syncOutcome = SyncOutcome.Ok
                    model.lastSyncSuccess = Instant.now()
                }
                backoff.reset()
            }
            // A stale 401 must not turn the reset outcome back into BadToken and block the new settings' sync.
            is SyncAnswer.Failed -> if (!stale) {
                model.syncOutcome = answer.outcome
                if (answer.outcome.retriesItself && !inFlightFromBroadcast && model.syncSettings.enabled) {
                    main.postDelayed(retry, backoff.next())
                }
            }
        }
        feedGate(if (answered) PreCheckGate.Event.ANSWERED else PreCheckGate.Event.FAILED_WITHOUT_ANSWER)
        runAll(broadcastDone)
        // 5.9 step 3's "sync once more right away" is this follow-up; it skips the debounce.
        val follow = queue.finished()
        if ((follow || again) && canSync(SyncTrigger.FOLLOW_UP)) {
            if (!follow) queue.request()
            // A queued follow-up always answers a non-broadcast trigger: receivers wait for the request in flight
            // and never queue one. Step 3's continuation alone keeps the attempt's no-retry rule (5.9). The field
            // still holds the ended request's value: the queue stayed busy, so nothing started another.
            inFlightFromBroadcast = inFlightFromBroadcast && !follow
            // This request carries the records saved after the ended one's snapshot.
            broadcastDone.addAll(broadcastDoneNext)
            broadcastDoneNext.clear()
            start()
        } else {
            if (follow) queue.finished()
            // No sync after it (it failed, or nothing is left): the ended request was those receivers' one attempt.
            runAll(broadcastDoneNext)
        }
    }

    /** The sync of a check's step 1: an ordinary request, or, while the gate is [gateFromBroadcast], one attempt with
     *  no retry (5.9); one already in flight is waited for, and its end fed to the gate. */
    private fun checkSync() {
        if (!gateFromBroadcast) {
            request(SyncTrigger.CHECK)
            return
        }
        if (!canSync(SyncTrigger.CHECK) || queue.busy) return
        queue.request()
        inFlightFromBroadcast = true
        start()
    }

    private fun feedGate(event: PreCheckGate.Event) {
        val g = gate ?: return
        val now = SystemClock.elapsedRealtime()
        when (g.handle(event, now)) {
            PreCheckGate.Action.PROCEED -> {
                main.removeCallbacks(gateTimer)
                gate = null
                runAll(waiting)
            }
            // The network came back within the wait (5.7): try once more, in a receiver too.
            PreCheckGate.Action.RETRY -> checkSync()
            // The Handler's clock and elapsedRealtime differ a little: wait out the rest rather than for ever.
            PreCheckGate.Action.WAIT -> if (event == PreCheckGate.Event.TIMER) {
                main.postDelayed(gateTimer, maxOf(1L, gateStart + SyncTiming.PRE_CHECK_WAIT_MS - now))
            }
            PreCheckGate.Action.IGNORE -> Unit
        }
    }

    private fun networkReturned() {
        backoff.reset()
        // While a check waits, its gate decides (5.7): RETRY after a failure without an answer, nothing while its
        // request is out. So the report of the network already there, made on registering at process start, finds
        // the process-start check's gate still waiting and adds no attempt (5.9 syncs when a network comes back).
        if (gate != null) feedGate(PreCheckGate.Event.NETWORK_RETURNED) else request(SyncTrigger.NETWORK)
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

    /** Empties [callbacks] first, so one that leads back here is not run twice. */
    private fun runAll(callbacks: MutableList<() -> Unit>) {
        val ready = callbacks.toList()
        callbacks.clear()
        ready.forEach { it() }
    }
}

/** Executor thread: one POST, touching nothing but its arguments. The answer, and whether the server gave one (an
 *  HTTP status). Logs only the status code or the exception's class name. */
private fun exchange(url: String, token: String, body: String): Pair<SyncAnswer, Boolean> {
    var connection: HttpURLConnection? = null
    return try {
        connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = SyncTiming.CONNECT_TIMEOUT_MS
        connection.readTimeout = SyncTiming.READ_TIMEOUT_MS
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val text = if (code == 200) connection.inputStream.use { String(it.readBytes(), Charsets.UTF_8) } else ""
        val answer = syncAnswer(code, text)
        if (answer !is SyncAnswer.Ok) Log.w("PinTodo", "Sync not applied: HTTP $code")
        answer to true
    } catch (e: Exception) {
        // IOException: no network, a timeout, TLS, a reset. Not only IOException comes out of the HTTP stack (some
        // systems throw SecurityException when they deny an app the network; a control character makes an invalid
        // header), and any exception left uncaught here would end the process: all read as no answer.
        Log.w("PinTodo", "Sync failed: ${e.javaClass.simpleName}")
        SyncAnswer.Failed(SyncOutcome.Unreachable) to false
    } finally {
        connection?.disconnect()
    }
}
