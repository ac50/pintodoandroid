package io.github.ac50.pintodo.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTest {
    @Test fun isDoneFollowsCompletedAt() {
        assertFalse(Todo(title = "a").isDone)
        assertTrue(Todo(title = "a", completedAt = at("2026-12-09 10:00")).isDone)
    }
}
