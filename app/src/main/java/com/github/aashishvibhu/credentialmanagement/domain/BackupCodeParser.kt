package com.github.aashishvibhu.credentialmanagement.domain

/**
 * Pulls backup codes out of text pasted from a website: plain lists, numbered lists,
 * comma-separated lists, and Google's two-column "1234 5678" layout. Headings, dates and
 * other lines that don't look like the rest of the codes are dropped.
 */
object BackupCodeParser {

    const val MAX_CODES = 50

    // "1.", "12)", "a)", "-", "*", "•" at the start of a line
    private val LIST_MARKER = Regex("""^\s*(?:\d{1,2}[.)]|[A-Za-z][.)]|[-*•·])\s+""")
    // Two or more spaces separate codes on one line; a single space can be inside a code
    private val SEPARATORS = Regex("""[,;\t]|\s{2,}""")
    // Letters and digits in groups joined by a single space or dash
    private val CODE_SHAPE = Regex("""^[A-Za-z0-9]+(?:[ -][A-Za-z0-9]+)*$""")

    private const val MIN_CHARS = 4
    private const val MAX_CHARS = 40

    fun parse(text: String): List<String> {
        // Split first: in a two-column layout the second column's "6." sits mid-line
        val candidates = text.lines()
            .flatMap { it.split(SEPARATORS) }
            .map { LIST_MARKER.replace(it, "").trim() }
            .filter { it.isNotEmpty() && CODE_SHAPE.matches(it) && alnumLength(it) in MIN_CHARS..MAX_CHARS }

        return keepDominantShape(candidates)
            .distinctBy { normalized(it) }
            .take(MAX_CODES)
    }

    /** Case-, space- and dash-insensitive form, used to spot duplicates. */
    fun normalized(code: String): String = code.filter { it.isLetterOrDigit() }.lowercase()

    /**
     * Real codes from one website share a format. When there are several, drop candidates that
     * don't fit it: prose without digits ("Backup codes"), or stray numbers like a year.
     */
    private fun keepDominantShape(candidates: List<String>): List<String> {
        val withDigits = candidates.filter { c -> c.any { it.isDigit() } }
        val pool = when {
            withDigits.size >= 2 -> withDigits
            withDigits.size == 1 && candidates.size == 1 -> withDigits
            // All-letter codes (rare): keep single tokens only, so headings with spaces drop out
            else -> candidates.filter { ' ' !in it }
        }
        if (pool.size < 3) return pool
        val commonLength = pool.groupingBy { alnumLength(it) }.eachCount().maxBy { it.value }.key
        return pool.filter { kotlin.math.abs(alnumLength(it) - commonLength) <= 2 }
    }

    private fun alnumLength(s: String) = s.count { it.isLetterOrDigit() }
}
