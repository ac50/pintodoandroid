package io.github.ac50.pintodo.core

import java.time.Instant
import java.time.ZoneId

/** The CSV conventions of history.csv. */
object Csv {
    const val HEADER = "日期,事项,类型,紧急程度,重要程度,最晚完成,完成时间"

    /** Quoted when it holds a comma, a quote, "\n" or "\r"; quotes doubled. */
    fun field(text: String): String =
        if (text.any { it in ",\"\n\r" }) "\"" + text.replace("\"", "\"\"") + "\"" else text
}

private val LEVELS = mapOf(1 to "低", 2 to "中", 3 to "高")

/** The whole history.csv (5.12): a byte-order mark, the header, one line per exported row, every line ending in "\n". */
fun Board.historyCsv(now: Instant, zone: ZoneId): String {
    val today = Stamp.day(now, zone)
    val deletedDays = todos.mapNotNull { todo -> todo.deletedAt?.let { todo.id to Stamp.day(it, zone) } }.toMap()
    val rows = results
        .filter { it.isDaily || it.completedAt != null }
        .filter { row ->
            // Unfinished rows of a deleted todo (from day of deletion on) and of today or later are not history.
            row.completedAt != null || (row.day < today && deletedDays[row.todoId]?.let { row.day < it } != false)
        }
        .sortedWith(
            compareBy<DayResult> { it.day }
                .thenComparator { a, b ->
                    val x = a.completedAt
                    val y = b.completedAt
                    when {
                        x == null && y == null -> 0
                        x == null -> 1
                        y == null -> -1
                        else -> x.compareTo(y)
                    }
                }
                .thenComparator { a, b -> compareUtf8(a.title, b.title) }
                .thenComparator { a, b -> Ids.compare(a.todoId, b.todoId) },
        )
    return "﻿" + Csv.HEADER + "\n" + rows.joinToString("") { row ->
        val due = row.dueAt?.let { Stamp.format(it, if (row.isDaily) "HH:mm" else "yyyy-MM-dd HH:mm", zone) }
        val completed = row.completedAt?.let { Stamp.format(it, "yyyy-MM-dd HH:mm", zone) }
        listOf(
            row.day, row.title, if (row.isDaily) "每天" else "一次",
            LEVELS.getValue(row.urgency), LEVELS.getValue(row.importance), due.orEmpty(), completed.orEmpty(),
        ).joinToString(",") { Csv.field(it) } + "\n"
    }
}
