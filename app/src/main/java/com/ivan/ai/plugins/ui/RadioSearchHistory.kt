package com.ivan.ai.plugins.ui

/** Small bounded query history; it never owns or mutates the radio station catalogue. */
internal class RadioSearchHistory(initial: List<String> = emptyList(), private val limit: Int = 8) {
    private val queries = ArrayList<String>()

    init {
        require(limit in 1..32)
        initial.forEach { remember(it) }
    }

    fun remember(value: String): List<String> {
        val query = value.trim().replace(Regex("\\s+"), " ").take(80)
        if (query.isBlank()) return items()
        queries.removeAll { it.equals(query, ignoreCase = true) }
        queries.add(0, query)
        while (queries.size > limit) queries.removeAt(queries.lastIndex)
        return items()
    }

    fun items(): List<String> = queries.toList()
}
