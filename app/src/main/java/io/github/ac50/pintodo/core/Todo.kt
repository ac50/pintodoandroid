package io.github.ac50.pintodo.core

import java.time.Instant
import java.util.UUID

data class Todo(
    val id: UUID = UUID.randomUUID(),
    val title: String,
    val isDaily: Boolean = false,
    val remindAt: Instant? = null,
    val dueAt: Instant? = null,
    val completedAt: Instant? = null,
) {
    val isDone: Boolean get() = completedAt != null
}
