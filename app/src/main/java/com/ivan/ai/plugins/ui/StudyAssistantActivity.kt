package com.ivan.ai.plugins.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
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
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.R
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.GemmaProvider
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.StudyAnswerNormalizer
import com.ivan.ai.plugins.catalog.StudyAssistantQa
import com.ivan.ai.plugins.catalog.StudyAssistantNavigationCommand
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
    private var lastExchange: StudyAssistantQa.Exchange? = null
    private lateinit var subjectPicker: Spinner
    private lateinit var questionInput: EditText
    private lateinit var answerView: TextView
    private lateinit var screenScroll: ScrollView
    private lateinit var statusView: TextView
    private lateinit var generateButton: Button
    private lateinit var clearQuestionButton: Button
    private lateinit var voiceQuestionButton: Button
    private lateinit var cancelButton: Button
    private lateinit var progressBar: ProgressBar
    @Volatile private var generationCancelled = false
    private val speechInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val recognized = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (StudyAssistantQa.hasContent(recognized)) {
                when (StudyAssistantNavigationCommand.parse(recognized)) {
                    StudyAssistantNavigationCommand.Action.CLOSE -> finish()
                    StudyAssistantNavigationCommand.Action.OPEN -> Unit
                    null -> {
                        questionInput.setText(StudyAssistantQa.cleanInput(listOf(questionInput.text.toString().trim(), recognized.trim()).filter { it.isNotBlank() }.joinToString(" ")))
                        questionInput.setSelection(questionInput.text.length)
                    }
                }
            }
        }
    }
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
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Учебный помощник 8–9"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(smallChip("Закрыть") { finish() })
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "Выбери класс, предмет и формат помощи."
            textSize = 14f
            setTextColor(0xFF536579.toInt())
            setPadding(0, dp(4), 0, dp(14))
        })

        root.addView(sectionLabel("Класс"))
        val grades = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        grade8Button = largeButton("8 класс") { grade = 8; updateGradeButtons(); updateSubjects() }
        grade9Button = largeButton("9 класс") { grade = 9; updateGradeButtons(); updateSubjects() }
        grades.addView(grade8Button, LinearLayout.LayoutParams(0, dp(52), 1f))
        grades.addView(grade9Button, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(10) })
        root.addView(grades)

        root.addView(sectionLabel("Предмет"))
        subjectPicker = Spinner(this).apply { minimumHeight = dp(52) }
        updateSubjects()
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
            minimumHeight = dp(112)
        }
        root.addView(questionInput, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        val questionActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        clearQuestionButton = smallChip("Очистить") { questionInput.text?.clear() }
        voiceQuestionButton = smallChip("Микрофон") { startVoiceInput() }
        questionActions.addView(clearQuestionButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        questionActions.addView(voiceQuestionButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(8) })
        root.addView(questionActions, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(4) })
        questionInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearQuestionButton.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: android.text.Editable?) {
                if (s != null) {
                    val cleaned = StudyAssistantQa.cleanInput(s.toString())
                    if (cleaned != s.toString()) s.replace(0, s.length, cleaned)
                }
            }
        })
        clearQuestionButton.visibility = View.GONE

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
        val progressRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        progressBar = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        progressRow.addView(progressBar, LinearLayout.LayoutParams(dp(28), dp(28)))
        progressRow.addView(statusView, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        cancelButton = smallChip("Отмена") { cancelGeneration() }.apply { visibility = View.GONE }
        progressRow.addView(cancelButton)
        root.addView(progressRow)

        root.addView(sectionLabel("Ответ Ивана"))
        answerView = TextView(this).apply {
            text = "Здесь появится объяснение или разбор."
            textSize = 16f
            setTextColor(0xFF17243A.toInt())
            setLineSpacing(dp(4).toFloat(), 1.05f)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(0xFFFFFFFF.toInt(), 0xFFCAD8E2.toInt())
            setTextIsSelectable(true)
            minimumHeight = dp(130)
        }
        root.addView(answerView, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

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

        screenScroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            isVerticalScrollBarEnabled = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            addView(root, ViewGroup.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return screenScroll
    }

    private fun generateAnswer() {
        val question = questionInput.text?.toString()?.trim().orEmpty()
        when (StudyAssistantNavigationCommand.parse(question)) {
            StudyAssistantNavigationCommand.Action.CLOSE -> { finish(); return }
            StudyAssistantNavigationCommand.Action.OPEN -> { toast("Учебный помощник уже открыт."); return }
            null -> Unit
        }
        if (!StudyAssistantQa.hasContent(question)) {
            questionInput.text?.clear()
            questionInput.error = "Напиши тему или задание"
            return
        }
        val subject = StudyAssistantQa.subjectsFor(subjects, grade).getOrNull(subjectPicker.selectedItemPosition) ?: return
        val requestGrade = grade
        val request = StudyAssistantQa.requestKey(requestGrade, subject.title, mode, question)
        val requestMode = request.mode
        lastQuestion = question
        lastSubject = subject.title
        lastExchange = null
        val prompt = StudyAssistantQa.prompt(request.grade, request.subject, request.mode, request.question) ?: return
        generationCancelled = false
        answer = ""
        answerView.text = "Готовлю ответ…"
        statusView.text = "Проверяю локальную модель."
        progressBar.visibility = View.VISIBLE
        cancelButton.visibility = View.VISIBLE
        generateButton.isEnabled = false
        Thread {
            val model = GemmaModelStore.modelFile(this)
            if (!GemmaModelStore.isValid(model)) {
                runOnUiThread {
                    progressBar.visibility = View.GONE
                    cancelButton.visibility = View.GONE
                    generateButton.isEnabled = true
                    statusView.text = "Локальная модель не найдена или не прошла проверку."
                    answerView.text = "Сначала установи модель в приложении Иван AI, затем вернись сюда."
                }
                return@Thread
            }
            if (generationCancelled || isFinishing) return@Thread
            fun generate(retry: Boolean) {
            GemmaProvider.generate(
                context = this,
                modelFile = model,
                prompt = if (retry) StudyAssistantQa.simpleRetryPrompt(request.grade, request.subject, request.question) else prompt,
                onlineSearchEnabled = false,
                onPhaseChanged = { phase -> runOnUiThread {
                    if (!generationCancelled) statusView.text = when (phase) {
                        com.ivan.ai.llm.AssistantPhase.WRITING -> "Формирую ответ…"
                        else -> "Подготавливаю ответ…"
                    }
                } },
                onComplete = { result, error ->
                    if (generationCancelled || isFinishing) return@generate
                    if (!retry && requestMode == MODE_SIMPLE &&
                        !StudyAssistantQa.simpleAnswerUsable(result, request.question)) {
                        statusView.text = "Повторяю запрос в кратком формате…"
                        generate(true)
                        return@generate
                    }
                    progressBar.visibility = View.GONE
                    cancelButton.visibility = View.GONE
                    generateButton.isEnabled = true
                    if (result.isNullOrBlank()) {
                        statusView.text = "Не удалось получить ответ."
                        answerView.text = error ?: "Попробуй ещё раз."
                    } else {
                        answer = StudyAssistantQa.formatAnswer(request.mode, result, request.question, request.subject)
                        lastExchange = StudyAssistantQa.Exchange(requestGrade, subject.title, requestMode, question, answer)
                        answerView.text = answer
                        statusView.text = if (error != null) "Ответ может быть неполным: $error" else "Готово · $requestGrade класс · ${StudyAssistantQa.statusSubjectTitle(subject.title)}"
                        screenScroll.post { screenScroll.smoothScrollTo(0, answerView.top) }
                    }
                }
            )
            }
            generate(false)
        }.start()
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Продиктуй тему или задание")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        if (intent.resolveActivity(packageManager) == null) {
            toast("На устройстве нет доступного распознавания речи.")
            return
        }
        runCatching { speechInput.launch(intent) }
            .onFailure { toast(it.message ?: "Не удалось открыть голосовой ввод.") }
    }

    private fun cancelGeneration() {
        if (!generateButton.isEnabled) {
            generationCancelled = true
            GemmaProvider.cancelGeneration()
            progressBar.visibility = View.GONE
            cancelButton.visibility = View.GONE
            generateButton.isEnabled = true
            statusView.text = "Генерация отменена."
            answerView.text = "Ответ не сформирован. Можно изменить задание и повторить запрос."
        }
    }

    override fun onDestroy() {
        if (!generateButton.isEnabled) cancelGeneration()
        if (intent.getBooleanExtra(EXTRA_RESTORE_OVERLAY, false) && !isChangingConfigurations) {
            runCatching {
                ContextCompat.startForegroundService(this, Intent(this, com.ivan.ai.service.OverlayForegroundService::class.java).apply {
                    action = com.ivan.ai.service.OverlayImportContract.ACTION_RESTORE_PANEL
                })
            }
        }
        super.onDestroy()
    }

    private fun copyAnswer() {
        if (answer.isBlank()) { toast("Пока нечего копировать."); return }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Учебный помощник", lastExchange?.text() ?: return))
        toast("Ответ скопирован.")
    }

    private fun saveToNotes() {
        if (answer.isBlank()) { toast("Сначала получи ответ."); return }
        runCatching { NotesStore(this).save(lastExchange?.text() ?: return) }
            .onSuccess { toast("Ответ сохранён в Заметки.") }
            .onFailure { toast(it.message ?: "Не удалось сохранить заметку.") }
    }

    private fun exportTo(uri: Uri, json: Boolean) {
        runCatching {
            val exchange = lastExchange ?: error("Сначала получи ответ.")
            val payload = if (json) exchange.json() else exchange.text()
            contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(payload) }
                ?: error("Не удалось открыть выбранный файл.")
        }.onSuccess { toast("Файл сохранён.") }
            .onFailure { toast(it.message ?: "Ошибка экспорта.") }
    }

    private fun updateSubjects() {
        val available = StudyAssistantQa.subjectsFor(subjects, grade)
        subjectPicker.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, available.map { it.title })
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

    private fun smallChip(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        minHeight = dp(40)
        setTextColor(0xFF28566B.toInt())
        background = rounded(0xFFE4EEF2.toInt(), 0xFFCAD8E2.toInt())
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener { action() }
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
        const val EXTRA_RESTORE_OVERLAY = "com.ivan.ai.study.EXTRA_RESTORE_OVERLAY"
        private const val MODE_SIMPLE = StudyAssistantQa.SIMPLE
        private const val MODE_STEPS = StudyAssistantQa.STEPS
        private const val MODE_TEST = StudyAssistantQa.TEST
    }
}
