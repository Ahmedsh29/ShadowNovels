package com.lagradost.quicknovel.ui.download

/**
 * Smart-shelf selectors (spec #56 / backlog #22): pure ordering/filtering
 * over per-book facts gathered by the view model. Returns novel ids in
 * shelf order; the view model maps ids back to ResultCached rows.
 */
data class SmartBookFacts(
    val id: Int,
    val name: String,
    val chapters: Int,
    val highlights: Int,
    val finished: Boolean,
    val lastAccess: Long,
)

fun longestBooks(facts: List<SmartBookFacts>, limit: Int = 50): List<Int> =
    facts
        .filter { it.chapters > 0 }
        .sortedWith(compareByDescending<SmartBookFacts> { it.chapters }.thenBy { it.name.lowercase() })
        .take(limit)
        .map { it.id }

fun mostHighlighted(facts: List<SmartBookFacts>, limit: Int = 50): List<Int> =
    facts
        .filter { it.highlights > 0 }
        .sortedWith(compareByDescending<SmartBookFacts> { it.highlights }.thenBy { it.name.lowercase() })
        .take(limit)
        .map { it.id }

fun recentlyFinished(facts: List<SmartBookFacts>, limit: Int = 50): List<Int> =
    facts
        .filter { it.finished }
        .sortedWith(compareByDescending<SmartBookFacts> { it.lastAccess }.thenBy { it.name.lowercase() })
        .take(limit)
        .map { it.id }
