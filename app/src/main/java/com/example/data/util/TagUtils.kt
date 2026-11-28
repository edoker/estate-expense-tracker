package com.example.data.util

enum class TagMatchMode {
    ANY,
    ALL
}

object TagUtils {
    const val MAX_TAG_LENGTH = 30
    const val MAX_PROJECT_TAGS = 100
    const val MAX_EXPENSE_TAGS = 20

    /**
     * Normalizes user-entered tag text:
     * trims whitespace, removes leading '#' symbols, collapses repeated spaces,
     * lowercases, and enforces max length.
     */
    fun normalizeTagName(raw: String): String {
        val cleaned = raw
            .trim()
            .trimStart('#')
            .trim()
            .replace(Regex("\\s+"), " ")
            .lowercase()
        return if (cleaned.length > MAX_TAG_LENGTH) {
            cleaned.substring(0, MAX_TAG_LENGTH).trim()
        } else {
            cleaned
        }
    }

    fun isValidTagName(raw: String): Boolean {
        val normalized = normalizeTagName(raw)
        return normalized.isNotEmpty() && normalized.length <= MAX_TAG_LENGTH
    }

    fun normalizeTagList(tags: List<String>, maxCount: Int = MAX_EXPENSE_TAGS): List<String> {
        return tags
            .map { normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(maxCount)
    }

    fun formatTagsForReport(tags: List<String>): String {
        if (tags.isEmpty()) return ""
        return tags
            .map { normalizeTagName(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ") { "#$it" }
    }

    fun matchesTagFilter(
        expenseTags: List<String>,
        selectedTags: Set<String>,
        matchMode: TagMatchMode
    ): Boolean {
        if (selectedTags.isEmpty()) return true
        val normalizedExpenseTags = expenseTags.map { normalizeTagName(it) }.toSet()
        val normalizedSelected = selectedTags.map { normalizeTagName(it) }.filter { it.isNotEmpty() }
        if (normalizedSelected.isEmpty()) return true
        return when (matchMode) {
            TagMatchMode.ANY -> normalizedSelected.any { it in normalizedExpenseTags }
            TagMatchMode.ALL -> normalizedSelected.all { it in normalizedExpenseTags }
        }
    }
}
