package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryEntryPolicyTest {
    @Test
    fun distinctPhoneNumbersAreKeptAsSeparateEntries() {
        val home = "Домашний телефон: 8 800 111-22-33"
        val personal = "Личный телефон: 7 900 222-33-44"
        assertEquals("phone", MemoryEntryPolicy.categoryOf(home))
        assertEquals("phone", MemoryEntryPolicy.categoryOf(personal))
        assertFalse(MemoryEntryPolicy.shouldReplaceExplicitEntry(home, "phone", personal, "phone"))
    }

    @Test
    fun homeInternetFactCanBeUpdatedInItsSingletonCategory() {
        val saved = "Домашний интернет: провайдер example"
        assertTrue(MemoryEntryPolicy.shouldReplaceExplicitEntry(saved, "home_internet", saved, "home_internet"))
        assertTrue(MemoryEntryPolicy.shouldReplaceExplicitEntry(saved, "home_internet", "Домашний интернет: другой провайдер", "home_internet"))
    }

    @Test
    fun homeInternetHasItsOwnRetrievalCategory() {
        assertEquals("home_internet", MemoryEntryPolicy.categoryOf("Мой домашний интернет — провайдер example"))
        assertEquals("home_internet", MemoryEntryPolicy.categoryOf("Мой Wi-Fi"))
    }

    @Test
    fun existingNameAndPetCategoriesRemainStable() {
        assertEquals("user_name", MemoryEntryPolicy.categoryOf("Меня зовут Сергей"))
        assertEquals("pet", MemoryEntryPolicy.categoryOf("Мою собаку зовут Чача"))
    }

    @Test
    fun retrievalQueriesSelectTheExpectedMemoryCategory() {
        assertEquals("home_internet", MemoryEntryPolicy.categoryForQuery("Какой у меня домашний интернет?"))
        assertEquals("home_internet", MemoryEntryPolicy.categoryForQuery("Какой у меня домашний Wi-Fi?"))
        assertEquals("home_internet", MemoryEntryPolicy.categoryForQuery("Какой пароль от моего Wi-Fi?"))
        assertEquals("home_internet", MemoryEntryPolicy.categoryForQuery("Какой у меня Wi-Fi?"))
        assertEquals("home_internet", MemoryEntryPolicy.categoryForQuery("Какой у меня вайфай?"))
        assertEquals("phone", MemoryEntryPolicy.categoryForQuery("Какой у меня телефон?"))
        assertEquals("pet", MemoryEntryPolicy.categoryForQuery("Как зовут мою собаку?"))
        assertEquals("user_name", MemoryEntryPolicy.categoryForQuery("Как меня зовут?"))
    }

    @Test
    fun singletonProfileFactsCanBeUpdatedWithoutCreatingDuplicates() {
        assertTrue(MemoryEntryPolicy.shouldReplaceExplicitEntry("Собаку пользователя зовут Чача.", "pet", "Мою собаку зовут Чача", "pet"))
    }

    @Test
    fun distinctPhoneFactsAreNeverCollapsedByCategory() {
        assertFalse(MemoryEntryPolicy.shouldReplaceExplicitEntry("Публичный номер: 7 900 111-22-33", "phone", "Личный номер: 7 900 444-55-66", "phone"))
    }
}