package io.github.ac50.pintodo.core

/** Why a sync starts (5.9 什么时候同步). FOREGROUND, ALARM and BOOT are not here: they are checks, and a check's
 *  step 1 is CHECK. SCREEN_ON is a check (CHECK) and then STREAM_OPENED (Task 16: the stream opens when the screen
 *  turns on). */
enum class SyncTrigger { LOCAL_CHANGE, SETTINGS, CHECK, NETWORK, WIDGET, NOTICE, STREAM_OPENED, RETRY, FOLLOW_UP }

/** 5.9 失败时: after BadToken nothing starts (a settings change resets the outcome to None); after Refused only a
 *  local change starts one (settings changes and app starts reset it to None); every other outcome allows all. */
fun SyncOutcome.allows(trigger: SyncTrigger): Boolean = when (this) {
    SyncOutcome.BadToken -> false
    is SyncOutcome.Refused -> trigger == SyncTrigger.LOCAL_CHANGE
    else -> true
}

/** 5.9: one request in flight; triggers that come meanwhile collapse into one follow-up. */
class SyncQueue {
    var busy = false
        private set
    private var queued = false

    /** true: start a request now (busy from here). false: one is in flight and a follow-up is queued (still one). */
    fun request(): Boolean {
        if (busy) {
            queued = true
            return false
        }
        busy = true
        return true
    }

    /** The request in flight ended and its response is applied. true: start the queued follow-up now (still busy);
     *  false: idle. */
    fun finished(): Boolean {
        if (queued) {
            queued = false
            return true
        }
        busy = false
        return false
    }

    /** Forgets a queued follow-up (sync switched off); the request in flight still ends normally. */
    fun dropQueued() {
        queued = false
    }
}

/** One /v1/sync answer as read off the connection. */
sealed interface SyncAnswer {
    data class Ok(val response: SyncResponse) : SyncAnswer
    data class Failed(val outcome: SyncOutcome) : SyncAnswer
}

/** [code] and the body text of an HTTP answer. 200: SyncResponse.fromWire(Wire.parse(body)), and a 200 that does not
 *  read (WireException: a captive portal's page, a truncated body) is Failed(Unreachable), retried like a 5xx.
 *  Any other code: Failed(SyncOutcome.ofStatus(code)). */
fun syncAnswer(code: Int, body: String): SyncAnswer {
    if (code != 200) return SyncAnswer.Failed(SyncOutcome.ofStatus(code))
    return try {
        SyncAnswer.Ok(SyncResponse.fromWire(Wire.parse(body)))
    } catch (e: WireException) {
        SyncAnswer.Failed(SyncOutcome.Unreachable)
    }
}

/** 5.9 重新开始: the address or the token changed (compared trimmed, as SyncSettings keeps them). The switch alone is not. */
fun SyncSettings.restartsFrom(old: SyncSettings): Boolean = server != old.server || token != old.token

/** 5.9 安卓: /v1/events is open only while the screen is on, sync is on with a valid address, and no 401 stands.
 *  (The service that holds it runs by construction.) Refused stops only /v1/sync's own retries, not the notices;
 *  the syncs they ask for still pass through allows. */
fun streamWanted(screenOn: Boolean, settings: SyncSettings, outcome: SyncOutcome): Boolean =
    screenOn && settings.enabled && settings.addressIsValid && outcome != SyncOutcome.BadToken

/** An "seq" event whose notice reads and differs from [state] (5.8); any other event asks nothing. */
fun SseEvent.asksForSync(state: DeviceState): Boolean =
    name == "seq" && SyncNotice.fromData(data)?.differsFrom(state) == true
