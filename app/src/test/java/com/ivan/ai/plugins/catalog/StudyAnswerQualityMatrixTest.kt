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
                    // All 20 IDs are tested in both grade contexts; inapplicable
                    // combinations are contract-only and must remain absent from the selector.
                    val prompt = StudyAssistantQa.prompt(grade, subject.title, mode, question)!!
                    assertTrue(context, prompt.contains("Класс: $grade"))
                    assertTrue(context, prompt.contains(subject.title))
                    assertTrue(context, prompt.contains(question))
                    assertTrue(context, prompt.contains("строго по программе $grade класса"))
                    assertTrue(context, prompt.contains("без Markdown и LaTeX"))
                    assertTrue(context, prompt.contains("3 · 4"))
                    if (mode == StudyAssistantQa.STEPS) {
                        assertTrue(context, prompt.contains("Ответ"))
                        assertTrue(context, prompt.contains("Проверка"))
                    }
                    if (mode == StudyAssistantQa.TEST) {
                        assertTrue(context, prompt.contains("пяти заданий"))
                        assertFalse(context, prompt.contains("Выполни шаг «Проверка»"))
                    }
                    if (grade == 8) assertTrue(context, prompt.contains("не упоминай комплексные числа"))

                    val raw = "**Пример:** \$\$3 \\cdot 4 = 12\$\$; \\frac{a}{b}; \\sqrt{9}; 2 \\times 3; 2 * 4.\nОтвет: 12.\nПроверка: 12 = 12."
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\$", "\\frac", "\\sqrt", "\\cdot", "\\times", "*")) {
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
}
}${'
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\$", "\\\\frac", "\\\\sqrt", "\\\\cdot", "\\\\times", "*")) {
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

    @Test fun quadraticExamplesAndNoComplexNumbers() {
        val prompt = StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(prompt.contains("действительных корней нет"))
        assertTrue(prompt.contains("не упоминай комплексные числа"))
        assertTrue(prompt.contains("Не останавливайся на D"))
        assertTrue(prompt.contains("Проверка"))
        assertFalse(prompt.contains("корней есть"))
        val text = StudyAnswerNormalizer.normalize("D = 1. x₁ = 2; x₂ = 3. Ответ: 2 и 3. Проверка: 2² − 5 · 2 + 6 = 0; 3² − 5 · 3 + 6 = 0.")
        assertTrue(text.contains("x₁ = 2"))
        assertTrue(text.contains("x₂ = 3"))
        assertTrue(text.contains("Проверка"))
    }
}
}3 \cdot 4 = 12${'
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\$", "\\\\frac", "\\\\sqrt", "\\\\cdot", "\\\\times", "*")) {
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

    @Test fun quadraticExamplesAndNoComplexNumbers() {
        val prompt = StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(prompt.contains("действительных корней нет"))
        assertTrue(prompt.contains("не упоминай комплексные числа"))
        assertTrue(prompt.contains("Не останавливайся на D"))
        assertTrue(prompt.contains("Проверка"))
        assertFalse(prompt.contains("корней есть"))
        val text = StudyAnswerNormalizer.normalize("D = 1. x₁ = 2; x₂ = 3. Ответ: 2 и 3. Проверка: 2² − 5 · 2 + 6 = 0; 3² − 5 · 3 + 6 = 0.")
        assertTrue(text.contains("x₁ = 2"))
        assertTrue(text.contains("x₂ = 3"))
        assertTrue(text.contains("Проверка"))
    }
}
}${'
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\$", "\\\\frac", "\\\\sqrt", "\\\\cdot", "\\\\times", "*")) {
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

    @Test fun quadraticExamplesAndNoComplexNumbers() {
        val prompt = StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(prompt.contains("действительных корней нет"))
        assertTrue(prompt.contains("не упоминай комплексные числа"))
        assertTrue(prompt.contains("Не останавливайся на D"))
        assertTrue(prompt.contains("Проверка"))
        assertFalse(prompt.contains("корней есть"))
        val text = StudyAnswerNormalizer.normalize("D = 1. x₁ = 2; x₂ = 3. Ответ: 2 и 3. Проверка: 2² − 5 · 2 + 6 = 0; 3² − 5 · 3 + 6 = 0.")
        assertTrue(text.contains("x₁ = 2"))
        assertTrue(text.contains("x₂ = 3"))
        assertTrue(text.contains("Проверка"))
    }
}
}; \frac{a}{b}; \sqrt{9}; 2 \times 3; 2 * 4.
Ответ: 12.
Проверка: 12 = 12."""
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\\$", "\\\\frac", "\\\\sqrt", "\\\\cdot", "\\\\times", "*")) {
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

    @Test fun quadraticExamplesAndNoComplexNumbers() {
        val prompt = StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(prompt.contains("действительных корней нет"))
        assertTrue(prompt.contains("не упоминай комплексные числа"))
        assertTrue(prompt.contains("Не останавливайся на D"))
        assertTrue(prompt.contains("Проверка"))
        assertFalse(prompt.contains("корней есть"))
        val text = StudyAnswerNormalizer.normalize("D = 1. x₁ = 2; x₂ = 3. Ответ: 2 и 3. Проверка: 2² − 5 · 2 + 6 = 0; 3² − 5 · 3 + 6 = 0.")
        assertTrue(text.contains("x₁ = 2"))
        assertTrue(text.contains("x₂ = 3"))
        assertTrue(text.contains("Проверка"))
    }
}
