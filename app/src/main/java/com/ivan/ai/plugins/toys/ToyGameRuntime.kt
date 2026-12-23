package com.ivan.ai.plugins.toys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class ToyGameId { WOLF_EGGS, TETRIS }
data class ToyCell(val x: Int, val y: Int)
data class ToyEgg(val lane: Int, val row: Int)
data class ToyGameSnapshot(
    val gameId: ToyGameId,
    val score: Int,
    val highScore: Int,
    val misses: Int,
    val paused: Boolean,
    val gameOver: Boolean,
    val soundEnabled: Boolean,
    val melody: String,
    val wolfLane: Int,
    val eggs: List<ToyEgg>,
    val board: List<List<Int>>,
    val activeCells: List<ToyCell>
)

/** Deterministic game rules. No scripts or executable package content are loaded. */
private class ToyGameEngine(private val context: Context, val id: ToyGameId) {
    private val prefs = context.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)
    private val grid = Array(20) { IntArray(10) }
    private val eggs = mutableListOf<ToyEgg>()
    private var score = 0
    private var misses = 0
    private var ticks = 0
    private var wolfLane = 1
    private var x = 3
    private var y = 0
    private var shapeIndex = Random.nextInt(SHAPES.size)
    private var rotation = 0
    var paused = false
    var gameOver = false
        private set
    var lastEvent: String? = null
        private set

    private fun key() = if (id == ToyGameId.TETRIS) "tetris" else "wolf_eggs"
    private fun record() = prefs.getInt(key(), 0)
    private fun saveRecord() { if (score > record()) prefs.edit().putInt(key(), score).apply() }

    fun action(action: String) {
        lastEvent = null
        if (paused || gameOver) return
        when (id) {
            ToyGameId.WOLF_EGGS -> when (action) {
                "left" -> wolfLane = (wolfLane - 1).coerceAtLeast(0)
                "right" -> wolfLane = (wolfLane + 1).coerceAtMost(3)
                "down" -> { wolfLane = 1; lastEvent = "reset" }
            }
            ToyGameId.TETRIS -> when (action) {
                "left" -> if (fits(x - 1, y, rotation)) x--
                "right" -> if (fits(x + 1, y, rotation)) x++
                "down" -> if (fits(x, y + 1, rotation)) { y++; score++ } else lockPiece()
                "rotate" -> { val next = (rotation + 1) % 4; if (fits(x, y, next)) rotation = next }
                "drop" -> { while (fits(x, y + 1, rotation)) y++; lockPiece() }
            }
        }
        saveRecord()
    }

    fun tick() {
        lastEvent = null
        if (paused || gameOver) return
        ticks++
        when (id) {
            ToyGameId.WOLF_EGGS -> {
                if (ticks % 4 == 1) eggs += ToyEgg(Random.nextInt(4), 0)
                val next = eggs.map { it.copy(row = it.row + 1) }
                eggs.clear()
                next.forEach { egg ->
                    if (egg.row >= 9) {
                        if (egg.lane == wolfLane) { score += 10; lastEvent = "score" }
                        else { misses++; lastEvent = "miss" }
                    } else eggs += egg
                }
                if (misses >= 3) { gameOver = true; lastEvent = "game_over" }
            }
            ToyGameId.TETRIS -> {
                if (fits(x, y + 1, rotation)) y++ else lockPiece()
            }
        }
        saveRecord()
    }

    private fun cells(rot: Int = rotation): List<ToyCell> = SHAPES[shapeIndex].map { (cx, cy) ->
        var px = cx; var py = cy
        repeat(rot) { val old = px; px = 3 - py; py = old }
        ToyCell(px, py)
    }

    private fun fits(nx: Int, ny: Int, rot: Int): Boolean = cells(rot).all {
        val bx = nx + it.x; val by = ny + it.y
        bx in 0..9 && by < 20 && (by < 0 || grid[by][bx] == 0)
    }

    private fun lockPiece() {
        cells().forEach { cell ->
            val bx = x + cell.x; val by = y + cell.y
            if (by in 0..19 && bx in 0..9) grid[by][bx] = shapeIndex + 1
        }
        val remaining = grid.filter { row -> row.any { it == 0 } }
        val cleared = 20 - remaining.size
        repeat(cleared) { grid[it] = IntArray(10) }
        remaining.forEachIndexed { index, row -> grid[cleared + index] = row }
        if (cleared > 0) { score += cleared * cleared * 100; lastEvent = "line" }
        shapeIndex = Random.nextInt(SHAPES.size); rotation = 0; x = 3; y = 0
        if (!fits(x, y, rotation)) { gameOver = true; lastEvent = "game_over" }
        saveRecord()
    }

    fun snapshot(sound: Boolean, melody: String) = ToyGameSnapshot(
        id, score, record(), misses, paused, gameOver, sound, melody, wolfLane,
        eggs.toList(), grid.map { it.toList() },
        if (id == ToyGameId.TETRIS && !gameOver) cells().map { ToyCell(x + it.x, y + it.y) } else emptyList()
    )

    companion object {
        private val SHAPES = listOf(
            listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
            listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
            listOf(1 to 0, 0 to 1, 1 to 1, 2 to 1),
            listOf(0 to 0, 0 to 1, 1 to 1, 2 to 1),
            listOf(2 to 0, 0 to 1, 1 to 1, 2 to 1),
            listOf(1 to 0, 2 to 0, 0 to 1, 1 to 1),
            listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1)
        )
    }
}

/** App-local synthesized tones and three selectable Tetris note patterns. */
object ToyGameRuntime {
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = kotlinx.coroutines.flow.MutableStateFlow<ToyGameSnapshot?>(null)
    val state: kotlinx.coroutines.flow.StateFlow<ToyGameSnapshot?> = mutableState
    private var engine: ToyGameEngine? = null
    private var tone: ToneGenerator? = null
    private var context: Context? = null
    private var soundEnabled = true
    private var melody = "classic"
    private var melodyIndex = 0
    private val melodyRunnable = object : Runnable {
        override fun run() {
            if (engine == null || engine?.paused != false || !soundEnabled || engine?.id != ToyGameId.TETRIS) return
            val notes = MELODIES[melody] ?: MELODIES.getValue("classic")
            beep(notes[melodyIndex++ % notes.size], 150)
            handler.postDelayed(this, 220L)
        }
    }
    private val tickRunnable = object : Runnable {
        override fun run() {
            val current = engine ?: return
            current.tick()
            current.lastEvent?.let(::playEvent)
            publish()
            if (!current.gameOver && !current.paused) handler.postDelayed(this, if (current.id == ToyGameId.TETRIS) 520L else 260L)
            else handler.removeCallbacks(melodyRunnable)
        }
    }

    fun start(context: Context, id: ToyGameId) {
        close()
        this.context = context.applicationContext
        val prefs = this.context!!.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)
        soundEnabled = prefs.getBoolean("sound_enabled", InstalledPluginStore(this.context!!).toysPackage()?.toySoundEnabled ?: true)
        melody = prefs.getString("tetris_melody", "classic") ?: "classic"
        engine = ToyGameEngine(this.context!!, id)
        tone = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
        publish()
        handler.postDelayed(tickRunnable, 260L)
        startMelody()
    }

    fun move(action: String) {
        val current = engine ?: return
        current.action(action)
        current.lastEvent?.let(::playEvent)
        if (action == "rotate") playEvent("rotate")
        if (action == "left" || action == "right") playEvent("move")
        publish()
    }
    fun togglePause() {
        val current = engine ?: return
        current.paused = !current.paused
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(melodyRunnable)
        publish()
        if (!current.paused && !current.gameOver) {
            handler.postDelayed(tickRunnable, 260L)
            startMelody()
        }
    }
    fun setSound(enabled: Boolean) {
        soundEnabled = enabled
        context?.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)?.edit()?.putBoolean("sound_enabled", enabled)?.apply()
        if (enabled) startMelody() else { handler.removeCallbacks(melodyRunnable); tone?.stopTone() }
        publish()
    }
    fun setMelody(id: String) {
        melody = id.takeIf { it in MELODIES } ?: "classic"
        context?.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)?.edit()?.putString("tetris_melody", melody)?.apply()
        handler.removeCallbacks(melodyRunnable)
        startMelody()
        publish()
    }
    fun close() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(melodyRunnable)
        tone?.stopTone()
        tone?.release()
        tone = null
        engine = null
        context = null
        mutableState.value = null
    }
    private fun publish() { mutableState.value = engine?.snapshot(soundEnabled, melody) }
    private fun startMelody() {
        if (engine?.id == ToyGameId.TETRIS && engine?.paused == false && soundEnabled) {
            melodyIndex = 0
            handler.removeCallbacks(melodyRunnable)
            handler.post(melodyRunnable)
        }
    }
    private fun playEvent(event: String) {
        if (!soundEnabled) return
        val note = when (event) {
            "score" -> ToneGenerator.TONE_PROP_ACK
            "miss", "game_over" -> ToneGenerator.TONE_PROP_NACK
            "line" -> ToneGenerator.TONE_PROP_BEEP
            "rotate" -> ToneGenerator.TONE_PROP_PROMPT
            "move", "reset" -> ToneGenerator.TONE_PROP_BEEP2
            else -> ToneGenerator.TONE_PROP_BEEP
        }
        beep(note, 110)
    }
    private fun beep(note: Int, duration: Int) { if (soundEnabled) runCatching { tone?.startTone(note, duration) } }
    private val MELODIES = mapOf(
        "classic" to listOf(1, 3, 5, 3, 2, 4, 6, 4).map { ToneGenerator.TONE_DTMF_0 + it },
        "calm" to listOf(1, 3, 5, 6, 5, 3, 2, 3).map { ToneGenerator.TONE_DTMF_0 + it },
        "retro" to listOf(1, 1, 5, 5, 6, 6, 5, 3, 3, 2, 2, 1).map { ToneGenerator.TONE_DTMF_0 + it }
    )
}

/** Compact in-chat game card. Detaching the RecyclerView only detaches UI; Close ends the session. */
class ToyGameCardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private var gameId = ToyGameId.WOLF_EGGS
    private var onClose: (() -> Unit)? = null
    private var scope: CoroutineScope? = null
    private val board = ToyBoardView(context)
    private val title = TextView(context)
    private val status = TextView(context)
    private val sound = Button(context)
    private val pause = Button(context)
    private val melody = Spinner(context)
    private val fullscreen = Button(context)
    private var selectedMelodyIndex = -1
    private var fullscreenMode = false
    private var onFullscreen: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF182B49.toInt(), 0xFF263F66.toInt(), 0xFF17243A.toInt())).apply { cornerRadius = dp(18).toFloat() }
        title.textSize = 19f; title.setTextColor(0xFFFFD166.toInt()); title.setTypeface(null, android.graphics.Typeface.BOLD)
        addView(title, LayoutParams(-1, -2))
        status.textSize = 13f; status.setTextColor(0xFFE6F0FF.toInt())
        addView(status, LayoutParams(-1, -2))
        board.minimumHeight = dp(250)
        addView(board, LayoutParams(-1, dp(260)))
        val options = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        sound.isAllCaps = false; pause.isAllCaps = false
        listOf(sound, pause).forEach { it.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF3478C8.toInt()); it.setTextColor(0xFFFFFFFF.toInt()) }
        options.addView(sound, LayoutParams(0, dp(46), 1f))
        options.addView(pause, LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        val close = Button(context).apply {
            text = label("Закрыть", "Close"); isAllCaps = false
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFB83245.toInt()); setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { ToyGameRuntime.close(); onClose?.invoke() }
        }
        options.addView(close, LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        fullscreen.apply {
            isAllCaps = false; textSize = 11f
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF159A87.toInt()); setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { onFullscreen?.invoke() }
        }
        addView(options, LayoutParams(-1, -2))
        addView(fullscreen, LayoutParams(-1, dp(44)).apply { topMargin = dp(5) })
        selectedMelodyIndex = listOf("classic", "calm", "retro").indexOf(ToyGameRuntime.state.value?.melody ?: "classic").coerceAtLeast(0)
        melody.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, listOf(label("Классика", "Classic"), label("Спокойная", "Calm"), label("Ретро-аркада", "Retro arcade")))
        melody.setSelection(selectedMelodyIndex)
        melody.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != selectedMelodyIndex) {
                    selectedMelodyIndex = position
                    ToyGameRuntime.setMelody(listOf("classic", "calm", "retro")[position])
                }
            }
        }
        addView(melody, LayoutParams(-1, dp(44)))
        val controls = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        fun control(text: String, action: String) = Button(context).apply {
            this.text = text; isAllCaps = false; textSize = 20f
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                when (action) { "left", "right" -> 0xFF3478C8.toInt(); "down" -> 0xFF159A87.toInt(); else -> 0xFFE0A52B.toInt() }
            )
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { ToyGameRuntime.move(action) }
        }
        controls.addView(control("◀", "left"), LayoutParams(0, dp(52), 1f))
        controls.addView(control("▼", "down"), LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        controls.addView(control("▲", "rotate"), LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        controls.addView(control("▶", "right"), LayoutParams(0, dp(52), 1f).apply { marginStart = dp(5) })
        addView(controls, LayoutParams(-1, -2))
        sound.setOnClickListener { ToyGameRuntime.setSound(!(ToyGameRuntime.state.value?.soundEnabled ?: true)) }
        pause.setOnClickListener { ToyGameRuntime.togglePause() }
    }

    fun bind(id: String, close: () -> Unit, fullscreen: Boolean = false, onFullscreen: (() -> Unit)? = null) {
        gameId = if (id == "tetris") ToyGameId.TETRIS else ToyGameId.WOLF_EGGS
        onClose = close
        fullscreenMode = fullscreen
        this.onFullscreen = onFullscreen
        this.fullscreen.text = label(if (fullscreenMode) "Свернуть" else "На весь экран", if (fullscreenMode) "Minimize" else "Full screen")
        title.text = if (gameId == ToyGameId.TETRIS) label("Тетрис", "Tetris") else label("Волк и яйца", "Wolf and Eggs")
        melody.visibility = if (gameId == ToyGameId.TETRIS) VISIBLE else GONE
        board.layoutParams = board.layoutParams.apply {
            height = if (fullscreenMode) (resources.displayMetrics.heightPixels * 0.48f).toInt() else dp(260)
        }
        if (ToyGameRuntime.state.value?.gameId != gameId) ToyGameRuntime.start(context, gameId)
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { collector ->
            collector.launch {
                ToyGameRuntime.state.collect { snapshot ->
                    if (snapshot != null) {
                        status.text = label("Счёт: ${snapshot.score} · Рекорд: ${snapshot.highScore}", "Score: ${snapshot.score} · Best: ${snapshot.highScore}") +
                            if (snapshot.gameOver) label(" · Конец игры", " · Game over") else if (snapshot.paused) label(" · Пауза", " · Paused") else ""
                        sound.text = label(if (snapshot.soundEnabled) "Звук вкл." else "Звук выкл.", if (snapshot.soundEnabled) "Sound on" else "Sound off")
                        pause.text = label(if (snapshot.paused) "Продолжить" else "Пауза", if (snapshot.paused) "Resume" else "Pause")
                        if (snapshot.gameId == ToyGameId.TETRIS) {
                            val selection = listOf("classic", "calm", "retro").indexOf(snapshot.melody).coerceAtLeast(0)
                            if (selection != selectedMelodyIndex) {
                                selectedMelodyIndex = selection
                                melody.setSelection(selection)
                            }
                        }
                        board.snapshot = snapshot
                        board.invalidate()
                    }
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        scope?.cancel(); scope = null
        super.onDetachedFromWindow()
    }
    private fun label(ru: String, en: String) = if (AppLanguage.current(context) == "en") en else ru
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class ToyBoardView(context: Context) : View(context) {
    var snapshot: ToyGameSnapshot? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val state = snapshot ?: return
        canvas.drawColor(0xFF101B2D.toInt())
        if (state.gameId == ToyGameId.WOLF_EGGS) drawWolf(canvas, state) else drawTetris(canvas, state)
        if (state.paused || state.gameOver) {
            paint.color = 0xDD101B2D.toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.color = -1; paint.textAlign = Paint.Align.CENTER; paint.textSize = 30f
            canvas.drawText(if (state.gameOver) "GAME OVER" else "PAUSE", width / 2f, height / 2f, paint)
        }
    }
    private fun drawWolf(canvas: Canvas, state: ToyGameSnapshot) {
        val cell = width / 4f
        paint.color = 0xFF34445C.toInt()
        for (i in 1..3) canvas.drawLine(cell * i, 0f, cell * i, height.toFloat(), paint)
        state.eggs.forEach { egg ->
            paint.color = 0xFFFFD166.toInt()
            canvas.drawOval(RectF(egg.lane * cell + cell * .32f, egg.row * height / 10f, egg.lane * cell + cell * .68f, egg.row * height / 10f + cell * .35f), paint)
        }
        paint.color = 0xFF54C7A5.toInt()
        canvas.drawRoundRect(RectF(state.wolfLane * cell + cell * .12f, height * .82f, (state.wolfLane + 1) * cell - cell * .12f, height * .96f), 12f, 12f, paint)
        paint.color = -1; paint.textAlign = Paint.Align.CENTER; paint.textSize = 15f
        canvas.drawText("WOLF", (state.wolfLane + .5f) * cell, height * .91f, paint)
    }
    private fun drawTetris(canvas: Canvas, state: ToyGameSnapshot) {
        val cell = minOf(width / 10f, height / 20f)
        val left = (width - cell * 10) / 2f
        val top = (height - cell * 20) / 2f
        for (y in 0 until 20) for (x in 0 until 10) {
            val value = state.board[y][x]
            if (value != 0) {
                paint.color = COLORS[(value - 1) % COLORS.size]
                canvas.drawRect(left + x * cell + 1, top + y * cell + 1, left + (x + 1) * cell - 1, top + (y + 1) * cell - 1, paint)
            }
        }
        paint.color = 0xFF64D8CB.toInt()
        state.activeCells.forEach { c ->
            canvas.drawRect(left + c.x * cell + 1, top + c.y * cell + 1, left + (c.x + 1) * cell - 1, top + (c.y + 1) * cell - 1, paint)
        }
    }
    companion object { private val COLORS = intArrayOf(0xFF5CC8FF.toInt(),0xFFFFD166.toInt(),0xFFEF476F.toInt(),0xFF06D6A0.toInt(),0xFF9B8CFF.toInt(),0xFFFF9F1C.toInt(),0xFF8AC926.toInt()) }
}
