package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineQueryRulesTest {
    @Test fun recognizesTomorrowInRussianRequests() {
        assertTrue(OnlineQueryRules.isTomorrowRequest("Погода на завтра во Владивостоке"))
        assertFalse(OnlineQueryRules.isTomorrowRequest("Погода сейчас во Владивостоке"))
    }

    @Test fun selectsOnlyTheExactForecastDate() {
        val dates = listOf("2026-12-12", "2026-12-13")
        assertEquals(1, OnlineQueryRules.findForecastIndex(dates, "2026-12-13"))
        assertNull(OnlineQueryRules.findForecastIndex(dates, "2026-12-14"))
    }

    @Test fun calculatesTomorrowDateWithoutUsingArrayPositionAsDate() {
        assertEquals("2026-12-13", OnlineQueryRules.nextForecastDate("2026-12-12", true))
        assertEquals("2026-12-12", OnlineQueryRules.nextForecastDate("2026-12-12", false))
        assertNull(OnlineQueryRules.nextForecastDate("not-a-date", true))
    }

    @Test fun recognizesBareFsspLinkAndGovernmentDomains() {
        assertTrue(OnlineQueryRules.isLinkRequest("Ссылку фссп"))
        assertEquals("[ФССП России](https://fssp.gov.ru/)", OnlineQueryRules.officialSiteLink("Ссылку фссп"))
        assertEquals("[ФССП России](https://fssp.gov.ru/)", OnlineQueryRules.officialSiteLink("Ссылку Федеральная служба судебных приставов"))
        assertNull(OnlineQueryRules.officialSiteLink("Ссылку федеральная служба по строительному надзору"))
        assertEquals("[Госуслуги](https://gosuslugi.ru/)", OnlineQueryRules.officialSiteLink("Ссылку на Госуслуги"))
        assertEquals("[ФНС России](https://nalog.gov.ru/)", OnlineQueryRules.officialSiteLink("Ссылку ФНС"))
        assertEquals("[Социальный фонд России](https://sfr.gov.ru/)", OnlineQueryRules.officialSiteLink("Ссылку СФР"))
    }

    @Test fun classifiesShortPlaceBasedServiceQueriesAsContactSearches() {
        assertTrue(OnlineQueryRules.isContactRequest("цирк в Хабаровском крае"))
        assertTrue(OnlineQueryRules.isContactRequest("цирк в хабаровском крае"))
        assertTrue(OnlineQueryRules.isContactRequest("скорая помощь в Находке"))
        assertTrue(OnlineQueryRules.isContactRequest("скорая медицинская помощь в находке"))
        assertTrue(OnlineQueryRules.isContactRequest("телефон скорой помощи в Находке"))
        assertFalse(OnlineQueryRules.isContactRequest("погода в Находке"))
        assertEquals("Хабаровский край, Россия", OnlineQueryRules.contactPlace("цирк в Хабаровском крае"))
        assertEquals("Хабаровский край, Россия", OnlineQueryRules.contactPlace("цирк в хабаровском крае"))
        assertEquals("Находка, Приморский край, Россия", OnlineQueryRules.contactPlace("скорая помощь в Находке"))
        assertTrue(OnlineQueryRules.officialLocalContactContext("скорая помощь в Находке")!!.contains("103"))
        assertTrue(OnlineQueryRules.officialLocalContactContext("скорая помощь в Находке")!!.contains("mchs.gov.ru"))
        assertTrue(OnlineQueryRules.officialLocalContactContext("цирк в Хабаровском крае")!!.contains("+7 (962) 223-88-83"))
    }

    @Test fun recognizesOrganizationPhoneSearchWithoutPlace() {
        assertTrue(OnlineQueryRules.isContactRequest("Найди в интернете номер телефона фссп"))
        assertTrue(OnlineQueryRules.isContactRequest("Телефон ФССП"))
        assertTrue(OnlineQueryRules.isContactRequest("Найди номер телефона Сбербанка"))
        assertTrue(OnlineQueryRules.isContactRequest("Нужен номер телефона школы № 12"))
        assertTrue(OnlineQueryRules.isContactRequest("Телефон налоговой инспекции"))
        assertFalse(OnlineQueryRules.isContactRequest("Что такое ФССП?"))
        assertFalse(OnlineQueryRules.isContactRequest("Как узнать свой номер телефона?"))
        assertFalse(OnlineQueryRules.isContactRequest("Найди номер телефона"))
    }

    @Test fun normalizesContactSearchForAnyNamedOrganization() {
        assertEquals(
            "ФССП",
            OnlineQueryRules.contactSearchSubject("Найди в интернете номер телефона ФССП")
        )
        assertEquals(
            "Сбербанка",
            OnlineQueryRules.contactSearchSubject("Нужен номер телефона Сбербанка")
        )
        assertEquals(
            "поликлиники в Находке",
            OnlineQueryRules.contactSearchSubject("Телефон поликлиники в Находке")
        )
    }

    @Test fun recognizesLinkRequestsForVkAndOdnoklassniki() {
        assertTrue(OnlineQueryRules.isLinkRequest("Дай ссылку на ВКонтакте"))
        assertTrue(OnlineQueryRules.isLinkRequest("Дай ссылку на Одноклассники"))
        assertTrue(OnlineQueryRules.isLinkRequest("Ссылку на официальный сайт"))
        assertFalse(OnlineQueryRules.isLinkRequest("Расскажи о ВКонтакте"))
    }

    @Test fun createsSearchQueryForOfficialSite() {
        assertEquals("ВКонтакте официальный сайт", OnlineQueryRules.linkSearchQuery("Дай ссылку на ВКонтакте"))
        assertEquals("Одноклассники официальный сайт", OnlineQueryRules.linkSearchQuery("Дай ссылку на Одноклассники"))
    }

    @Test fun formatsMarkdownLinksAndEscapesTitleDelimiters() {
        assertEquals(
            "[VK \\[официальный\\]](https://vk.com/)",
            OnlineQueryRules.formatMarkdownLink("VK [официальный]", "https://vk.com/")
        )
        assertNull(OnlineQueryRules.formatMarkdownLink("bad", "javascript:alert(1)"))
        assertNull(OnlineQueryRules.formatMarkdownLink("bad", "https:///missing-host"))
    }

    @Test fun resolvesOzonAndFsspLinksWithoutGenericSearchTargets() {
        assertEquals("[Ozon](https://ozon.ru/)", OnlineQueryRules.officialSiteLink("Найди ссылку на Ozon"))
        assertEquals("[ФССП России](https://fssp.gov.ru/)", OnlineQueryRules.officialSiteLink("Найди ссылку на ФССП"))
        assertEquals("", OnlineQueryRules.linkSearchQuery("Найди ссылку"))
        assertEquals("", OnlineQueryRules.linkSearchQuery("Дай ссылку"))
        assertEquals("Ozon официальный сайт", OnlineQueryRules.linkSearchQuery("Найди ссылку на Ozon"))
        assertEquals("ФССП официальный сайт", OnlineQueryRules.linkSearchQuery("Ссылку ФССП"))
    }

    @Test fun recognizesCurrentDateQuestionsInRussianAndEnglish() {
        assertTrue(OnlineQueryRules.isCurrentDateRequest("Какой сегодня день. Месяц. Год"))
        assertTrue(OnlineQueryRules.isCurrentDateRequest("Какая сегодня дата?"))
        assertTrue(OnlineQueryRules.isCurrentDateRequest("Какое сегодня число?"))
        assertTrue(OnlineQueryRules.isCurrentDateRequest("What is today's date?"))
        assertTrue(OnlineQueryRules.isCurrentDateRequest("What day is it today?"))
        assertFalse(OnlineQueryRules.isCurrentDateRequest("Какая дата была вчера?"))
    }


    @Test fun recognizesExplicitImageSearchRequestsAndEncodesTheTopic() {
        val cases = mapOf(
            "Нужна фото тигр бенгальский" to "тигр бенгальский",
            "Покажи картинку бенгальского тигра" to "бенгальского тигра",
            "Покажи картинку с тигром" to "тигром",
            "Найди изображения амурского тигра" to "амурского тигра",
            "Нужна фотография снежного барса" to "снежного барса",
            "Фото тигра" to "тигра"
        )
        cases.forEach { (prompt, topic) ->
            val url = OnlineQueryRules.imageSearchLink(prompt)
            assertTrue("No image URL for: $prompt", url != null)
            assertTrue(url!!.startsWith("https://yandex.ru/images/search?text="))
            assertTrue(url.contains(java.net.URLEncoder.encode(topic, "UTF-8")))
        }
    }

    @Test fun rejectsTheoryDescriptionsAndAttachmentRequests() {
        listOf(
            "Что такое фотография?",
            "Как работает обработка изображений?",
            "Опиши эту фотографию",
            "Опиши эту фотографию тигра",
            "Как найти фото тигра?",
            "Фото что такое"
        ).forEach { prompt ->
            assertNull("Unexpected image search for: $prompt", OnlineQueryRules.imageSearchLink(prompt))
        }
        assertNull(OnlineQueryRules.imageSearchLink("Покажи фото тигра", hasAttachment = true))
    }

    @Test fun disabledOnlineSearchDoesNotCreateAnImageSearchContext() {
        val context = OnlineContextProvider.enrichPrompt(
            userPrompt = "Покажи фото тигра",
            onlineSearchEnabled = false
        )
        assertFalse(context.contains("yandex.ru/images/search"))
        assertTrue(context.contains("Онлайн-поиск выключен"))
    }

    @Test fun recognizesCurrentOfficeQuestionsAsFreshFacts() {
        assertTrue(OnlineQueryRules.isCurrentOfficeRequest("Кто президент США?"))
        assertTrue(OnlineQueryRules.isCurrentOfficeRequest("Кто сейчас президент США?"))
        assertTrue(OnlineQueryRules.isCurrentOfficeRequest("Кто премьер-министр Канады?"))
        assertTrue(OnlineQueryRules.isCurrentOfficeRequest("Who is the president of the United States?"))
        assertFalse(OnlineQueryRules.isCurrentOfficeRequest("Кто был президентом США в 2000 году?"))
    }
}
