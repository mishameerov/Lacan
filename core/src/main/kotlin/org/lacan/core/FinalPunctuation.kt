package org.lacan.core

/** Applied once to the complete dictation, identically for delivery and history. */
object FinalPunctuation {
    fun apply(text: String, enabled: Boolean): String {
        val trimmed = text.trimEnd()
        if (trimmed.isBlank()) return ""
        val end = trimmed.indexOfLast { it !in "\"'»”’)]}" && !it.isWhitespace() }
        if (end < 0) return trimmed
        val body = trimmed.substring(0, end + 1)
        // Ellipses express hesitation, and question/exclamation endings carry meaning.
        if (body.endsWith("...") || body.last() in "?!…") return trimmed
        if (enabled) return if (body.endsWith('.')) trimmed else "$trimmed."
        return if (body.endsWith('.')) trimmed.removeRange(end, end + 1) else trimmed
    }
}
