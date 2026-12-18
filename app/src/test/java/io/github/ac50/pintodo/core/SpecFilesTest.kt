package io.github.ac50.pintodo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class SpecFilesTest {
    /** SHA256SUMS as file name → lowercase hex. */
    private fun sums(): Map<String, String> =
        File(specDir, "SHA256SUMS").readLines().filter { it.isNotBlank() }.associate { line ->
            val match = Regex("^([0-9a-f]{64}) [ *](.+)$").find(line) ?: throw AssertionError("SHA256SUMS: $line")
            match.groupValues[2] to match.groupValues[1]
        }

    @Test fun copyMatchesSha256sums() {
        val sums = sums()
        for ((name, hex) in sums) {
            val digest = MessageDigest.getInstance("SHA-256").digest(File(specDir, name).readBytes())
            assertEquals(name, hex, digest.joinToString("") { "%02x".format(it) })
        }
        for (file in CLIENT_SPEC_FILES) assertTrue("$file is not in SHA256SUMS", file in sums)
        assertEquals(sums.keys, specDir.list { _, name -> name.endsWith(".json") }!!.toSet())
        for (file in listOf("README.md", "VERSION")) assertTrue("$file is missing", File(specDir, file).isFile)
    }

    @Test fun everyListedFileHasNamedCases() {
        for (file in sums().keys) {
            val cases = specCases(file)
            assertTrue(file, cases.length() > 0)
            val names = (0 until cases.length()).map { cases.getJSONObject(it).optString("name") }
            assertFalse("$file: a case has no name", "" in names)
            assertEquals("$file: case names repeat", names.size, names.toSet().size)
        }
    }

    @Test fun versionIsAPositiveInteger() {
        val text = File(specDir, "VERSION").readText().trim()
        assertTrue(text, (text.toIntOrNull() ?: 0) >= 1)
    }

    @Test fun runCasesRunsEveryCase() {
        var ran = 0
        runCases("days.json") { ran++ }
        assertEquals(specCases("days.json").length(), ran)
    }

    @Test fun runCasesReportsEveryFailingCase() {
        val error = assertThrows(AssertionError::class.java) { runCases("days.json") { throw IllegalStateException("x") } }
        val cases = specCases("days.json")
        for (i in 0 until cases.length()) {
            val label = "days.json — " + cases.getJSONObject(i).getString("name")
            assertTrue(label, "$label: x" in error.message.orEmpty())
        }
    }
}
