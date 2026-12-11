package com.example.footballpredict.admin.util

import java.text.BreakIterator
import java.util.Locale

object UsernameUtils {
    const val MAX_USERNAME_CHARS = 15

    fun characterCount(input: String): Int {
        val clean = stripControlChars(input)
        if (clean.isEmpty()) return 0
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(clean)
        var count = 0
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            count++
            end = iterator.next()
        }
        return count
    }

    fun limitInput(input: String, maxChars: Int = MAX_USERNAME_CHARS): String {
        val clean = stripControlChars(input)
        if (clean.isEmpty() || maxChars <= 0) return ""
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(clean)
        var count = 0
        var end = iterator.first()
        while (true) {
            val next = iterator.next()
            if (next == BreakIterator.DONE) break
            count++
            end = next
            if (count >= maxChars) {
                return clean.substring(0, end)
            }
        }
        return clean
    }

    fun sanitize(input: String, maxChars: Int = MAX_USERNAME_CHARS): String {
        val trimmed = stripControlChars(input).trim()
        if (trimmed.isEmpty()) return ""
        return limitInput(trimmed, maxChars).trim()
    }

    fun initials(username: String): String {
        return limitInput(username.trim(), 2).uppercase()
    }

    private fun stripControlChars(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch != '\n' && ch != '\r' && ch != '\t' && !Character.isISOControl(ch)) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }
}
