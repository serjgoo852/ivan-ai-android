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
    // Realistic prompts, one per grade and subject; each is exercised in all three modes.
    private val topics = mapOf(
        "russian" to ("Определи вид односоставного предложения: «Смеркается»." to "Расставь знаки: «Я знаю что поезд опоздал». Определи вид придаточного."),
        "algebra" to ("Реши x² − 5x + 6 = 0 и проверь корни." to "Найди вершину параболы y = x² − 4x + 3."),
        "literature" to ("Что такое эпитет? Приведи свой пример." to "Чем конфликт произведения отличается от его композиции?"),
        "geometry" to ("У подобных треугольников коэффициент подобия 2. Во сколько раз отличаются площади?" to "Катеты прямоугольного треугольника 6 и 8 см. Найди гипотенузу."),
        "probability-statistics" to ("Монету бросили 20 раз, орёл выпал 8 раз. Найди относительную частоту." to "Какова вероятность выпадения чётного числа на честном кубике?"),
        "history" to ("В каком году отменили крепостное право в России и кто это сделал?" to "Назови две причины отмены крепостного права в России в 1861 году."),
        "social-studies" to ("Семья получила 50 000 рублей и потратила 42 000. Сколько осталось?" to "Чем право отличается от обязанности? Приведи по одному примеру."),
        "physics" to ("Сколько теплоты нужно для нагрева 1 кг воды на 10 °C? c = 4200 Дж/(кг·°C)." to "Тело массой 2 кг движется с ускорением 3 м/с². Найди равнодействующую сил."),
        "chemistry" to ("Расставь коэффициенты: H₂ + O₂ → H₂O." to "Определи класс веществ NaOH и H₂SO₄."),
        "biology" to ("Назови путь воздуха от носовой полости до альвеол." to "У гетерозиготных родителей Aa × Aa. Какова вероятность генотипа aa?"),
        "geography" to ("Какая природная зона России расположена севернее тайги?" to "Почему население России распределено неравномерно? Назови две причины."),
        "informatics" to ("Переведи двоичное число 1011 в десятичную систему." to "Что выведет алгоритм: s = 0; для i от 1 до 4: s = s + i; вывести s?"),
        "english" to ("Поставь в Past Simple: She (go) to school yesterday." to "Поставь в Present Perfect: I (finish) my homework already."),
        "obzr" to ("Какой единый номер экстренных служб в России?" to "Что делать при обнаружении дыма в здании? Назови безопасные первые действия.")
    )

    private fun manifest(): PluginPackage {
        val path = "plugins/packages/ivan-study-assistant-8-9.json"
        val file = listOf(File("../$path"), File(path)).first { it.isFile }
        return PluginPackage.parse(file.readText(Charsets.UTF_8))
    }

    @Test fun allSubjectsGradesAndModes() {
        val all = manifest().studySubjects
        val modes = listOf(StudyAssistantQa.SIMPLE, StudyAssistantQa.STEPS, StudyAssistantQa.TEST)
        var cases = 0
        for (grade in listOf(8, 9)) {
            val subjects = StudyAssistantQa.subjectsFor(all, grade)
            assertEquals(14, subjects.size)
            val covered = mutableSetOf<String>()
            for (subject in subjects) {
                val key = subject.id.substringBefore("-8").substringBefore("-7").substringBefore("-9")
                val topic = topics[key] ?: error("No fixture for " + subject.id)
                covered.add(key)
                val question = if (grade == 8) topic.first else topic.second
                for (mode in modes) {
                    val context = "$grade / $key / $mode"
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
                    if (mode == StudyAssistantQa.TEST) assertTrue(context, prompt.contains("пяти заданий"))
                    if (grade == 8) assertTrue(context, prompt.contains("не упоминай комплексные числа"))

                    // Synthetic model output: exercise normalization and all shared payloads.
                    val raw = "**Пример:** \$\$3 \\cdot 4 = 12\$\$; \\frac{a}{b}; \\sqrt{9}; 2 \\times 3; 2 * 4.\nОтвет: 12.\nПроверка: 12 = 12."
                    val normalized = StudyAnswerNormalizer.normalize(raw)
                    val exchange = StudyAssistantQa.Exchange(grade, subject.title, mode, question, normalized)
                    val json = JSONObject(exchange.json())
                    assertEquals(context, normalized, json.getString("answer"))
                    assertEquals(context, normalized, StudyAnswerNormalizer.normalize(normalized))
                    for (payload in listOf(normalized, exchange.text(), json.getString("answer"))) {
                        for (bad in listOf("\$", "\\frac", "\\sqrt", "\\cdot", "\\times", "*")) {
                            assertFalse("$context: $bad", payload.contains(bad))
                        }
                        assertTrue(context, payload.contains("3 · 4"))
                        assertTrue(context, payload.contains("(a) / (b)"))
                        assertTrue(context, payload.contains("√(9)"))
                        assertTrue(context, payload.contains("2 · 3"))
                        assertTrue(context, payload.contains("2 · 4"))
                        assertTrue(context, payload.contains("Ответ"))
                        assertTrue(context, payload.contains("Проверка"))
                    }
                    cases++
                }
            }
            assertEquals(topics.keys, covered)
        }
        assertEquals(84, cases)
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
