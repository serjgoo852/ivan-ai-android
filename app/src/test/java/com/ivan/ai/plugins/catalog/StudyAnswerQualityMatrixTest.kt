package com.ivan.ai.plugins.catalog

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Deterministic contract tests, not inference tests. Each subject/grade/mode
 * exercises prompt construction and the shared answer payload pipeline.
 */
class StudyAnswerQualityMatrixTest {
    // Exact manifest IDs: all 20 package entries, each checked in both grade contexts.
    private val questionsById = mapOf(
        "russian-8" to ("Определи вид односоставного предложения: «Смеркается»." to "Определи вид односоставного предложения: «Смеркается»."),
        "russian-9" to ("Определи вид односоставного предложения: «Смеркается»." to "Расставь знаки: «Я знаю что поезд опоздал». Определи вид придаточного."),
        "literature-8-9" to ("Что такое эпитет? Приведи свой пример." to "Чем конфликт произведения отличается от его композиции?"),
        "algebra-8" to ("Реши x² − 5x + 6 = 0 и проверь корни." to "Реши x² − 5x + 6 = 0 и проверь корни."),
        "algebra-9" to ("Найди вершину параболы y = x² − 4x + 3." to "Найди вершину параболы y = x² − 4x + 3."),
        "geometry-7-9" to ("У подобных треугольников коэффициент подобия 2. Во сколько раз отличаются площади?" to "Катеты прямоугольного треугольника 6 и 8 см. Найди гипотенузу."),
        "probability-statistics-7-9" to ("Монету бросили 20 раз, орёл выпал 8 раз. Найди относительную частоту." to "Какова вероятность выпадения чётного числа на честном кубике?"),
        "history-8-9" to ("В каком году отменили крепостное право в России и кто это сделал?" to "Назови две причины отмены крепостного права в России в 1861 году."),
        "social-studies-8" to ("Семья получила 50 000 рублей и потратила 42 000. Сколько осталось?" to "Семья получила 50 000 рублей и потратила 42 000. Сколько осталось?"),
        "social-studies-9" to ("Чем право отличается от обязанности? Приведи по одному примеру." to "Чем право отличается от обязанности? Приведи по одному примеру."),
        "physics-8" to ("Сколько теплоты нужно для нагрева 1 кг воды на 10 °C? c = 4200 Дж/(кг·°C)." to "Сколько теплоты нужно для нагрева 1 кг воды на 10 °C? c = 4200 Дж/(кг·°C)."),
        "physics-9" to ("Тело массой 2 кг движется с ускорением 3 м/с². Найди равнодействующую сил." to "Тело массой 2 кг движется с ускорением 3 м/с². Найди равнодействующую сил."),
        "chemistry-8-9" to ("Расставь коэффициенты: H₂ + O₂ → H₂O." to "Определи класс веществ NaOH и H₂SO₄."),
        "biology-8-9" to ("Назови путь воздуха от носовой полости до альвеол." to "У гетерозиготных родителей Aa × Aa. Какова вероятность генотипа aa?"),
        "geography-8" to ("Какая природная зона России расположена севернее тайги?" to "Какая природная зона России расположена севернее тайги?"),
        "geography-9" to ("Почему население России распределено неравномерно? Назови две причины." to "Почему население России распределено неравномерно? Назови две причины."),
        "informatics-8-9" to ("Переведи двоичное число 1011 в десятичную систему." to "Что выведет алгоритм: s = 0; для i от 1 до 4: s = s + i; вывести s?"),
        "english-8" to ("Поставь в Past Simple: She (go) to school yesterday." to "Поставь в Past Simple: She (go) to school yesterday."),
        "english-9" to ("Поставь в Present Perfect: I (finish) my homework already." to "Поставь в Present Perfect: I (finish) my homework already."),
        "obzr-8-9" to ("Какой единый номер экстренных служб в России?" to "Что делать при обнаружении дыма в здании? Назови безопасные первые действия.")
    )

    private fun manifest(): PluginPackage {
        val path = "plugins/packages/ivan-study-assistant-8-9.json"
        val file = listOf(File("../$path"), File(path)).first { it.isFile }
        return PluginPackage.parse(file.readText(Charsets.UTF_8))
    }

    @Test fun allTwentyManifestEntriesBothGradesAndThreeModes() {
        val all = manifest().studySubjects
        assertEquals(20, all.size)
        assertEquals(questionsById.keys, all.map { it.id }.toSet())
        val modes = listOf(StudyAssistantQa.SIMPLE, StudyAssistantQa.STEPS, StudyAssistantQa.TEST)
        var cases = 0
        for (grade in listOf(8, 9)) {
            val selectable = StudyAssistantQa.subjectsFor(all, grade)
            assertEquals(14, selectable.size)
            val selectableIds = selectable.map { it.id }.toSet()
            for (subject in all) {
                val applicable = subject.grades.isEmpty() || grade in subject.grades
                assertEquals("grade applicability: ${subject.id}/$grade", applicable, subject.id in selectableIds)
                val questionPair = questionsById[subject.id] ?: error("No fixture for ${subject.id}")
                val question = if (grade == 8) questionPair.first else questionPair.second
                for (mode in modes) {
                    val context = "$grade / ${subject.id} / $mode"
                    val prompt = StudyAssistantQa.prompt(grade, subject.title, mode, question)!!
                    assertTrue(context, prompt.contains("Класс: $grade"))
                    assertTrue(context, prompt.contains(subject.title))
                    assertTrue(context, prompt.contains(question))
                    assertTrue(context, prompt.contains("строго по программе $grade класса"))
                    assertTrue(context, prompt.contains("без Markdown и LaTeX"))
                    assertTrue(context, prompt.contains("3 × 4"))
                    if (mode == StudyAssistantQa.STEPS) {
                        assertTrue(context, prompt.contains("Ответ"))
                        assertTrue(context, prompt.contains("Проверка"))
                    }
                    if (mode == StudyAssistantQa.TEST) {
                        assertTrue(context, prompt.contains("пяти заданий"))
                        assertFalse(context, prompt.contains("Выполни шаг «Проверка»"))
                    }
                    if (grade == 8 && mode == StudyAssistantQa.STEPS) assertTrue(context, prompt.contains("не упоминай комплексные числа"))

                    val raw = "**Пример:** \$\$3 \\cdot 4 = 12\$\$; \\frac{a}{b}; \\sqrt{9}; 2 \\times 3; 2 * 4.\nОтвет: 12.\nПроверка: 12 = 12."
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\\$", "\\frac", "\\sqrt", "\\cdot", "\\times", "*")) {
                            assertFalse("$context: $bad", payload.contains(bad))
                        }
                        assertTrue(context, payload.contains("3 · 4"))
                        assertTrue(context, payload.contains("(a) / (b)"))
                        assertTrue(context, payload.contains("√(9)"))
                        assertTrue(context, payload.contains("2 · 3"))
                        assertTrue(context, payload.contains("2 · 4"))
                    }
                    cases++
                }
            }
        }
        assertEquals(120, cases)
    }


    @Test fun allModesNeverReturnAnEmptyCardAndQuadraticStepsAreComplete() {
        val question = "x² - 5x + 6 = 0"
        val simple = StudyAssistantQa.formatAnswer(StudyAssistantQa.SIMPLE, "Объяснение:", question)
        assertTrue(simple.contains("Объяснение"))
        assertTrue(simple.contains("Итог: x₁ = 3, x₂ = 2"))
        val steps = StudyAssistantQa.formatAnswer(StudyAssistantQa.STEPS, "Пошаговый разбор:", question)
        assertTrue(steps.contains("x₁ = 3"))
        assertTrue(steps.contains("x₂ = 2"))
        assertTrue(steps.contains("Ответ:"))
        assertTrue(steps.contains("Проверка:"))
        assertTrue(steps.contains("3² − 5 · 3 + 6 = 9 − 15 + 6 = 0"))
        assertTrue(steps.contains("2² − 5 · 2 + 6 = 4 − 10 + 6 = 0"))
        val test = StudyAssistantQa.formatAnswer(StudyAssistantQa.TEST, "Мини-тест:", "Квадратные уравнения", "Алгебра")
        assertTrue(test.contains("?"))
        assertTrue(test.contains("А)"))
    }

    @Test fun quadraticExamplesAndNoComplexNumbers() {
        val prompt = StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(prompt.contains("действительных корней нет"))
        assertTrue(prompt.contains("не упоминай комплексные числа"))
        assertTrue(prompt.contains("Не останавливайся на D"))
        assertTrue(prompt.contains("Проверка"))
        assertTrue(prompt.contains("Не пиши «корней есть»."))
        val text = StudyAnswerNormalizer.normalize("D = 1. x₁ = 2; x₂ = 3. Ответ: 2 и 3. Проверка: 2² − 5 · 2 + 6 = 0; 3² − 5 · 3 + 6 = 0.")
        assertTrue(text.contains("x₁ = 2"))
        assertTrue(text.contains("x₂ = 3"))
        assertTrue(text.contains("Проверка"))
    }

    @Test fun subjectFallbacksAndFormulaSanitizer() {
        val all = manifest().studySubjects
        for (subject in all) {
            val question = questionsById.getValue(subject.id).first
            val prompt = StudyAssistantQa.prompt(8, subject.title, StudyAssistantQa.TEST, question)!!
            assertTrue(subject.id, prompt.contains("конкретный вопрос"))
            val result = StudyAssistantQa.formatAnswer(StudyAssistantQa.TEST, "Мини-тест:", question, subject.title)
            assertTrue(subject.id, result.contains("?"))
            for (choice in listOf("А)", "Б)", "В)")) assertTrue(subject.id, result.contains(choice))
            assertFalse(subject.id, result.contains("по теме «"))
            assertFalse(subject.id, result.contains("Ответ:"))
        }
        val raw = "\\(\\frac{1}{2} \\cdot \\sqrt{9} \\times 2\\)\n**Итог:** 3 * 2"
        val clean = StudyAnswerNormalizer.normalize(raw)
        assertTrue(clean.contains("(1) / (2) · √(9) · 2"))
        assertTrue(clean.contains("Итог: 3 · 2"))
        assertFalse(clean.contains("\\"))
        assertEquals(clean, StudyAnswerNormalizer.normalize(clean))
    }


    @Test fun descriptiveSimpleAnswersAcrossAllSelectableLines() {
        val all = manifest().studySubjects
        val samples = listOf(
            "Почему началась Первая мировая война?" to
                "Причинами стали соперничество держав и система союзов. Поводом стало убийство Франца Фердинанда.",
            "Чем растительная клетка отличается от животной?" to
                "У растительной клетки есть клеточная стенка и хлоропласты. У животной клетки их нет.",
            "Объясни простыми словами, как происходит фотосинтез." to
                "Растение использует свет, воду и углекислый газ для образования сахаров. При этом выделяется кислород."
        )
        var count = 0
        for (grade in listOf(8, 9)) {
            for (subject in StudyAssistantQa.subjectsFor(all, grade)) {
                val question = if (subject.id == "history-8-9") samples[0].first
                    else if (subject.id == "biology-8-9") samples[1].first
                    else "Объясни простыми словами основное понятие по предмету «${subject.title}»."
                val answer = if (subject.id == "history-8-9") samples[0].second
                    else if (subject.id == "biology-8-9") samples[1].second
                    else "Это содержательное объяснение рассматриваемого понятия. Оно помогает понять его смысл."
                val context = "$grade / ${subject.id}"
                val prompt = StudyAssistantQa.prompt(grade, subject.title, StudyAssistantQa.SIMPLE, question)!!
                assertTrue(context, prompt.contains("кратким выводом"))
                val formatted = StudyAssistantQa.formatAnswer(StudyAssistantQa.SIMPLE, answer, question, subject.title)
                assertTrue(context, formatted.contains(answer))
                assertFalse(context, formatted.contains("не удалось"))
                assertFalse(context, formatted.contains("Итог:"))
                count++
            }
        }
        assertEquals(28, count)
        for ((question, answer) in samples) {
            val result = StudyAssistantQa.formatAnswer(StudyAssistantQa.SIMPLE, answer, question, "Биология")
            assertTrue(result.contains(answer))
            assertFalse(result.contains("не удалось"))
        }
    }

    @Test fun simpleRejectsStrayDotsAndEchoButAcceptsAlgebraAndTheory() {
        val questions = listOf(
            "Почему началась Первая мировая война?",
            "Чем растительная клетка отличается от животной?",
            "Объясни простыми словами, как происходит фотосинтез.",
            "Что такое дискриминант квадратного уравнения?",
            "Как понять, сколько корней у квадратного уравнения?",
            "Выбери верное утверждение о квадратных уравнениях и объясни почему."
        )
        for (q in questions) {
            assertFalse(StudyAssistantQa.simpleAnswerUsable(" · ", q))
            assertFalse(StudyAssistantQa.simpleAnswerUsable(q, q))
            assertFalse(StudyAssistantQa.simpleAnswerUsable("Объяснение:", q))
            val answer = "Дискриминант помогает определить число действительных корней. Его знак показывает, сколько их."
            assertTrue(StudyAssistantQa.simpleAnswerUsable(answer, q))
            assertTrue(StudyAssistantQa.formatAnswer(StudyAssistantQa.SIMPLE, answer, q).contains(answer))
            assertFalse(StudyAssistantQa.simpleRetryPrompt(8, "Алгебра", q).contains("·"))
        }
        assertFalse(StudyAssistantQa.hasContent(" · \n · "))
        assertTrue(StudyAssistantQa.hasContent("3 · 4"))
        assertTrue(StudyAssistantQa.simpleAnswerUsable("D = 1, корни 2 и 3.", "Реши уравнение"))
    }
}
