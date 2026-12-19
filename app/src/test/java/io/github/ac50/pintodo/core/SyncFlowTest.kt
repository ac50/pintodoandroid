package io.github.ac50.pintodo.core

import io.github.ac50.pintodo.core.SyncTrigger.LOCAL_CHANGE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncFlowTest {
    private val on = SyncSettings(true, "https://todo.example.com", "0123456789abcdef")
    private val ok = "{\"epoch\":\"e1\",\"seq\":5,\"more\":false,\"todos\":[],\"results\":[],\"rejected\":[],\"clock\":7}"
    private val all = SyncTrigger.entries
    private val notice = "{\"epoch\":\"e1\",\"seq\":131}"
    private val held = DeviceState(epoch = "e1", lastSeq = 131)

    @Test
    fun queueRunsOneAndQueuesOne() {
        val q = SyncQueue()
        assertFalse(q.busy)
        assertTrue(q.request())
        assertTrue(q.busy)
        assertFalse(q.request())
        assertFalse(q.request())
        assertTrue(q.finished())
        assertTrue(q.busy)
        assertFalse(q.finished())
        assertFalse(q.busy)
        assertTrue(q.request())
    }

    @Test
    fun queueDropsTheFollowUp() {
        val q = SyncQueue()
        assertTrue(q.request())
        assertFalse(q.request())
        q.dropQueued()
        assertFalse(q.finished())
        assertFalse(q.busy)
    }

    @Test
    fun badTokenBlocksEveryTrigger() {
        assertTrue(all.none { SyncOutcome.BadToken.allows(it) })
    }

    @Test
    fun refusedWaitsForALocalChange() {
        assertTrue(SyncOutcome.Refused(413).allows(LOCAL_CHANGE))
        for (trigger in all - LOCAL_CHANGE) assertFalse(trigger.name, SyncOutcome.Refused(413).allows(trigger))
    }

    @Test
    fun otherOutcomesAllowEveryTrigger() {
        for (o in listOf(SyncOutcome.None, SyncOutcome.Ok, SyncOutcome.Unreachable)) {
            assertTrue(o.toString(), all.all { o.allows(it) })
        }
    }

    @Test
    fun answerOfA200() {
        val a = syncAnswer(200, ok)
        assertTrue(a.toString(), a is SyncAnswer.Ok)
        val response = (a as SyncAnswer.Ok).response
        assertEquals("e1", response.epoch)
        assertEquals(5L, response.seq)
        assertEquals(7L, response.clock)
        assertFalse(response.more)
    }

    @Test
    fun unreadable200IsUnreachable() {
        for (body in listOf("<html>Sign in</html>", "{}", "")) {
            assertEquals(body, SyncAnswer.Failed(SyncOutcome.Unreachable), syncAnswer(200, body))
        }
    }

    @Test
    fun answerOfAnErrorStatus() {
        assertEquals(SyncAnswer.Failed(SyncOutcome.BadToken), syncAnswer(401, ""))
        assertEquals(SyncAnswer.Failed(SyncOutcome.Refused(413)), syncAnswer(413, ""))
        assertEquals(SyncAnswer.Failed(SyncOutcome.Unreachable), syncAnswer(503, ""))
        // Only a 200 has its body read.
        assertEquals(SyncAnswer.Failed(SyncOutcome.Unreachable), syncAnswer(500, ok))
    }

    @Test
    fun addressOrTokenChangeRestarts() {
        assertTrue(on.copy(token = "x").restartsFrom(on))
        assertTrue(on.copy(server = "https://b.example.com").restartsFrom(on))
        assertFalse(on.copy(enabled = false).restartsFrom(on))
        assertFalse(SyncSettings(true, " https://todo.example.com ", " 0123456789abcdef ").restartsFrom(on))
        assertFalse(on.restartsFrom(on))
    }

    @Test
    fun streamOnlyWhileTheScreenIsOnAndSyncIsOn() {
        assertTrue(streamWanted(true, on, SyncOutcome.None))
        assertTrue(streamWanted(true, on, SyncOutcome.Unreachable))
        assertTrue(streamWanted(true, on, SyncOutcome.Refused(413)))
        assertFalse(streamWanted(false, on, SyncOutcome.None))
        assertFalse(streamWanted(true, on.copy(enabled = false), SyncOutcome.None))
        assertFalse(streamWanted(true, on.copy(server = "http://x"), SyncOutcome.None))
        assertFalse(streamWanted(true, on, SyncOutcome.BadToken))
    }

    @Test
    fun seqEventAsksWhenItDiffers() {
        assertFalse(SseEvent("seq", notice).asksForSync(held))
        assertTrue(SseEvent("seq", notice).asksForSync(held.copy(lastSeq = 130)))
        assertTrue(SseEvent("seq", notice).asksForSync(held.copy(epoch = "e2")))
        assertTrue(SseEvent("seq", notice).asksForSync(held.copy(epoch = null)))
        assertFalse(SseEvent("message", notice).asksForSync(held.copy(lastSeq = 130)))
        assertFalse(SseEvent("seq", "x").asksForSync(held))
    }
}
