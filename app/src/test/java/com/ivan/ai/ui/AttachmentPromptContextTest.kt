package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentPromptContextTest {
    @Test
    fun questionIncludesTextFileContentsAndQuestionAtTheEnd() {
        val attachment = AttachmentPromptContext.text("notes.txt", "важная строка")
        val prompt = AttachmentPromptContext.combine("Что в файле?", listOf(attachment))

        assertTrue(prompt.contains("Что в файле?"))
        assertTrue(prompt.contains("notes.txt"))
        assertTrue(prompt.contains("важная строка"))
        assertTrue(prompt.indexOf("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]") > prompt.indexOf("важная строка"))
    }

    @Test
    fun imageContextStatesPixelsArePassedToModel() {
        val prompt = AttachmentPromptContext.combine(
            "Что изображено?",
            listOf(AttachmentPromptContext.image("photo.jpg"))
        )

        assertTrue(prompt.contains("photo.jpg"))
        assertTrue(prompt.contains("Пиксели изображения передаются модели"))
        assertTrue(prompt.contains("Анализируй только то, что действительно видно"))
        assertTrue(!prompt.contains("пиксели изображения не переданы"))
    }

    @Test
    fun scannedPdfContextExplainsVisualPageProcessing() {
        val prompt = AttachmentPromptContext.combine(
            "Прочитай документ",
            listOf(AttachmentPromptContext.scannedPdf("scan.pdf", 12))
        )
        assertTrue(prompt.contains("scan.pdf"))
        assertTrue(prompt.contains("12 стр."))
        assertTrue(prompt.contains("Для визуального чтения передаётся первая страница с пустым или повреждённым текстовым слоем"))
    }

    @Test
    fun relevantPassageIsRankedNearQuestion() {
        val attachment = AttachmentPromptContext.text(
            "report.txt",
            "Общий раздел о погоде и климате.\n\n" +
                "Отдельный раздел: номер договора 7845, срок оплаты 30 дней.\n\n" +
                "Заключение и общие сведения."
        )
        val prompt = AttachmentPromptContext.combine("Какой срок оплаты по договору?", listOf(attachment))
        val context = prompt.substringBefore("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]")
        assertTrue(context.indexOf("номер договора 7845") > context.indexOf("Общий раздел"))
    }

    @Test
    fun highRelevancePassageSurvivesLargeUnrelatedDocument() {
        val unrelated = (1..30).joinToString("\n\n") { index ->
            "Раздел $index: общие сведения и описание процесса. " + "лишний текст ".repeat(35)
        }
        val attachment = AttachmentPromptContext.text(
            "long-report.txt",
            unrelated + "\n\nИтоговая сумма к оплате составляет 9876 рублей."
        )
        val prompt = AttachmentPromptContext.combine("Какая сумма к оплате?", listOf(attachment))
        assertTrue(prompt.contains("9876 рублей"))
        assertTrue(prompt.indexOf("9876 рублей") < prompt.indexOf("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]"))
    }

    @Test
    fun longAttachmentContextDoesNotDropUserQuestion() {
        val longAttachment = AttachmentPromptContext.text("large.txt", "абзац ".repeat(5000))
        val prompt = AttachmentPromptContext.combine("Найди итоговую сумму", listOf(longAttachment))
        val context = prompt.substringAfter("[КОНТЕКСТ ПРИКРЕПЛЁННЫХ ФАЙЛОВ]").substringBefore("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]")
        assertTrue(context.length <= AttachmentPromptContext.MAX_ATTACHMENT_CONTEXT_CHARS + 1)
        assertTrue(prompt.endsWith("Найди итоговую сумму"))
    }

    @Test
    fun dateQuestionRanksDateBearingPassagesAheadOfUnrelatedText() {
        val unrelated = (1..24).joinToString("\n\n") { index ->
            "Раздел $index: советы по подготовке почвы, поливу и уходу за картофелем. " + "описание процесса ".repeat(18)
        }
        val attachment = AttachmentPromptContext.text(
            "Как_посадить_картофель_Дачный_агроном.pdf",
            unrelated + "\n\nПосадку рекомендуется проводить 17 мая 2024 года после прогревания почвы."
        )
        val prompt = AttachmentPromptContext.combine("Какая дата указана в документе?", listOf(attachment))
        val selected = prompt.substringBefore("[ВОПРОС ПОЛЬЗОВАТЕЛЯ]")
        assertTrue(selected.contains("17 мая 2024 года"))
        val whenPrompt = AttachmentPromptContext.combine("Когда?", listOf(attachment))
        assertTrue(whenPrompt.contains("17 мая 2024 года"))
    }

    @Test
    fun imageDateGuidanceDoesNotAllowCalendarDateSubstitution() {
        val guided = com.ivan.ai.llm.addImageResponseGuidance("Какая дата на фото?", hasImage = true)
        assertTrue(guided.contains("дату, которая действительно видна на изображении"))
        assertTrue(guided.contains("не подставляй сегодняшнюю календарную дату"))
    }

    @Test
    fun noAttachmentsPreservesOriginalPrompt() {
        assertEquals("обычный вопрос", AttachmentPromptContext.combine("обычный вопрос", emptyList()))
    }
}
