package io.github.ac50.pintodo.core

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.ZoneId

/** The fixed numbers of 5.7 and 5.9, in milliseconds. */
object SyncTiming {
    const val DEBOUNCE_MS = 300L
    const val CONNECT_TIMEOUT_MS = 10_000    // Int, as HttpURLConnection takes it
    const val READ_TIMEOUT_MS = 30_000       // Int
    const val LIVENESS_MS = 60_000L          // no byte for this long means the stream is gone
    const val MAX_BACKOFF_MS = 60_000L
    const val PRE_CHECK_WAIT_MS = 5_000L
    const val BROADCAST_BUDGET_MS = 8_000L   // a sync started by a broadcast: goAsync(), one attempt
    const val PERIODIC_MS = 900_000L         // about every 15 minutes while sync is on
}

/** What the 同步… dialog stores. [server] and [token] are kept trimmed (5.11). */
class SyncSettings(val enabled: Boolean, server: String, token: String) {
    val server: String = server.trim()
    val token: String = token.trim()

    /** Starts with "https://" and names a host. */
    val addressIsValid: Boolean = this.server.startsWith("https://") && hasHost(this.server)

    /** null unless [addressIsValid]; every trailing "/" of [server] is dropped before the path. */
    val syncUrl: String? = if (addressIsValid) this.server.trimEnd('/') + "/v1/sync" else null
    val eventsUrl: String? = if (addressIsValid) this.server.trimEnd('/') + "/v1/events" else null

    fun copy(enabled: Boolean = this.enabled, server: String = this.server, token: String = this.token) =
        SyncSettings(enabled, server, token)

    override fun equals(other: Any?): Boolean =
        other is SyncSettings && enabled == other.enabled && server == other.server && token == other.token

    override fun hashCode(): Int = (enabled.hashCode() * 31 + server.hashCode()) * 31 + token.hashCode()

    /** Never shows the token: logs must not hold it. */
    override fun toString(): String = "SyncSettings(enabled=$enabled, server=$server)"

    private companion object {
        fun hasHost(address: String): Boolean = try {
            !URI(address).host.isNullOrEmpty()
        } catch (e: URISyntaxException) {
            false
        }
    }
}

data class SseEvent(val name: String, val data: String)

/** /v1/events bytes in, finished events out (5.8). */
class SseParser {
    private val line = ByteArrayOutputStream()
    private var name = "message"
    private val data = ArrayList<String>()

    /** The first [count] bytes of [bytes]. A partial line, even half a UTF-8 character, waits for the next call. */
    fun feed(bytes: ByteArray, count: Int = bytes.size): List<SseEvent> {
        val events = ArrayList<SseEvent>()
        for (i in 0 until count) {
            val byte = bytes[i]
            if (byte == NEWLINE) {
                finishLine(events)
            } else {
                line.write(byte.toInt())
            }
        }
        return events
    }

    private fun finishLine(events: MutableList<SseEvent>) {
        var text = line.toString(Charsets.UTF_8)
        line.reset()
        if (text.endsWith("\r")) text = text.dropLast(1)
        when {
            text.isEmpty() -> {
                if (data.isNotEmpty()) events.add(SseEvent(name, data.joinToString("\n")))
                name = "message"
                data.clear()
            }
            text.startsWith(":") -> Unit
            else -> {
                val colon = text.indexOf(':')
                if (colon < 0) return
                val field = text.substring(0, colon)
                val value = text.substring(colon + 1).removePrefix(" ")
                when (field) {
                    "event" -> name = value
                    "data" -> data.add(value)
                }
            }
        }
    }

    private companion object {
        const val NEWLINE = 0x0A.toByte()
    }
}

/** The data of an "event: seq" event, {"epoch":"…","seq":131} (5.8). */
data class SyncNotice(val epoch: String, val seq: Long) {
    /** Sync when the epoch or the seq is not what this phone holds (no epoch held yet counts as different). */
    fun differsFrom(state: DeviceState): Boolean = epoch != state.epoch || seq != state.lastSeq

    companion object {
        /** null for anything but a JSON object with a string epoch and a whole-number seq. */
        fun fromData(data: String): SyncNotice? = try {
            val json = Wire.parse(data) as? JSONObject
            if (json == null) null else SyncNotice(json.wireString("epoch"), json.wireLong("seq"))
        } catch (e: WireException) {
            null
        }
    }
}

/** 5.9 retry spacing: 1, 2, 4, 8, 16, 32 s, then 60 s for ever. */
class Backoff {
    private var upcoming = FIRST_MS

    fun next(): Long {
        val now = upcoming
        upcoming = minOf(upcoming * 2, SyncTiming.MAX_BACKOFF_MS)
        return now
    }

    fun reset() {
        upcoming = FIRST_MS
    }

    private companion object {
        const val FIRST_MS = 1_000L
    }
}

/** 5.7 step 1: when the wait before a check ends. [start] and every `at` are milliseconds of one monotonic clock
 *  (the app passes SystemClock.elapsedRealtime()): a check also runs when the user changes the wall clock. */
class PreCheckGate(private val start: Long) {
    enum class Event { ANSWERED, FAILED_WITHOUT_ANSWER, NETWORK_RETURNED, TIMER }
    enum class Action { WAIT, RETRY, PROCEED, IGNORE }

    private enum class Phase { WAITING, RETRY_PENDING, DONE }

    private var phase = Phase.WAITING

    /** PROCEED exactly once: on ANSWERED (any HTTP answer, error or not), or for any event at or after
     *  start + PRE_CHECK_WAIT_MS. RETRY when the network returns after a failure without an answer, once per
     *  such failure. IGNORE for every event after PROCEED. WAIT otherwise. */
    fun handle(event: Event, at: Long): Action {
        if (phase == Phase.DONE) return Action.IGNORE
        if (at >= start + SyncTiming.PRE_CHECK_WAIT_MS || event == Event.ANSWERED) {
            phase = Phase.DONE
            return Action.PROCEED
        }
        return when (event) {
            Event.FAILED_WITHOUT_ANSWER -> {
                phase = Phase.RETRY_PENDING
                Action.WAIT
            }
            Event.NETWORK_RETURNED -> if (phase == Phase.RETRY_PENDING) {
                phase = Phase.WAITING
                Action.RETRY
            } else {
                Action.WAIT
            }
            else -> Action.WAIT
        }
    }
}

/** How the last sync attempt ended. */
sealed interface SyncOutcome {
    data object None : SyncOutcome                    // no attempt yet since start or the last settings change
    data object Ok : SyncOutcome
    data object Unreachable : SyncOutcome             // no network, timeout, 5xx, any other non-4xx answer
    data object BadToken : SyncOutcome                // 401, from /v1/sync or /v1/events
    data class Refused(val code: Int) : SyncOutcome   // any other 4xx, and any 3xx (redirects are not followed)

    companion object {
        /** The outcome of an HTTP answer that is not a readable 200 (5.9 失败时). */
        fun ofStatus(code: Int): SyncOutcome = when (code) {
            401 -> BadToken
            in 300..499 -> Refused(code)
            else -> Unreachable
        }
    }
}

/** Only Unreachable is retried by itself; BadToken and Refused wait for a local change, a settings change or a restart. */
val SyncOutcome.retriesItself: Boolean get() = this == SyncOutcome.Unreachable

object SyncStatusLine {
    /** 5.11. The first that applies: off; bad address; bad token; refused; unreachable; then connected or not,
     *  followed by the time of the last successful sync. Rejected records add a count to whichever line it is. */
    fun text(
        settings: SyncSettings,
        outcome: SyncOutcome,
        connected: Boolean,
        lastSuccess: Instant?,
        rejectedCount: Int,
        zone: ZoneId,
    ): String {
        val main = when {
            !settings.enabled -> "没有开启"
            !settings.addressIsValid -> "地址要以 https:// 开头"
            outcome == SyncOutcome.BadToken -> "口令不对"
            outcome is SyncOutcome.Refused -> "服务器拒绝了请求（${outcome.code}）"
            outcome == SyncOutcome.Unreachable -> "连不上服务器"
            else -> (if (connected) "已连接" else "未连接") +
                (lastSuccess?.let { " · ${Stamp.format(it, "HH:mm", zone)} 同步过" } ?: "")
        }
        return if (rejectedCount > 0) "$main · 有 $rejectedCount 条没同步上去" else main
    }
}
