package com.ivan.ai.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentTopicRouterTest {
    @Test
    fun explicitMemoryCommandSwitchesAwayFromDocument() {
        assertTrue(AttachmentTopicRouter.isClearlyNewTopic("Запомни имя собаки: Барс"))
    }

    @Test
    fun savedPetQuestionSwitchesAwayFromDocument() {
        assertTrue(AttachmentTopicRouter.isClearlyNewTopic("Как зовут мою собаку?"))
    }

    @Test
    fun independentWeatherQuestionSwitchesAwayFromDocument() {
        assertTrue(AttachmentTopicRouter.isClearlyNewTopic("Какая сегодня погода?"))
    }

    @Test
    fun explicitDocumentQuestionKeepsDocumentContext() {
        assertFalse(AttachmentTopicRouter.isClearlyNewTopic("Что написано во втором пункте документа?"))
    }

    @Test
    fun followUpAboutLastSectionKeepsDocumentContext() {
        assertFalse(AttachmentTopicRouter.isClearlyNewTopic("Расскажи подробнее о последнем разделе"))
    }

    @Test
    fun ambiguousShortFollowUpKeepsDocumentContext() {
        assertFalse(AttachmentTopicRouter.isClearlyNewTopic("А что насчёт этого?"))
    }

    @Test
    fun petMentionInsideDocumentQuestionKeepsDocumentContext() {
        assertFalse(AttachmentTopicRouter.isClearlyNewTopic("Как зовут собаку, указанную в документе?"))
    }
}
