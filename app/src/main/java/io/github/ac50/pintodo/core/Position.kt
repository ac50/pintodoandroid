package io.github.ac50.pintodo.core

import java.util.Locale
import java.util.UUID

/** Order keys for the to-do list (design 5.6); the algorithm is section 2 of the spec-tests format, line by line. */
object Position {
    /** The 62 key digits in ASCII order; a digit's value is its index. */
    const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

    /** A key strictly between [a] and [b]; null means "none". When both are given, a < b. */
    fun between(a: String?, b: String?): String = mid(a ?: "", b)

    /** Non-empty, only the 62 digits, and not ending in '0'. */
    fun isValid(key: String): Boolean = key.isNotEmpty() && key.all { it in DIGITS } && key.last() != '0'

    /** The n-th digit of [a], with '0' past its end. */
    private fun digit(a: String, n: Int): Char = if (n < a.length) a[n] else '0'

    private fun mid(a: String, b: String?): String {
        if (b != null) {
            var n = 0
            while (n < b.length && digit(a, n) == b[n]) n++
            if (n > 0) return b.substring(0, n) + mid(a.drop(n), b.substring(n))
        }
        val da = if (a.isNotEmpty()) DIGITS.indexOf(a[0]) else 0
        val db = if (b != null) DIGITS.indexOf(b[0]) else 62
        if (db - da > 1) return DIGITS[(da + db) / 2].toString()
        if (b != null && b.length > 1) return b.substring(0, 1)
        return DIGITS[da].toString() + mid(a.drop(1), null)
    }
}

/** Compares the UTF-8 bytes of [a] and [b] as unsigned values: the order of keys, ids (5.2) and titles (5.12). */
fun compareUtf8(a: String, b: String): Int {
    val x = a.encodeToByteArray()
    val y = b.encodeToByteArray()
    for (i in 0 until minOf(x.size, y.size)) {
        val d = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
        if (d != 0) return d
    }
    return x.size - y.size
}

object Ids {
    private val FORM = Regex("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")

    /** An 8-4-4-4-12 hex id in either case; null for anything else (UUID.fromString alone accepts "1-2-3-4-5"). */
    fun parse(text: String): UUID? = if (FORM.matches(text)) UUID.fromString(text) else null

    /** The 36-character uppercase form written on the wire. */
    fun text(id: UUID): String = id.toString().uppercase(Locale.ROOT)

    /** compareUtf8 of text(a) and text(b); never UUID.compareTo, which compares two signed longs. */
    fun compare(a: UUID, b: UUID): Int = compareUtf8(text(a), text(b))
}
