package io.github.ac50.pintodo.core

import io.github.ac50.pintodo.core.PreCheckGate.Action
import io.github.ac50.pintodo.core.PreCheckGate.Event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRulesTest {
    private val t = at("2026-12-12 12:03")
    private val on = SyncSettings(true, "https://todo.example.com", "0123456789abcdef")
    private val notice = "{\"epoch\":\"k3Jx9QmP2a\",\"seq\":131}"

    private fun feed(p: SseParser, s: String) = p.feed(s.toByteArray(Charsets.UTF_8))

    @Test
    fun timingValues() {
        assertEquals(300L, SyncTiming.DEBOUNCE_MS)
        assertEquals(10_000, SyncTiming.CONNECT_TIMEOUT_MS)
        assertEquals(30_000, SyncTiming.READ_TIMEOUT_MS)
        assertEquals(60_000L, SyncTiming.LIVENESS_MS)
        assertEquals(60_000L, SyncTiming.MAX_BACKOFF_MS)
        assertEquals(5_000L, SyncTiming.PRE_CHECK_WAIT_MS)
        assertEquals(8_000L, SyncTiming.BROADCAST_BUDGET_MS)
        assertEquals(900_000L, SyncTiming.PERIODIC_MS)
        assertEquals(200, SYNC_BATCH_LIMIT)
    }

    @Test
    fun settingsTrimAndBuildTheUrls() {
        val s = SyncSettings(true, " https://todo.example.com/ ", "  abc \n")
        assertEquals("abc", s.token)
        assertEquals("https://todo.example.com/", s.server)
        assertEquals("https://todo.example.com/v1/sync", s.syncUrl)
        assertEquals("https://todo.example.com/v1/events", s.eventsUrl)
        assertEquals(SyncSettings(true, "https://todo.example.com/", "abc"), s)
        assertEquals("x", s.copy(token = " x ").token)
        assertFalse(s.toString().contains("abc"))
    }

    @Test
    fun everyTrailingSlashIsDropped() {
        for (address in listOf("https://host//", "https://host///")) {
            val s = SyncSettings(true, address, "abc")
            assertEquals(address, "https://host/v1/sync", s.syncUrl)
            assertEquals(address, "https://host/v1/events", s.eventsUrl)
        }
    }

    @Test
    fun plainHttpIsNotAnAddress() {
        for (address in listOf("http://todo.example.com", "https://", "")) {
            val s = SyncSettings(true, address, "abc")
            assertFalse(address, s.addressIsValid)
            assertNull(address, s.syncUrl)
            assertNull(address, s.eventsUrl)
        }
        assertTrue(on.addressIsValid)
    }

    @Test
    fun sseParserJoinsChunks() {
        val p = SseParser()
        assertEquals(emptyList<SseEvent>(), feed(p, "event: seq\nda"))
        assertEquals(listOf(SseEvent("seq", notice)), feed(p, "ta: $notice\n\n"))
    }

    @Test
    fun sseParserSkipsPingsAndReadsCrlf() {
        val p = SseParser()
        assertEquals(emptyList<SseEvent>(), feed(p, ": ping\n\n"))
        assertEquals(listOf(SseEvent("seq", "x")), feed(p, "event: seq\r\ndata: x\r\n\r\n"))
        assertEquals(listOf(SseEvent("message", "a\nb")), feed(p, "data: a\ndata: b\n\n"))
    }

    @Test
    fun sseParserKeepsAHalfCharacterForTheNextChunk() {
        val p = SseParser()
        val bytes = "data: 中\n\n".toByteArray(Charsets.UTF_8)
        assertEquals(emptyList<SseEvent>(), p.feed(bytes, 7))
        assertEquals(listOf(SseEvent("message", "中")), p.feed(bytes.copyOfRange(7, bytes.size)))
    }

    @Test
    fun syncNoticeReadsEpochAndSeq() {
        assertEquals(SyncNotice("k3Jx9QmP2a", 131), SyncNotice.fromData(notice))
        assertNull(SyncNotice.fromData("x"))
        assertNull(SyncNotice.fromData("{\"epoch\":\"e1\",\"seq\":1.5}"))
        assertNull(SyncNotice.fromData("{\"seq\":131}"))
        assertNull(SyncNotice.fromData("{\"epoch\":7,\"seq\":131}"))
    }

    @Test
    fun syncNoticeDiffersWhenEpochOrSeqDiffer() {
        val n = SyncNotice("e1", 131)
        assertFalse(n.differsFrom(DeviceState(epoch = "e1", lastSeq = 131)))
        assertTrue(n.differsFrom(DeviceState(epoch = "e1", lastSeq = 130)))
        assertTrue(n.differsFrom(DeviceState(epoch = "e2", lastSeq = 131)))
        assertTrue(n.differsFrom(DeviceState(epoch = null, lastSeq = 131)))
    }

    @Test
    fun backoffDoublesUpToAMinute() {
        val b = Backoff()
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L),
            List(8) { b.next() },
        )
        b.reset()
        assertEquals(1_000L, b.next())
    }

    @Test
    fun gateEndsWhenTheServerAnswers() {
        val g = PreCheckGate(1_000)
        assertEquals(Action.PROCEED, g.handle(Event.ANSWERED, 2_000))
        assertEquals(Action.IGNORE, g.handle(Event.TIMER, 6_000))
        assertEquals(Action.IGNORE, g.handle(Event.ANSWERED, 6_500))
    }

    @Test
    fun gateRetriesOnceWhenTheNetworkReturns() {
        val g = PreCheckGate(1_000)
        assertEquals(Action.WAIT, g.handle(Event.FAILED_WITHOUT_ANSWER, 1_500))
        assertEquals(Action.RETRY, g.handle(Event.NETWORK_RETURNED, 3_000))
        assertEquals(Action.WAIT, g.handle(Event.NETWORK_RETURNED, 3_500))
        assertEquals(Action.WAIT, g.handle(Event.FAILED_WITHOUT_ANSWER, 4_000))
        assertEquals(Action.RETRY, g.handle(Event.NETWORK_RETURNED, 4_500))
        assertEquals(Action.WAIT, PreCheckGate(1_000).handle(Event.NETWORK_RETURNED, 1_200))
    }

    @Test
    fun gateEndsAfterFiveSeconds() {
        val g = PreCheckGate(1_000)
        assertEquals(Action.WAIT, g.handle(Event.TIMER, 5_750))
        assertEquals(Action.PROCEED, g.handle(Event.TIMER, 6_000))
        val h = PreCheckGate(1_000)
        assertEquals(Action.WAIT, h.handle(Event.FAILED_WITHOUT_ANSWER, 1_100))
        assertEquals(Action.PROCEED, h.handle(Event.NETWORK_RETURNED, 6_000))
    }

    @Test
    fun outcomeOfAnHttpStatus() {
        assertEquals(SyncOutcome.BadToken, SyncOutcome.ofStatus(401))
        assertEquals(SyncOutcome.Refused(400), SyncOutcome.ofStatus(400))
        assertEquals(SyncOutcome.Refused(413), SyncOutcome.ofStatus(413))
        assertEquals(SyncOutcome.Refused(404), SyncOutcome.ofStatus(404))
        for (code in listOf(500, 503, 299)) assertEquals(SyncOutcome.Unreachable, SyncOutcome.ofStatus(code))
        assertEquals(SyncOutcome.Refused(301), SyncOutcome.ofStatus(301))
        assertEquals(SyncOutcome.Refused(308), SyncOutcome.ofStatus(308))
        assertTrue(SyncOutcome.Unreachable.retriesItself)
        for (o in listOf(SyncOutcome.None, SyncOutcome.Ok, SyncOutcome.BadToken, SyncOutcome.Refused(413))) {
            assertFalse(o.retriesItself)
        }
    }

    @Test
    fun statusLines() {
        fun line(
            settings: SyncSettings = on,
            outcome: SyncOutcome = SyncOutcome.Ok,
            connected: Boolean = true,
            lastSuccess: java.time.Instant? = t,
            rejectedCount: Int = 0,
        ) = SyncStatusLine.text(settings, outcome, connected, lastSuccess, rejectedCount, zone)

        assertEquals("没有开启", line(on.copy(enabled = false)))
        assertEquals("地址要以 https:// 开头", line(on.copy(server = "http://x")))
        assertEquals("地址要以 https:// 开头", line(on.copy(server = "http://x"), SyncOutcome.BadToken))
        assertEquals("口令不对", line(outcome = SyncOutcome.BadToken))
        assertEquals("服务器拒绝了请求（413）", line(outcome = SyncOutcome.Refused(413)))
        assertEquals("连不上服务器", line(outcome = SyncOutcome.Unreachable))
        assertEquals("已连接 · 12:03 同步过", line())
        assertEquals("未连接 · 12:03 同步过", line(connected = false))
        assertEquals("已连接", line(outcome = SyncOutcome.None, lastSuccess = null))
        assertEquals("未连接", line(outcome = SyncOutcome.None, connected = false, lastSuccess = null))
        assertEquals("已连接 · 12:03 同步过 · 有 2 条没同步上去", line(rejectedCount = 2))
        assertEquals("连不上服务器 · 有 1 条没同步上去", line(outcome = SyncOutcome.Unreachable, rejectedCount = 1))
    }
}
