package dev.guardian.ide.model

/** A single issue reported by the AI reviewer. */
data class Finding(
    val severity: String,      // HIGH | MEDIUM | LOW
    val line: Int,             // 1-based line number (relative to the snippet sent to AI)
    val absoluteLine: Int = 0, // 1-based line number in the full file
    val title: String,
    val detail: String,
    val originalSnippet: String? = null, // the code to be replaced
    val suggestion: String?,   // replacement code for the affected line, if a fix is available
    var isApplied: Boolean = false,
)

/** The full result of a review pass. */
data class ReviewResult(
    val summary: String,
    val findings: List<Finding>,
)
