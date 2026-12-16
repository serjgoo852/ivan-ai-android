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
        assertFalse(MemoryEntryPolicy.isSameExplicitEntry(home, personal))
    }

    @Test
    fun exactRepeatedExplicitFactCanBeUpdatedWithoutReplacingOtherFacts() {
        val saved = "Домашний интернет: провайдер example"
        assertTrue(MemoryEntryPolicy.isSameExplicitEntry(saved, saved))
        assertFalse(
            MemoryEntryPolicy.isSameExplicitEntry(
                saved,
                "Домашний интернет: другой провайдер"
            )
        )
    }

    @Test
    fun homeInternetHasItsOwnRetrievalCategory() {
        assertEquals(
            "home_internet",
            MemoryEntryPolicy.categoryOf("Мой домашний интернет — провайдер example")
        )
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
        assertEquals("phone", MemoryEntryPolicy.categoryForQuery("Какой у меня телефон?"))
        assertEquals("pet", MemoryEntryPolicy.categoryForQuery("Как зовут мою собаку?"))
        assertEquals("user_name", MemoryEntryPolicy.categoryForQuery("Как меня зовут?"))
    }

}
