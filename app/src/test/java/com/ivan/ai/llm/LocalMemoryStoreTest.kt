package com.ivan.ai.llm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class LocalMemoryStoreTest {

    @Test fun benchmarkRussianAndEnglishMemoryContextSelection() {
        val entries = (0 until 1_000).map { index ->
            LocalMemoryStore.Entry(
                id = "note-$index",
                text = if (index % 2 == 0) "Заметка номер $index: пользователь хранит велосипед в гараже." 
                    else "Note number $index: user keeps a bicycle in the garage.",
                category = "",
                createdAt = index.toLong(),
                updatedAt = index.toLong()
            )
        }
        val queries = listOf(
            "Где хранится мой велосипед?",
            "Where do I keep my bicycle?"
        )
        queries.forEachIndexed { index, query ->
            repeat(5) { LocalMemoryStore.buildContextForEntries(entries, query) }
            val samples = List(25) {
                val started = System.nanoTime()
                val contexts = LocalMemoryStore.buildRequestContextsForEntries(entries, query)
                val assembledPrompt = appendRetrievedMemory(
                    "[ОНЛАЙН-КОНТЕКСТ]\ntrusted\n[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]\n$query",
                    contexts.retrievedContext
                )
                val elapsed = System.nanoTime() - started
                assertTrue(contexts.stableContext.isNotBlank())
                assertTrue(contexts.retrievedContext.contains(if (index == 0) "велосипед" else "bicycle", ignoreCase = true))
                assertTrue(assembledPrompt.endsWith(query))
                elapsed
            }.sorted()
            val medianMs = samples[samples.size / 2] / 1_000_000.0
            val p95Ms = samples[((samples.size - 1) * 95) / 100] / 1_000_000.0
            println("IVAN_PERF memory_request_assembly locale=${if (index == 0) "ru" else "en"} entries=${entries.size} iterations=${samples.size} median_ms=$medianMs p95_ms=$p95Ms")
            assertTrue("Memory request assembly exceeded 5 seconds: $query", p95Ms < 5_000.0)
        }
    }

    @Test fun relevantOlderNoteIsRetrievedEvenWhenPinnedFactsFillStableSnapshot() {
        val entries = mutableListOf(
            LocalMemoryStore.Entry("name", "Пользователя зовут Сергей.", "user_name", 1L, 1L),
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Бим.", "pet", 2L, 2L),
            LocalMemoryStore.Entry("code", "Кодовое слово пользователя — МАЯК.", "code_word", 3L, 3L),
            LocalMemoryStore.Entry("phone", "Номер телефона пользователя сохранён.", "phone", 4L, 4L),
            LocalMemoryStore.Entry("address", "Адрес пользователя сохранён.", "address", 5L, 5L),
            LocalMemoryStore.Entry("birthday", "День рождения пользователя сохранён.", "birthday", 6L, 6L),
            LocalMemoryStore.Entry("old-bike", "Велосипед пользователя хранится в гараже.", "", 7L, 7L)
        )
        for (index in 1..10) {
            entries += LocalMemoryStore.Entry(
                "recent-$index", "Недавняя заметка без совпадения $index.", "", 100L + index, 100L + index
            )
        }

        val contexts = LocalMemoryStore.buildRequestContextsForEntries(entries, "Где хранится мой велосипед?")
        assertTrue(contexts.stableContext.contains("Пользователя зовут Сергей."))
        assertTrue(contexts.stableContext.contains("Питомца пользователя зовут Бим."))
        assertTrue(contexts.retrievedContext.contains("Велосипед пользователя хранится в гараже."))
        assertTrue(contexts.selectedCount > 8)
    }

    @Test fun questionSpecificRetrievalFindsNotesOutsideStableSnapshotInRussianAndEnglish() {
        val entries = (0 until 250).map { index ->
            LocalMemoryStore.Entry(
                id = "note-$index",
                text = when {
                    index % 2 == 0 -> "Заметка $index: велосипед пользователя находится в гараже."
                    else -> "Note $index: the user's bicycle is kept in the garage."
                },
                category = "",
                createdAt = index.toLong(),
                updatedAt = index.toLong()
            )
        }
        val russian = LocalMemoryStore.buildAdditionalContextForEntries(entries, "Где находится мой велосипед?")
        val english = LocalMemoryStore.buildAdditionalContextForEntries(entries, "Where is my bicycle?")
        assertTrue(russian.contains("велосипед"))
        assertTrue(english.contains("bicycle"))
    }

    @Test fun questionSpecificMemoryDoesNotRequireSessionResetWhenNotebookRevisionIsStable() {
        assertFalse(shouldResetMemorySession(null, "missing:0", "", ""))
        assertTrue(shouldResetMemorySession(null, "1700000000000:2048:1", "", "Сохранённое имя: Сергей"))
        assertTrue(shouldResetMemorySession("1700000000000:2048:1", "1700000001:2048:2", "same", "same"))
        assertFalse(shouldResetMemorySession("1700000000:2048:1", "1700000000:2048:1", "same", "same"))
        val enriched = "[ОНЛАЙН-КОНТЕКСТ]\nданные\n[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]\nWhere is my bicycle?"
        val result = appendRetrievedMemory(enriched, "Велосипед хранится в гараже.")
        assertTrue(result.indexOf("Велосипед хранится в гараже.") < result.indexOf("[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]"))
        assertTrue(result.endsWith("Where is my bicycle?"))
    }

    @Test fun recognizesCommonUserNameQuestions() {
        listOf(
            "Как меня зовут?", "Как зовут пользователя?", "Как зовут меня?",
            "Какое у меня имя?", "Какое моё имя?", "Какое имя я называл?",
            "Какое имя я называла?", "Ты помнишь, как меня зовут?",
            "Помнишь моё имя?", "Назови моё имя", "Имя пользователя?"
        ).forEach { prompt ->
            assertTrue("Expected name question: $prompt", LocalMemoryStore.isUserNameQuestion(prompt))
        }
    }

    @Test fun doesNotClassifyUnrelatedPromptsAsNameQuestions() {
        listOf("Придумай имя для проекта", "Как назвать собаку?", "Каково значение имени Иван?")
            .forEach { prompt ->
                assertFalse("Unexpected name-question match: $prompt", LocalMemoryStore.isUserNameQuestion(prompt))
            }
    }

    @Test fun encryptedMemoryEnvelopeConstantsRemainCompatible() {
        assertEquals("IVM1", LocalMemoryStore.MEMORY_FILE_MAGIC)
        assertEquals(12, LocalMemoryStore.MEMORY_FILE_IV_BYTES)
        assertEquals(128, LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS)
    }
    @Test fun legacyEncryptedMemoryEnvelopeRoundTrips() {
        val key = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        val iv = ByteArray(LocalMemoryStore.MEMORY_FILE_IV_BYTES).also(SecureRandom()::nextBytes)
        val plaintext = """[{"id":"legacy-id","text":"Пользователя зовут Сергей.","category":"user_name","createdAt":1,"updatedAt":1}]"""
            .toByteArray(Charsets.UTF_8)

        val encrypt = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS, iv))
        }
        val legacyBytes = LocalMemoryStore.MEMORY_FILE_MAGIC.toByteArray(Charsets.US_ASCII) +
            iv + encrypt.doFinal(plaintext)

        val header = legacyBytes.copyOfRange(0, LocalMemoryStore.MEMORY_FILE_MAGIC.length)
            .toString(Charsets.US_ASCII)
        assertEquals("IVM1", header)
        val storedIv = legacyBytes.copyOfRange(
            LocalMemoryStore.MEMORY_FILE_MAGIC.length,
            LocalMemoryStore.MEMORY_FILE_MAGIC.length + LocalMemoryStore.MEMORY_FILE_IV_BYTES
        )
        val ciphertext = legacyBytes.copyOfRange(
            LocalMemoryStore.MEMORY_FILE_MAGIC.length + LocalMemoryStore.MEMORY_FILE_IV_BYTES,
            legacyBytes.size
        )
        val decrypt = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(LocalMemoryStore.MEMORY_FILE_GCM_TAG_BITS, storedIv))
        }
        assertArrayEquals(plaintext, decrypt.doFinal(ciphertext))
    }

    @Test fun extractsRussianAndEnglishNamesAndPets() {
        assertEquals(listOf("Пользователя зовут Сергей." to "user_name"),
            LocalMemoryStore.conversationalFacts("Меня зовут Сергей"))
        assertEquals(listOf("Питомца пользователя зовут Rex." to "pet"),
            LocalMemoryStore.conversationalFacts("My dog's name is Rex"))
        assertEquals(listOf(
            "Пользователя зовут Alex." to "user_name",
            "Питомца пользователя зовут Max." to "pet"
        ), LocalMemoryStore.conversationalFacts("My name is Alex. My dog is named Max."))
        assertEquals(listOf("Питомца пользователя зовут Бим." to "pet"),
            LocalMemoryStore.conversationalFacts("Мою собаку зовут Бим"))
    }

    @Test fun parsesExplicitRememberCommandsInBothLanguages() {
        assertEquals("я люблю шахматы", LocalMemoryStore.parseExplicitRememberCommand("Запомни: я люблю шахматы"))
        assertEquals("I prefer concise answers", LocalMemoryStore.parseExplicitRememberCommand("Remember that I prefer concise answers"))
        assertEquals("my favorite color is blue", LocalMemoryStore.parseExplicitRememberCommand("Please save to memory: my favorite color is blue"))
        assertEquals(null, LocalMemoryStore.parseExplicitRememberCommand("Расскажи о шахматах"))
    }

    @Test fun recognizesMemoryListRequestsInBothLanguages() {
        assertTrue(LocalMemoryStore.isMemoryListQuestion("Что ты обо мне помнишь?"))
        assertTrue(LocalMemoryStore.isMemoryListQuestion("What do you remember about me?"))
        assertFalse(LocalMemoryStore.isMemoryListQuestion("What is memory in Android?"))
    }

    @Test fun selectsNameAndPetCategoriesForMemoryLookup() {
        assertEquals("user_name", LocalMemoryStore.preferredMemoryCategory("What is my name?"))
        assertEquals("user_name", LocalMemoryStore.preferredMemoryCategory("Как меня зовут?"))
        assertEquals("pet", LocalMemoryStore.preferredMemoryCategory("What is my dog's name?"))
        assertEquals("pet", LocalMemoryStore.preferredMemoryCategory("Как зовут мою собаку?"))
        assertEquals("", LocalMemoryStore.preferredMemoryCategory("Расскажи анекдот"))
    }

    @Test fun recognizesPetNameQuestionsAcrossDifferentPhrasings() {
        listOf(
            "Как зовут мою собаку?",
            "А кличка моего пса какая?",
            "Ты помнишь имя моего питомца?",
            "What is my dog's name?",
            "Do you remember my pet's name?"
        ).forEach { assertEquals("pet", LocalMemoryStore.preferredMemoryCategory(it)) }
        assertFalse(LocalMemoryStore.isPetNameQuestion("Расскажи о собаках"))
    }

    @Test fun pinnedPetMemorySurvivesCodeWordAndManyOtherFactsAndRepeatedQuestions() {
        val facts = buildList {
            add(LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Рекс.", "pet", 1L, 1L))
            add(LocalMemoryStore.Entry("name", "Пользователя зовут Сергей.", "user_name", 2L, 2L))
            add(LocalMemoryStore.Entry("code", "Кодовое слово пользователя — СЕВЕР.", "code_word", 3L, 3L))
            for (index in 1..14) add(LocalMemoryStore.Entry("fact-$index", "Дополнительный факт номер $index.", "", index + 3L, index + 3L))
        }
        val selected = LocalMemoryStore.selectContextEntries(facts)
        val context = LocalMemoryStore.buildContextForEntries(facts)
        assertTrue(selected.any { it.id == "pet" })
        assertTrue(context.contains("Питомца пользователя зовут Рекс."))
        assertTrue(context.contains("Кодовое слово пользователя — СЕВЕР."))
        assertTrue(context.contains("Пользователя зовут Сергей."))
        assertEquals(context, LocalMemoryStore.buildContextForEntries(facts))
    }

    @Test fun petFactRemainsInStableContextAfterUnrelatedFollowUpTurns() {
        val facts = listOf(
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Бим.", "pet", 1L, 1L),
            LocalMemoryStore.Entry("code", "Кодовое слово — МАЯК.", "code_word", 2L, 2L),
            LocalMemoryStore.Entry("hobby", "Пользователь любит шахматы.", "", 3L, 3L)
        )
        val initial = LocalMemoryStore.buildContextForEntries(facts)
        val afterCodeWordQuestion = LocalMemoryStore.buildContextForEntries(facts)
        val afterSmallTalk = LocalMemoryStore.buildContextForEntries(facts)
        val repeatedPetQuestion = LocalMemoryStore.buildContextForEntries(facts)
        assertEquals(initial, afterCodeWordQuestion)
        assertEquals(initial, afterSmallTalk)
        assertEquals(initial, repeatedPetQuestion)
        assertTrue(repeatedPetQuestion.contains("Питомца пользователя зовут Бим."))
    }


    @Test fun replacingPhoneKeepsOnlyNewestNumberAcrossQuestionsAndSessionRefresh() {
        val firstNumber = "+7 900 111-22-33"
        val newestNumber = "+7 999 123-45-67"
        val legacyEntries = listOf(
            LocalMemoryStore.Entry("legacy-number-only", firstNumber, "", 1L, 1L),
            LocalMemoryStore.Entry("legacy-phone-text", "Мой старый номер телефона: +7 900 000-00-00", "", 2L, 2L),
            LocalMemoryStore.Entry("old-phone-category", "Номер телефона пользователя: +7 901 222-33-44", "phone", 3L, 3L),
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Бим.", "pet", 4L, 4L)
        )
        val legacyContext = LocalMemoryStore.buildRequestContextsForEntries(legacyEntries, "Какой мой номер телефона?")
        assertTrue(legacyContext.stableContext.contains("+7 901 222-33-44"))
        assertFalse(legacyContext.stableContext.contains(firstNumber))
        assertFalse(legacyContext.retrievedContext.contains(firstNumber))
        assertFalse(legacyContext.retrievedContext.contains("+7 900 000-00-00"))

        val firstFact = LocalMemoryStore.conversationalFacts("Мой номер телефона: $firstNumber")
            .single { it.second == "phone" }
        var entries = LocalMemoryStore.upsertCategoryEntry(legacyEntries, firstFact.first, firstFact.second, 10L)
        val firstContext = LocalMemoryStore.buildRequestContextsForEntries(entries, "Какой мой номер телефона?")
        assertTrue(firstContext.stableContext.contains(firstNumber))

        val replacement = LocalMemoryStore.conversationalFacts("Мой новый номер телефона: $newestNumber")
            .single { it.second == "phone" }
        entries = LocalMemoryStore.upsertCategoryEntry(entries, replacement.first, replacement.second, 20L)
        val immediate = LocalMemoryStore.buildRequestContextsForEntries(entries, "Какой мой номер телефона?")
        assertTrue(immediate.stableContext.contains(newestNumber))
        assertFalse(immediate.stableContext.contains(firstNumber))
        assertFalse(immediate.retrievedContext.contains(firstNumber))

        listOf("Расскажи анекдот", "Как погода?", "What is a bicycle?").forEach { prompt ->
            val later = LocalMemoryStore.buildRequestContextsForEntries(entries, prompt)
            assertTrue(later.stableContext.contains(newestNumber))
            assertFalse(later.stableContext.contains(firstNumber))
            assertFalse(later.retrievedContext.contains(firstNumber))
        }
        val refreshed = LocalMemoryStore.buildRequestContextsForEntries(entries.toList(), "What is my phone number?")
        val oldRevision = LocalMemoryStore.memoryContentRevision("IVM1-old-phone".toByteArray())
        val newRevision = LocalMemoryStore.memoryContentRevision("IVM1-new-phone".toByteArray())
        assertNotEquals(oldRevision, newRevision)
        assertTrue(shouldResetMemorySession(oldRevision, newRevision, firstContext.stableContext, immediate.stableContext))
        assertTrue(refreshed.stableContext.contains(newestNumber))
        assertFalse(refreshed.stableContext.contains(firstNumber))
    }

    @Test fun dictatedPhoneReplacementIsVerifiedBeforeAcknowledgementAndReturnedByNextQuestion() {
        val oldNumber = "+7 900 111-22-33"
        val dictatedNumber = "+7 999 123-45-67"
        val legacy = listOf(
            LocalMemoryStore.Entry("legacy-raw", oldNumber, "", 1L, 1L),
            LocalMemoryStore.Entry("legacy-phone", "Старый номер телефона: $oldNumber", "", 2L, 2L),
            LocalMemoryStore.Entry("categorized-old", "Номер телефона пользователя: $oldNumber", "phone", 3L, 3L)
        )

        val dictated = "Мой новый номер телефона: $dictatedNumber"
        val fact = LocalMemoryStore.conversationalFacts(dictated).single { it.second == "phone" }
        assertTrue(LocalMemoryStore.verifiedPhoneCaptureResponse(dictated, dictatedNumber, legacy) == null)
        val persisted = LocalMemoryStore.upsertCategoryEntry(legacy, fact.first, fact.second, 10L)
        assertTrue(LocalMemoryStore.hasExactlyOnePhoneEntry(persisted, LocalMemoryStore.phoneDigits(dictatedNumber)))

        val acknowledgement = LocalMemoryStore.verifiedPhoneCaptureResponse(dictated, dictatedNumber, persisted)
        assertTrue(acknowledgement != null)
        assertTrue(acknowledgement!!.contains(dictatedNumber))
        assertFalse(acknowledgement.contains(oldNumber))

        val nextQuestion = LocalMemoryStore.buildRequestContextsForEntries(persisted, "Какой у меня номер телефона?")
        assertTrue(nextQuestion.stableContext.contains(dictatedNumber))
        assertFalse(nextQuestion.stableContext.contains(oldNumber))
        assertFalse(nextQuestion.retrievedContext.contains(oldNumber))

        val englishQuestion = LocalMemoryStore.buildRequestContextsForEntries(persisted, "What is my phone number?")
        assertTrue(englishQuestion.stableContext.contains(dictatedNumber))
        assertFalse(englishQuestion.stableContext.contains(oldNumber))
    }

    @Test fun phoneLookupQuestionsAreNotMisclassifiedAsPhoneCapture() {
        listOf(
            "Мой номер",
            "Напиши мой номер телефона",
            "Какой у меня номер",
            "Какой у меня номер телефона?",
            "Какой у меня номер",
            "Скажи мой телефон",
            "What is my phone number?",
            "Write my number",
            "Tell me my phone number"
        ).forEach { prompt ->
            assertTrue("Expected phone lookup: $prompt", LocalMemoryStore.isPhoneLookupQuestion(prompt))
        }
        listOf(
            "Запомни номер телефона 79841786999",
            "Сохрани мой новый номер телефона 79841786999",
            "Remember my phone number is 79841786999"
        ).forEach { prompt ->
            assertFalse("Save command must not be a lookup: $prompt", LocalMemoryStore.isPhoneLookupQuestion(prompt))
        }
    }

    @Test fun exactPhoneSaveDialogReturnsSamePersistedNumberForBothLookupTurns() {
        val command = "Запомни номер телефона 79841786999"
        val payload = requireNotNull(LocalMemoryStore.parseExplicitRememberCommand(command))
        assertEquals("номер телефона 79841786999", payload)
        val phone = requireNotNull(LocalMemoryStore.extractPersonalPhoneNumber(payload))
        assertEquals("79841786999", phone)

        val persisted = LocalMemoryStore.upsertCategoryEntry(
            emptyList(), "Номер телефона пользователя: $phone", "phone", 123456L
        )
        assertTrue(LocalMemoryStore.hasExactlyOnePhoneEntry(persisted, "79841786999"))
        val acknowledgement = LocalMemoryStore.verifiedPhoneCaptureResponse(command, phone, persisted)
        assertTrue(acknowledgement?.contains("79841786999") == true)

        val firstQuestion = "Мой номер"
        val secondQuestion = "Напиши мой номер телефона"
        val thirdQuestion = "Мой номер телефона"
        assertTrue(LocalMemoryStore.isPhoneLookupQuestion(firstQuestion))
        assertTrue(LocalMemoryStore.isPhoneLookupQuestion(secondQuestion))
        assertTrue(LocalMemoryStore.isPhoneLookupQuestion(thirdQuestion))
        assertFalse(LocalMemoryStore.isPhoneLookupQuestion(command))
        assertFalse("The word 'number' in an ordinary note must not trigger phone lookup",
            LocalMemoryStore.isPhoneLookupQuestion("The number in this note is 42"))
        listOf(firstQuestion, secondQuestion, thirdQuestion).forEach { query ->
            val response = requireNotNull(LocalMemoryStore.phoneLookupResponseForEntries(persisted, query))
            assertTrue("Query '$query' must return the persisted number: $response", response.contains("79841786999"))
            assertFalse(response.contains("не удалось надёжно распознать номер", ignoreCase = true))
        }
    }

    @Test fun explicitPhoneSaveThenRussianLookupsReturnStoredNumber() {
        val explicitCommand = "Запомни номер телефона 79841786999"
        val rememberedPayload = LocalMemoryStore.parseExplicitRememberCommand(explicitCommand)
        assertEquals("номер телефона 79841786999", rememberedPayload)
        val number = requireNotNull(LocalMemoryStore.extractPersonalPhoneNumber(requireNotNull(rememberedPayload)))
        assertEquals("79841786999", number)
        assertTrue(LocalMemoryStore.hasPersonalPhoneIntent(explicitCommand))
        val entries = LocalMemoryStore.upsertCategoryEntry(
            emptyList(), "Номер телефона пользователя: $number", "phone", 100L
        )
        assertTrue(LocalMemoryStore.hasExactlyOnePhoneEntry(entries, number))
        val acknowledgement = LocalMemoryStore.verifiedPhoneCaptureResponse(explicitCommand, number, entries)
        assertTrue("Save acknowledgement must follow verified persistence", acknowledgement?.contains(number) == true)
        assertEquals(number, LocalMemoryStore.phoneNumberForLookup(entries))

        listOf("Мой номер", "Напиши мой номер телефона", "Какой у меня номер").forEach { query ->
            assertTrue(LocalMemoryStore.isPhoneLookupQuestion(query))
            val response = LocalMemoryStore.phoneLookupResponseForEntries(entries, query)
            assertTrue("Query '$query' must return the saved number: $response", response?.contains(number) == true)
        }
    }

    @Test fun phoneLookupReturnsLatestPhoneEntryAndDoesNotInventMissingNumber() {
        val entries = listOf(
            LocalMemoryStore.Entry("old", "Номер телефона пользователя: +7 900 111-22-33", "phone", 1L, 1L),
            LocalMemoryStore.Entry("new", "Номер телефона пользователя: 79841786999", "phone", 2L, 2L)
        )
        assertEquals("79841786999", LocalMemoryStore.phoneNumberForLookup(entries))
        assertEquals(null, LocalMemoryStore.phoneNumberForLookup(emptyList()))
        assertEquals(
            "В личной памяти сохранённый номер телефона не найден.",
            LocalMemoryStore.phoneLookupResponseForEntries(emptyList(), "Мой номер")
        )
    }

    @Test fun phoneCaptureDoesNotAcknowledgeWhenSpeechIntentHasNoRecognizedDigits() {
        val prompt = "Запомни мой новый номер телефона, он такой"
        assertTrue(LocalMemoryStore.hasPersonalPhoneIntent(prompt))
        assertTrue(LocalMemoryStore.extractPersonalPhoneNumber(prompt) == null)
        assertEquals(
            "Не удалось надёжно распознать номер, поэтому я его не сохранял. Повторите номер, произнося цифры.",
            LocalMemoryStore.phoneCaptureFailureResponse(prompt)
        )
        assertFalse(LocalMemoryStore.hasExactlyOnePhoneEntry(emptyList(), "79991234567"))
    }

    @Test fun personalPhoneExtractionWorksInRussianAndEnglish() {
        assertEquals("+7 999 123-45-67",
            LocalMemoryStore.extractPersonalPhoneNumber("Мой новый номер телефона: +7 999 123-45-67"))
        assertEquals("+1 (415) 555-0123",
            LocalMemoryStore.extractPersonalPhoneNumber("My phone number is +1 (415) 555-0123"))
        assertEquals("+7 999 123-45-67",
            LocalMemoryStore.extractPersonalPhoneNumber("Новый номер телефона: +7 999 123-45-67"))
        assertTrue(LocalMemoryStore.conversationalFacts("Новый номер телефона: +7 999 123-45-67")
            .any { it.second == "phone" })
        assertEquals(null, LocalMemoryStore.extractPersonalPhoneNumber("Номер телефона организации: +7 999 123-45-67"))
        assertEquals(null, LocalMemoryStore.extractPersonalPhoneNumber("Мой номер заказа 123456"))
    }

    @Test fun recognizesRussianDictatedPhoneNumbersAsDigitsWithoutChangingOtherCaptureRules() {
        val spoken = "Запомни мой новый номер телефона: восемь девятьсот восемьдесят четыре один семь восемь шесть девять девять девять"
        assertEquals("89841786999", LocalMemoryStore.extractPersonalPhoneNumber(spoken))
        val explicitPayload = requireNotNull(LocalMemoryStore.parseExplicitRememberCommand(spoken))
        assertEquals("89841786999", LocalMemoryStore.normalizeReplacementValue(explicitPayload, "phone"))
        assertTrue(LocalMemoryStore.conversationalFacts(spoken).any { it.second == "phone" && it.first.endsWith("89841786999") })
        assertEquals("89841786999", LocalMemoryStore.spokenRussianPhoneDigits(
            "восемь девятьсот восемьдесят четыре один семь восемь шесть девять девять девять"
        ))
        assertEquals("+79841786999", LocalMemoryStore.spokenRussianPhoneDigits(
            "плюс семь девятьсот восемьдесят четыре один семь восемь шесть девять девять девять"
        ))
        assertEquals("89841786999", LocalMemoryStore.spokenRussianPhoneDigits(
            "восемь девятьсот восемьдесят четыре один семь восемь шесть девять девять девять, запомни"
        ))
        assertEquals(null, LocalMemoryStore.extractPersonalPhoneNumber("Запомни номер заказа восемь девять"))
    }

    @Test fun categoryUpdateReplacesOldValueAndRemovesLegacyDuplicates() {
        val old = listOf(
            LocalMemoryStore.Entry("phone-old", "Номер телефона: +7 900 111-22-33", "phone", 1L, 1L),
            LocalMemoryStore.Entry("phone-duplicate", "Мой телефон +7 900 000-00-00", "phone", 2L, 2L),
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Рекс.", "pet", 3L, 3L)
        )
        val updated = LocalMemoryStore.upsertCategoryEntry(
            old, "Номер телефона пользователя: +7 999 123-45-67", "phone", 10L
        )
        assertEquals(2, updated.size)
        assertEquals("Номер телефона пользователя: +7 999 123-45-67", updated.single { it.category == "phone" }.text)
        assertEquals(10L, updated.single { it.category == "phone" }.updatedAt)
        assertEquals("Рекс", updated.single { it.category == "pet" }.text.substringAfter("зовут ").removeSuffix("."))
        val context = LocalMemoryStore.buildContextForEntries(updated)
        assertTrue(context.contains("+7 999 123-45-67"))
        assertFalse(context.contains("+7 900 111-22-33"))
        assertFalse(context.contains("+7 900 000-00-00"))
    }

    @Test fun deleteCommandsRecognizeRussianAndEnglishVariants() {
        listOf(
            "Забудь мой номер телефона",
            "Удали номер телефона",
            "Удали из памяти номер телефона",
            "Сотри запись: номер телефона",
            "Forget my phone number",
            "Delete my phone number",
            "Remove phone number"
        ).forEach { prompt ->
            assertTrue("Expected delete command: $prompt", !LocalMemoryStore.parseDeleteCommand(prompt).isNullOrBlank())
        }
    }

    @Test fun deletingFactRemovesItFromSubsequentMemoryContext() {
        val entries = listOf(
            LocalMemoryStore.Entry("phone", "Номер телефона пользователя: +7 900 111-22-33", "phone", 1L, 1L),
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Бим.", "pet", 2L, 2L)
        )
        val (remaining, removed) = LocalMemoryStore.deleteMatchingEntries(entries, "номер телефона")
        assertEquals(1, removed)
        val contextAfterDelete = LocalMemoryStore.buildContextForEntries(remaining)
        assertFalse(contextAfterDelete.contains("+7 900 111-22-33"))
        assertTrue(contextAfterDelete.contains("Бим"))
    }

    @Test fun correctionWithoutNewValueDoesNotPretendToUpdate() {
        assertTrue(LocalMemoryStore.isCorrectionIntent("Перепиши. Ты его неправильно записал, перепиши"))
        assertTrue(LocalMemoryStore.isCorrectionIntent("Please correct that"))
        assertEquals("phone" to "+7 999 123-45-67",
            LocalMemoryStore.parseExplicitUpdateCommand("Исправь номер телефона на +7 999 123-45-67"))
        assertEquals("phone" to "+7 999 123-45-67",
            LocalMemoryStore.parseExplicitUpdateCommand("Replace phone number: +7 999 123-45-67"))
        assertEquals("phone" to "+7 999 123-45-67",
            LocalMemoryStore.parseExplicitUpdateCommand("Please correct phone number to +7 999 123-45-67"))
        assertTrue(LocalMemoryStore.parseDeleteCommand("Please delete my phone number") != null)
        assertEquals(null, LocalMemoryStore.parseExplicitUpdateCommand("Перепиши. Ты его неправильно записал, перепиши"))
    }


    @Test fun arbitraryNotesAreSelectedByQuestionAndCanBeReplaced() {
        val entries = listOf(
            LocalMemoryStore.Entry("note-1", "Пользователь предпочитает чай без сахара.", "", 1L, 1L),
            LocalMemoryStore.Entry("note-2", "Велосипед хранится в гараже у дома.", "", 2L, 2L),
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Бим.", "pet", 3L, 3L)
        )
        val context = LocalMemoryStore.buildContextForEntries(entries, "Где хранится мой велосипед?")
        assertTrue(context.contains("Велосипед хранится в гараже у дома."))
        assertTrue(context.contains("Питомца пользователя зовут Бим."))

        val updated = LocalMemoryStore.replaceMatchingNoteEntries(
            entries, "заметку про велосипед", "Велосипед теперь хранится в кладовой.", 10L
        )
        requireNotNull(updated)
        assertEquals(3, updated.size)
        assertTrue(updated.any { it.text == "Велосипед теперь хранится в кладовой." && it.id == "note-2" })
        val refreshedContext = LocalMemoryStore.buildContextForEntries(updated, "Где хранится мой велосипед?")
        assertTrue(refreshedContext.contains("Велосипед теперь хранится в кладовой."))
        assertFalse(refreshedContext.contains("Велосипед хранится в гараже у дома."))
    }

    @Test fun ambiguousNoteReplacementDoesNotDeleteOrOverwriteAnything() {
        val entries = listOf(
            LocalMemoryStore.Entry("note-1", "Велосипед хранится в гараже.", "", 1L, 1L),
            LocalMemoryStore.Entry("note-2", "Велосипед нужно отремонтировать.", "", 2L, 2L)
        )
        assertEquals(null, LocalMemoryStore.replaceMatchingNoteEntries(
            entries, "велосипед", "Новая запись", 10L
        ))
        assertEquals(2, entries.size)
        assertTrue(entries.any { it.text == "Велосипед хранится в гараже." })
        assertTrue(entries.any { it.text == "Велосипед нужно отремонтировать." })
    }

    @Test fun arbitraryNoteCorrectionCanAskForReplacementAndTargetNote() {
        assertEquals("про велосипед", LocalMemoryStore.parseCorrectionTarget("Перепиши заметку про велосипед"))
        val entries = listOf(LocalMemoryStore.Entry("note", "Велосипед хранится в гараже.", "", 1L, 1L))
        assertEquals(1, LocalMemoryStore.matchingNoteEntries(entries, "про велосипед").size)
    }

    @Test fun recognizesEnglishNameQuestions() {
        assertTrue(LocalMemoryStore.isUserNameQuestion("What is my name?"))
        assertTrue(LocalMemoryStore.isUserNameQuestion("Do you remember my name?"))
    }
    @Test fun explicitCodeWordSaveThenShortRussianLookupReturnsOnlySavedFact() {
        val command = "Запомни кодовое слово мозг"
        val payload = requireNotNull(LocalMemoryStore.parseExplicitRememberCommand(command))
        assertEquals("кодовое слово мозг", payload)
        val category = LocalMemoryStore.categoryOf(payload)
        assertEquals("code_word", category)
        val entries = LocalMemoryStore.upsertCategoryEntry(emptyList(), payload, category, 123456L)
        assertEquals("мозг", LocalMemoryStore.codeWordForLookup(entries))
        assertTrue(LocalMemoryStore.isCodeWordLookupQuestion("Кодовое слово"))
        val directReply = requireNotNull(LocalMemoryStore.codeWordLookupResponseForEntries(entries, "Кодовое слово"))
        assertEquals("Кодовое слово — мозг.", directReply)
        assertFalse(directReply.contains("**"))
        assertFalse(directReply.contains("Пояснение", ignoreCase = true))
        assertEquals("Кодовое слово — мозг.", LocalMemoryStore.codeWordLookupResponseForEntries(entries, "Назови кодовое слово"))
        assertEquals(null, LocalMemoryStore.codeWordLookupResponseForEntries(entries, "Что означает кодовое слово?"))
        assertEquals(null, LocalMemoryStore.codeWordLookupResponseForEntries(entries, command))
    }

    @Test fun codeWordLookupUsesNewestSavedValueAndDoesNotInventMissingValue() {
        val entries = listOf(
            LocalMemoryStore.Entry("old", "Кодовое слово — МАЯК.", "code_word", 1L, 1L),
            LocalMemoryStore.Entry("new", "кодовое слово мозг", "code_word", 2L, 2L)
        )
        assertEquals("мозг", LocalMemoryStore.codeWordForLookup(entries))
        assertEquals("Кодовое слово в личной памяти не найдено.",
            LocalMemoryStore.codeWordLookupResponseForEntries(emptyList(), "Кодовое слово"))
    }

    @Test fun savedMemoryPromptBlockKeepsShortLookupAndRetrievedFactTogether() {
        val prompt = appendRetrievedMemory(
            "[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]\nКодовое слово",
            "[ЛИЧНАЯ ПАМЯТЬ]\n- кодовое слово мозг"
        )
        assertTrue(prompt.contains("кодовое слово мозг"))
        assertTrue(prompt.endsWith("Кодовое слово"))
        assertTrue(containsCodeWordMemory("- кодовое слово мозг"))
        assertTrue(LocalMemoryStore.isCodeWordLookupQuestion("Кодовое слово"))
        assertFalse(LocalMemoryStore.isCodeWordLookupQuestion("Что означает кодовое слово?"))
    }


    @Test fun encryptedContentRevisionChangesOnlyWhenStoredBytesChange() {
        val original = "IVM1\u0001\u0002".toByteArray(Charsets.UTF_8)
        val sameContent = original.copyOf()
        val changedContent = original.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }

        assertEquals(
            LocalMemoryStore.memoryContentRevision(original),
            LocalMemoryStore.memoryContentRevision(sameContent)
        )
        assertNotEquals(
            LocalMemoryStore.memoryContentRevision(original),
            LocalMemoryStore.memoryContentRevision(changedContent)
        )
    }

    @Test fun questionSpecificRetrievalIsIsolatedFromStableSnapshot() {
        val entries = buildList {
            add(LocalMemoryStore.Entry("name", "Пользователя зовут Сергей.", "user_name", 100L, 100L))
            add(LocalMemoryStore.Entry("old-bike", "Велосипед пользователя хранится в гараже.", "", 1L, 1L))
            for (index in 1..10) {
                add(LocalMemoryStore.Entry(
                    "unrelated-$index",
                    "Несвязанная заметка номер $index о погоде.",
                    "",
                    100L + index,
                    100L + index
                ))
            }
        }

        val contexts = LocalMemoryStore.buildRequestContextsForEntries(entries, "Где хранится мой велосипед?")

        assertTrue(contexts.stableContext.contains("Пользователя зовут Сергей."))
        assertFalse(contexts.stableContext.contains("Велосипед пользователя хранится в гараже."))
        assertTrue(contexts.retrievedContext.contains("Велосипед пользователя хранится в гараже."))
        assertFalse(contexts.retrievedContext.contains("Несвязанная заметка"))
    }

    @Test fun replacementAndDeletionCannotResurfaceOldFactInEitherContext() {
        val original = listOf(
            LocalMemoryStore.Entry("pet", "Питомца пользователя зовут Рекс.", "pet", 1L, 1L),
            LocalMemoryStore.Entry("bike", "Велосипед хранится в гараже.", "", 2L, 2L)
        )
        val replaced = LocalMemoryStore.upsertCategoryEntry(
            original,
            "Питомца пользователя зовут Бим.",
            "pet",
            3L
        )
        val afterReplacement = LocalMemoryStore.buildRequestContextsForEntries(replaced, "Как зовут мою собаку?")
        assertTrue(afterReplacement.stableContext.contains("Бим"))
        assertFalse(afterReplacement.stableContext.contains("Рекс"))

        val (remaining, removed) = LocalMemoryStore.deleteMatchingEntries(replaced, "собаку")
        assertTrue(removed > 0)
        val afterDeletion = LocalMemoryStore.buildRequestContextsForEntries(remaining, "Как зовут мою собаку?")
        assertFalse(afterDeletion.stableContext.contains("Бим"))
        assertFalse(afterDeletion.retrievedContext.contains("Бим"))
    }

}
