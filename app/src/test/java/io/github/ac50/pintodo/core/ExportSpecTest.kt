package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportSpecTest {
    @Test fun exportJson() = runCases("export.json") { c ->
        val board = Board(todos = specTodos(c.value("todos")), results = specResults(c.value("results")))
        val expected = c.string("csv")
        assertTrue("expected csv starts with a byte-order mark", expected.startsWith("\uFEFF"))
        assertEquals(expected, board.historyCsv(c.now, c.zone))
    }
}
