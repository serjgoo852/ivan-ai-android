package com.ivan.ai.llm

/**
 * Pure policies for categorizing and matching explicit local-memory entries.
 * Kept independent of Android storage so the replacement rules can be unit-tested.
 */
internal object MemoryEntryPolicy {
    fun shouldReplaceExplicitEntry(
        existingText: String,
        existingCategory: String,
        normalizedText: String,
        newCategory: String
    ): Boolean {
        if (existingText.equals(normalizedText, ignoreCase = true)) return true
        // These are single-value profile facts in the current memory model.
        // Broad categories such as "phone" must never collapse distinct entries.
        return newCategory in setOf("user_name", "pet", "home_internet") &&
            existingCategory == newCategory
    }

    fun categoryForQuery(prompt: String): String {
        val normalized = prompt.lowercase().replace("ё", "е")
        return when {
            listOf("как меня зовут", "мое имя", "моё имя").any(normalized::contains) -> "user_name"
            listOf("как зовут мою собаку", "как зовут моего пса", "как зовут моего кота").any(normalized::contains) -> "pet"
            listOf("домашний интернет", "домашнего интернета", "какой у меня интернет", "мой интернет", "провайдер", "wi-fi", "wifi", "вайфай", "вай-фай", "вай фай").any(normalized::contains) -> "home_internet"
            listOf("мой номер телефона", "какой у меня телефон", "какой мой номер").any(normalized::contains) -> "phone"
            else -> ""
        }
    }

    fun categoryOf(value: String): String {
        val text = value.lowercase().replace("ё", "е")
        return when {
            Regex("""домашн\p{L}*\s+интернет|интернет\s+домашн\p{L}*|wi-?fi|вайфай""")
                .containsMatchIn(text) -> "home_internet"
            listOf("собак", "пес", "кошк", "кот").any(text::contains) -> "pet"
            listOf("телефон", "номер", "мобильн").any(text::contains) -> "phone"
            listOf("меня зовут", "мое имя", "моё имя").any(text::contains) -> "user_name"
            listOf("адрес", "живу в").any(text::contains) -> "address"
            listOf("день рождения", "родился", "родилась").any(text::contains) -> "birthday"
            else -> ""
        }
    }
}