package com.ivan.ai.plugins.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.R
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.GemmaProvider
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.PluginPackage
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore
import org.json.JSONObject
import java.io.File

/** Dedicated UI for the data-only Study Assistant plugin. */
class StudyAssistantActivity : AppCompatActivity() {
    private var grade = 8
    private var mode = MODE_SIMPLE
    private var answer = ""
    private var lastQuestion = ""
    private var lastSubject = ""
    private lateinit var subjectPicker: Spinner
    private lateinit var questionInput: EditText
    private lateinit var answerView: TextView
    private lateinit var statusView: TextView
    private lateinit var generateButton: Button
    private lateinit var grade8Button: Button
    private lateinit var grade9Button: Button
    private lateinit var modeSimpleButton: Button
    private lateinit var modeStepsButton: Button
    private lateinit var modeTestButton: Button
    private val subjects by lazy {
        runCatching {
            val manifest = File(filesDir, "ivan_plugins/${PluginPackage.STUDY_ASSISTANT_PLUGIN_ID}.json")
            if (manifest.isFile) PluginPackage.parse(manifest.readText(Charsets.UTF_8)).studySubjects else emptyList()
        }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }
            ?: listOf(
                com.ivan.ai.plugins.catalog.StudySubject("math", "Математика / алгебра"),
                com.ivan.ai.plugins.catalog.StudySubject("geometry", "Геометрия"),
                com.ivan.ai.plugins.catalog.StudySubject("physics", "Физика"),
                com.ivan.ai.plugins.catalog.StudySubject("chemistry", "Химия"),
                com.ivan.ai.plugins.catalog.StudySubject("russian-literature", "Русский язык / литература"),
                com.ivan.ai.plugins.catalog.StudySubject("history-social-studies", "История / обществознание")
            )
    }
    private val txtExporter = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) exportTo(uri, json = false)
    }
    private val jsonExporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) exportTo(uri, json = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Учебный помощник 8–9"
        setContentView(buildScreen())
        updateGradeButtons()
        updateModeButtons()
    }

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            setBackgroundColor(0xFFF3F7FA.toInt())
        }
        root.addView(TextView(this).apply {
            text = "Учебный помощник"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        root.addView(TextView(this).apply {
            text = "Выбери класс, предмет и формат помощи."
            textSize = 14f
            setTextColor(0xFF536579.toInt())
            setPadding(0, dp(4), 0, dp(14))
        })

        root.addView(sectionLabel("Класс"))
        val grades = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        grade8Button = largeButton("8 класс") { grade = 8; updateGradeButtons() }
        grade9Button = largeButton("9 класс") { grade = 9; updateGradeButtons() }
        grades.addView(grade8Button, LinearLayout.LayoutParams(0, dp(52), 1f))
        grades.addView(grade9Button, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(10) })
        root.addView(grades)

        root.addView(sectionLabel("Предмет"))
        subjectPicker = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@StudyAssistantActivity,
                android.R.layout.simple_spinner_dropdown_item,
                subjects.map { it.title }
            )
            minimumHeight = dp(52)
        }
        root.addView(subjectPicker, LinearLayout.LayoutParams(-1, dp(54)))

        root.addView(sectionLabel("Режим"))
        val modes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        modeSimpleButton = largeButton("Объяснить просто") { mode = MODE_SIMPLE; updateModeButtons() }
        modeStepsButton = largeButton("Пошаговый разбор") { mode = MODE_STEPS; updateModeButtons() }
        modeTestButton = largeButton("Мини-тест") { mode = MODE_TEST; updateModeButtons() }
        modes.addView(modeSimpleButton, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        modes.addView(modeStepsButton, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        modes.addView(modeTestButton, LinearLayout.LayoutParams(-1, dp(50)))
        root.addView(modes)

        root.addView(sectionLabel("Тема или задание"))
        questionInput = EditText(this).apply {
            hint = "Например: объясни квадратные уравнения или помоги решить задачу…"
            textSize = 16f
            minLines = 3
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFFFFFFFF.toInt(), 0xFFCAD8E2.toInt())
        }
        root.addView(questionInput, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            minHeight = dp(112)
        })

        generateButton = largeButton("Получить ответ") { generateAnswer() }
        root.addView(generateButton, LinearLayout.LayoutParams(-1, dp(56)).apply {
            topMargin = dp(14)
        })
        statusView = TextView(this).apply {
            text = "Ответ будет показан ниже."
            textSize = 13f
            setTextColor(0xFF536579.toInt())
            setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(statusView)

        root.addView(sectionLabel("Ответ Ивана"))
        answerView = TextView(this).apply {
            text = "Здесь появится объяснение или разбор."
            textSize = 16f
            setTextColor(0xFF17243A.toInt())
            setLineSpacing(dp(4).toFloat(), 1.05f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(0xFFFFFFFF.toInt(), 0xFFCAD8E2.toInt())
            setTextIsSelectable(true)
            textIsSelectable = true
        }
        root.addView(answerView, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            minHeight = dp(130)
        })

        root.addView(sectionLabel("Действия с ответом"))
        val copy = largeButton("Копировать") { copyAnswer() }
        root.addView(copy, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        if (File(filesDir, "ivan_plugins/${NotesPackage.PLUGIN_ID}.json").isFile &&
            PluginPreferences(this).isEnabled(NotesPackage.PLUGIN_ID, true)
        ) {
            root.addView(largeButton("Сохранить в Заметки") { saveToNotes() },
                LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        }
        val txt = largeButton("Скачать / Экспорт TXT") {
            if (answer.isNotBlank()) txtExporter.launch("uchebny-pomoshchnik.txt")
            else toast("Сначала получи ответ.")
        }
        root.addView(txt, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        root.addView(largeButton("Скачать / Экспорт JSON") {
            if (answer.isNotBlank()) jsonExporter.launch("uchebny-pomoshchnik.json")
            else toast("Сначала получи ответ.")
        }, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(10) })

        return ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(root, ViewGroup.LayoutParams(-1, -2))
        }
    }

    private fun generateAnswer() {
        val question = questionInput.text?.toString()?.trim().orEmpty()
        if (question.isBlank()) {
            questionInput.error = "Напиши тему или задание"
            return
        }
        val subject = subjects.getOrNull(subjectPicker.selectedItemPosition) ?: subjects.first()
        lastQuestion = question
        lastSubject = subject.title
        val modeInstruction = when (mode) {
            MODE_SIMPLE -> "Объясни просто, понятным языком для ученика $grade класса. Дай короткое определение, бытовую аналогию и один небольшой пример. Не перегружай терминами."
            MODE_STEPS -> "Разбери задание строго по шагам: условие, что требуется найти, правило или формула, подстановка/рассуждение, вычисления и проверка результата. Объясни, почему выполняется каждый шаг."
            else -> "Составь мини-тест из пяти заданий уровня $grade класса по теме. Не показывай ответы сразу. В конце попроси ученика прислать ответы для проверки."
        }
        val prompt = """
Ты — учебный помощник для школьника. Класс: $grade. Предмет: ${subject.title}.
Режим: ${when (mode) { MODE_SIMPLE -> "Объяснить просто"; MODE_STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }}.
$modeInstruction
Отвечай на русском. Не выдумывай исходные данные. Если в условии не хватает сведений, задай один конкретный уточняющий вопрос.
Задание ученика:
$question
""".trimIndent()
        answer = ""
        answerView.text = "Готовлю ответ…"
        statusView.text = "Проверяю локальную модель."
        generateButton.isEnabled = false
        Thread {
            val model = GemmaModelStore.modelFile(this)
            if (!GemmaModelStore.isValid(model)) {
                runOnUiThread {
                    generateButton.isEnabled = true
                    statusView.text = "Локальная модель не найдена или не прошла проверку."
                    answerView.text = "Сначала установи модель в приложении Иван AI, затем вернись сюда."
                }
                return@Thread
            }
            GemmaProvider.generate(
                context = this,
                modelFile = model,
                prompt = prompt,
                onlineSearchEnabled = false,
                onComplete = { result, error ->
                    generateButton.isEnabled = true
                    if (result.isNullOrBlank()) {
                        statusView.text = "Не удалось получить ответ."
                        answerView.text = error ?: "Попробуй ещё раз."
                    } else {
                        answer = result.trim()
                        answerView.text = answer
                        statusView.text = "Готово · $grade класс · ${subject.title}"
                    }
                }
            )
        }.start()
    }

    private fun copyAnswer() {
        if (answer.isBlank()) { toast("Пока нечего копировать."); return }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Ответ учебного помощника", answer))
        toast("Ответ скопирован.")
    }

    private fun saveToNotes() {
        if (answer.isBlank()) { toast("Сначала получи ответ."); return }
        runCatching { NotesStore(this).save("Учебный помощник · $grade класс · $lastSubject\n\n$answer") }
            .onSuccess { toast("Ответ сохранён в Заметки.") }
            .onFailure { toast(it.message ?: "Не удалось сохранить заметку.") }
    }

    private fun exportTo(uri: Uri, json: Boolean) {
        runCatching {
            val payload = if (json) JSONObject()
                .put("plugin", PluginPackage.STUDY_ASSISTANT_PLUGIN_ID)
                .put("grade", grade)
                .put("subject", lastSubject)
                .put("mode", mode)
                .put("question", lastQuestion)
                .put("answer", answer)
                .toString(2)
            else "Учебный помощник 8–9\nКласс: $grade\nПредмет: $lastSubject\nРежим: $mode\n\nЗадание:\n$lastQuestion\n\nОтвет:\n$answer\n"
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(payload) }
                ?: error("Не удалось открыть выбранный файл.")
        }.onSuccess { toast("Файл сохранён.") }
            .onFailure { toast(it.message ?: "Ошибка экспорта.") }
    }

    private fun updateGradeButtons() {
        grade8Button.background = buttonBackground(grade == 8)
        grade9Button.background = buttonBackground(grade == 9)
    }

    private fun updateModeButtons() {
        modeSimpleButton.background = buttonBackground(mode == MODE_SIMPLE)
        modeStepsButton.background = buttonBackground(mode == MODE_STEPS)
        modeTestButton.background = buttonBackground(mode == MODE_TEST)
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFF34485E.toInt())
        setPadding(0, dp(14), 0, dp(7))
    }

    private fun largeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        minHeight = dp(48)
        setTextColor(0xFFFFFFFF.toInt())
        background = buttonBackground(false)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { action() }
    }

    private fun buttonBackground(selected: Boolean) = rounded(
        if (selected) 0xFF176F75.toInt() else 0xFF28566B.toInt(),
        if (selected) 0xFF176F75.toInt() else 0xFF28566B.toInt()
    )

    private fun rounded(color: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(13).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    companion object {
        private const val MODE_SIMPLE = "simple"
        private const val MODE_STEPS = "steps"
        private const val MODE_TEST = "test"
    }
}
