package com.bernaferrari.changedetection.detection

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Which text a condition reads. Added and removed text are whole lines, so a line that was edited is both. */
@Serializable
enum class AlertInput { CURRENT, PREVIOUS, ADDED, REMOVED }

@Serializable
data class AlertCondition(
    val input: AlertInput = AlertInput.CURRENT,
    val contains: Boolean = true,
    val phrase: String = "",
)

/**
 * Decides whether a saved change is worth a notification. Rules never decide whether a change is saved, and
 * a page without rules notifies about every change.
 */
@Serializable
data class AlertRules(val matchAll: Boolean = false, val conditions: List<AlertCondition> = emptyList()) {
    /** A row whose phrase is still blank says nothing yet, so it neither matches nor blocks. */
    private val active: List<AlertCondition> get() = conditions.filter { it.phrase.isNotBlank() }

    val isEmpty: Boolean get() = active.isEmpty()

    /** Blank for no rules, so untouched pages keep an empty column. */
    fun encode(): String = if (isEmpty) "" else rulesJson.encodeToString(serializer(), copy(conditions = active.map { it.copy(phrase = it.phrase.trim()) }))

    /** Both arguments are readable text, one passage per line. Letter case and spacing never matter. */
    fun matches(previous: String, current: String): Boolean {
        if (isEmpty) return true
        val before = previous.comparableLines()
        val after = current.comparableLines()
        fun holds(condition: AlertCondition): Boolean {
            val lines = when (condition.input) {
                AlertInput.CURRENT -> after
                AlertInput.PREVIOUS -> before
                AlertInput.ADDED -> after.without(before)
                AlertInput.REMOVED -> before.without(after)
            }
            val phrase = condition.phrase.comparable()
            return lines.any { phrase in it } == condition.contains
        }
        return if (matchAll) active.all(::holds) else active.any(::holds)
    }

    companion object {
        /** Rules this version cannot read count as no rules: an extra alert is better than a silent page. */
        fun decode(stored: String): AlertRules = if (stored.isBlank()) {
            AlertRules()
        } else {
            try {
                rulesJson.decodeFromString(serializer(), stored)
            } catch (_: IllegalArgumentException) {
                AlertRules()
            }
        }
    }
}

private val rulesJson = Json { ignoreUnknownKeys = true }

/** Uses [Char.isWhitespace] because `\s` leaves out no-break and typographic spaces on some platforms. */
private fun String.comparable(): String = buildString {
    for (char in this@comparable) {
        if (!char.isWhitespace()) {
            append(char)
        } else if (isNotEmpty() && last() != ' ') {
            append(' ')
        }
    }
}.trimEnd().lowercase()

private fun String.comparableLines(): List<String> = lines().map { it.comparable() }.filter { it.isNotEmpty() }

/** Lines beyond those also present in [other]. Counting repeats means a second identical line is still new. */
private fun List<String>.without(other: List<String>): List<String> {
    val remaining = other.groupingBy { it }.eachCount().toMutableMap()
    return filter { line ->
        val count = remaining[line] ?: 0
        if (count > 0) remaining[line] = count - 1
        count == 0
    }
}
