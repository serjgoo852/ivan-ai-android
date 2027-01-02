package com.ivan.ai.plugins.toys

import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.ivan.ai.AppLanguage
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
    val activeCells: List<ToyCell>,
    val activeShape: Int,
    val nextShape: Int,
    val lines: Int,
    val level: Int,
    val wolfSpeedMode: Int
)

/** Offline deterministic game rules. Plugin packages contain data only. */
private class ToyGameEngine(private val context: Context, val id: ToyGameId) {
    private val prefs = context.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)
    private val grid = Array(20) { IntArray(10) }
    private val eggs = mutableListOf<ToyEgg>()
    private var score = 0
    private var misses = 0
    private var ticks = 0
    private var wolfSpeedMode = 0
    private var wolfLane = 0
    private var gameOverWolfLane = 0
    private var x = 3
    private var y = 0
    private var shapeIndex = Random.nextInt(SHAPES.size)
    private var nextShapeIndex = Random.nextInt(SHAPES.size)
    private var rotation = 0
    private var lines = 0
    private var winSoundPlayed = false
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
            ToyGameId.WOLF_EGGS -> {
                if (action.startsWith("lane:")) {
                    wolfLane = action.substringAfter(':').toIntOrNull()?.coerceIn(0, 3) ?: wolfLane
                    lastEvent = "move"
                }
            }
            ToyGameId.TETRIS -> when (action) {
                "left" -> if (fits(x - 1, y, rotation)) x--
                "right" -> if (fits(x + 1, y, rotation)) x++
                "down" -> if (fits(x, y + 1, rotation)) { y++; score++ } else lockPiece()
                "rotate" -> { val next = (rotation + 1) % 4; if (fits(x, y, next)) rotation = next }
                "drop" -> { var distance = 0; while (fits(x, y + 1, rotation)) { y++; distance++ }; score += distance * 2; lockPiece() }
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
                val moving = eggs.map { it.copy(row = it.row + 1) }
                if (moving.isNotEmpty() && ticks % 2 == 0) lastEvent = "egg_move"
                eggs.clear()
                moving.forEach { egg ->
                    if (egg.row >= 10) {
                        if (egg.lane == wolfLane) {
                            score += 10
                            lastEvent = "score"
                            if (score >= 100 && !winSoundPlayed) {
                                winSoundPlayed = true
                                lastEvent = "win"
                            }
                        } else { misses++; lastEvent = "break" }
                    } else eggs += egg
                }
                if (misses >= MAX_MISSES) {
                    // Freeze the last selected catch lane before the Game Over overlay is published.
                    gameOverWolfLane = wolfLane.coerceIn(0, 3)
                    gameOver = true
                    lastEvent = "game_over"
                }
            }
            ToyGameId.TETRIS -> if (fits(x, y + 1, rotation)) y++ else lockPiece()
        }
        saveRecord()
    }

    fun setWolfSpeedMode(mode: Int) {
        if (id == ToyGameId.WOLF_EGGS) wolfSpeedMode = mode.coerceIn(0, 1)
    }

    fun reset() {
        eggs.clear()
        for (row in grid) row.fill(0)
        score = 0; misses = 0; ticks = 0; wolfLane = 0; gameOverWolfLane = 0
        x = 3; y = 0; shapeIndex = Random.nextInt(SHAPES.size)
        nextShapeIndex = Random.nextInt(SHAPES.size)
        rotation = 0; lines = 0; winSoundPlayed = false; paused = false; gameOver = false; lastEvent = null
    }

    private fun cells(index: Int = shapeIndex, rot: Int = rotation): List<ToyCell> = SHAPES[index].map { (cx, cy) ->
        var px = cx; var py = cy
        repeat(rot) { val old = px; px = 3 - py; py = old }
        ToyCell(px, py)
    }

    private fun fits(nx: Int, ny: Int, rot: Int): Boolean = cells(rot = rot).all {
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
        if (cleared > 0) { lines += cleared; score += when (cleared) { 1 -> 100; 2 -> 300; 3 -> 500; else -> 800 } * level(); lastEvent = "line" }
        shapeIndex = nextShapeIndex
        nextShapeIndex = Random.nextInt(SHAPES.size)
        rotation = 0; x = 3; y = 0
        if (!fits(x, y, rotation)) { gameOver = true; lastEvent = "game_over" }
        saveRecord()
    }

    private fun level() = if (id == ToyGameId.WOLF_EGGS) {
        if (score >= WOLF_LEVEL_TWO_SCORE) 2 else 1
    } else {
        lines / 10 + 1
    }

    // Wolf eggs need a readable reaction window: level 1 is deliberately calm,
    // level 2 accelerates only after the player has demonstrated consistency.
    fun tickDelay() = if (id == ToyGameId.WOLF_EGGS) {
        if (wolfSpeedMode == 0) WOLF_SLOW_TICK_MS else WOLF_FAST_TICK_MS
    } else {
        (520L - (level() - 1) * 35L).coerceAtLeast(120L)
    }

    fun snapshot(sound: Boolean, melody: String) = ToyGameSnapshot(
        id, score, record(), misses, paused, gameOver, sound, melody,
        if (gameOver) gameOverWolfLane else wolfLane,
        eggs.toList(), grid.map { it.toList() },
        if (id == ToyGameId.TETRIS && !gameOver) cells().map { ToyCell(x + it.x, y + it.y) } else emptyList(),
        shapeIndex, nextShapeIndex, lines, level(), wolfSpeedMode
    )

    companion object {
        const val MAX_MISSES = 3
        const val WOLF_LEVEL_TWO_SCORE = 50
        const val WOLF_SLOW_TICK_MS = 500L
        const val WOLF_FAST_TICK_MS = 240L
        val SHAPES = listOf(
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

/** App-local synthesized effects and optional Tetris melody. All callbacks are cancellable. */
object ToyGameRuntime {
    private val handler = Handler(Looper.getMainLooper())
    private val mutableState = kotlinx.coroutines.flow.MutableStateFlow<ToyGameSnapshot?>(null)
    val state: kotlinx.coroutines.flow.StateFlow<ToyGameSnapshot?> = mutableState
    private var engine: ToyGameEngine? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var audioThread: Thread? = null
    private var context: Context? = null
    private var soundEnabled = true
    private var melody = "classic"

    private val melodyRunnable = object : Runnable {
        override fun run() {
            val current = engine ?: return
            if (current.paused || current.gameOver || !soundEnabled || current.id != ToyGameId.TETRIS) return
            val notes = MELODIES[melody] ?: MELODIES.getValue("classic")
            playSequence(notes, noteDurationMs = 175, gapMs = 35, volume = 0.34f)
            handler.postDelayed(this, notes.size * 210L + 180L)
        }
    }
    private val tickRunnable = object : Runnable {
        override fun run() {
            val current = engine ?: return
            current.tick()
            current.lastEvent?.let(::playEvent)
            publish()
            if (!current.gameOver && !current.paused) handler.postDelayed(this, current.tickDelay())
            else handler.removeCallbacks(melodyRunnable)
        }
    }

    fun start(context: Context, id: ToyGameId) {
        stopInternal(publishEmpty = false)
        this.context = context.applicationContext
        val app = this.context ?: return
        val prefs = app.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)
        soundEnabled = prefs.getBoolean("sound_enabled", InstalledPluginStore(app).toysPackage()?.toySoundEnabled ?: true)
        melody = prefs.getString("tetris_melody", "classic") ?: "classic"
        val current = ToyGameEngine(app, id)
        engine = current
        publish()
        handler.postDelayed(tickRunnable, current.tickDelay())
        startMelody()
    }

    fun move(action: String) {
        val current = engine ?: return
        current.action(action)
        current.lastEvent?.let(::playEvent)
        if (action == "rotate") playEvent("rotate")
        if (action == "drop") playEvent("drop")
        publish()
    }
    fun restart() {
        val current = engine ?: return
        handler.removeCallbacks(tickRunnable); handler.removeCallbacks(melodyRunnable)
        current.reset()
        publish()
        handler.postDelayed(tickRunnable, current.tickDelay())
        startMelody()
    }
    fun togglePause() {
        val current = engine ?: return
        if (current.gameOver) return
        current.paused = !current.paused
        handler.removeCallbacks(tickRunnable); handler.removeCallbacks(melodyRunnable)
        publish()
        if (!current.paused) {
            handler.postDelayed(tickRunnable, current.tickDelay())
            startMelody()
        } else stopAudio()
    }
    fun setWolfSpeedMode(mode: Int) {
        val current = engine ?: return
        if (current.id != ToyGameId.WOLF_EGGS || current.gameOver) return
        handler.removeCallbacks(tickRunnable)
        current.setWolfSpeedMode(mode)
        publish()
        if (!current.paused) handler.postDelayed(tickRunnable, current.tickDelay())
    }

    fun setSound(enabled: Boolean) {
        soundEnabled = enabled
        context?.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)?.edit()?.putBoolean("sound_enabled", enabled)?.apply()
        if (enabled) startMelody() else {
            handler.removeCallbacks(melodyRunnable)
            stopAudio()
        }
        publish()
    }
    fun cycleMelody() {
        val keys = listOf("classic", "calm", "retro")
        setMelody(keys[(keys.indexOf(melody).coerceAtLeast(0) + 1) % keys.size])
    }
    fun setMelody(id: String) {
        melody = id.takeIf { it in MELODIES } ?: "classic"
        context?.getSharedPreferences("ivan_toys_records_v1", Context.MODE_PRIVATE)?.edit()?.putString("tetris_melody", melody)?.apply()
        handler.removeCallbacks(melodyRunnable)
        startMelody()
        publish()
    }
    fun close() = stopInternal(publishEmpty = true)

    private fun stopInternal(publishEmpty: Boolean) {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(melodyRunnable)
        stopAudio()
        engine = null
        context = null
        if (publishEmpty) mutableState.value = null
    }
    private fun publish() { mutableState.value = engine?.snapshot(soundEnabled, melody) }
    private fun startMelody() {
        handler.removeCallbacks(melodyRunnable)
        if (engine?.id == ToyGameId.TETRIS && engine?.paused == false && engine?.gameOver == false && soundEnabled) {
            handler.post(melodyRunnable)
        }
    }
    private fun playEvent(event: String) {
        if (!soundEnabled) return
        when (event) {
            "egg_move" -> playSequence(listOf(520.0), 42, 0, 0.16f)
            "move" -> playSequence(listOf(440.0), 48, 0, 0.2f)
            "score" -> playSequence(listOf(660.0, 880.0, 1040.0), 85, 24, 0.42f)
            "win" -> playSequence(listOf(660.0, 830.0, 990.0, 1320.0), 145, 28, 0.48f)
            "miss", "break" -> playSequence(listOf(310.0, 205.0, 115.0), 58, 12, 0.42f, noise = true)
            "game_over" -> playSequence(listOf(260.0, 195.0, 130.0, 98.0), 180, 35, 0.42f)
            "line" -> playSequence(listOf(660.0, 880.0, 1175.0, 1480.0), 90, 18, 0.38f)
            "rotate" -> playSequence(listOf(740.0, 980.0), 42, 8, 0.22f)
            "drop" -> playSequence(listOf(180.0, 120.0), 55, 8, 0.3f)
        }
    }

    /** Procedural PCM audio: short enveloped notes, no external assets or network. */
    private fun playSequence(
        frequencies: List<Double>,
        noteDurationMs: Int,
        gapMs: Int,
        volume: Float,
        noise: Boolean = false
    ) {
        if (!soundEnabled || frequencies.isEmpty()) return
        stopAudio()
        val sampleRate = 22050
        val samplesPerNote = sampleRate * noteDurationMs / 1000
        val gapSamples = sampleRate * gapMs / 1000
        val pcm = ShortArray((samplesPerNote + gapSamples) * frequencies.size)
        var offset = 0
        frequencies.forEachIndexed { noteIndex, frequency ->
            for (i in 0 until samplesPerNote) {
                val t = i.toDouble() / sampleRate
                val attack = (i.toDouble() / (sampleRate * 0.012)).coerceIn(0.0, 1.0)
                val release = ((samplesPerNote - i).toDouble() / (sampleRate * 0.035)).coerceIn(0.0, 1.0)
                val envelope = minOf(attack, release).toDouble()
                val fundamental = kotlin.math.sin(2.0 * Math.PI * frequency * t)
                val harmonic = kotlin.math.sin(2.0 * Math.PI * frequency * 2.0 * t) * 0.16
                val grit = if (noise) (Random.nextDouble() * 2.0 - 1.0) * 0.42 else 0.0
                val sample = (fundamental * 0.78 + harmonic + grit) * envelope * volume
                pcm[offset++] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
            }
            repeat(gapSamples) { pcm[offset++] = 0 }
        }
        val worker = Thread({
            var track: AudioTrack? = null
            try {
                if (Thread.currentThread().isInterrupted || !soundEnabled) return@Thread
                val bufferBytes = pcm.size * 2
                track = AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                    AudioTrack.MODE_STATIC
                )
                audioTrack = track
                track.setVolume(1.0f)
                var written = 0
                while (written < pcm.size && !Thread.currentThread().isInterrupted) {
                    val count = track.write(pcm, written, pcm.size - written)
                    if (count <= 0) break
                    written += count
                }
                if (written == pcm.size && !Thread.currentThread().isInterrupted) {
                    track.play()
                    Thread.sleep((pcm.size * 1000L / sampleRate) + 35L)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Throwable) {
                // Audio hardware may be busy or unavailable; gameplay remains unaffected.
            } finally {
                runCatching { track?.pause() }
                runCatching { track?.stop() }
                runCatching { track?.release() }
                if (audioTrack === track) audioTrack = null
                if (audioThread === Thread.currentThread()) audioThread = null
            }
        }, "IvanToysAudio")
        worker.priority = Thread.NORM_PRIORITY
        audioThread = worker
        worker.start()
    }

    private fun stopAudio() {
        val worker = audioThread
        audioThread = null
        worker?.interrupt()
        val track = audioTrack
        audioTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private val MELODIES = mapOf(
        // Original arcade-style phrases, composed for this game; not a copy of a commercial recording.
        "classic" to listOf(659.25, 783.99, 880.00, 659.25, 587.33, 698.46, 783.99, 587.33,
            523.25, 659.25, 783.99, 880.00, 783.99, 698.46, 587.33, 523.25),
        "calm" to listOf(523.25, 659.25, 783.99, 659.25, 587.33, 698.46, 880.00, 698.46,
            523.25, 587.33, 659.25, 783.99, 698.46, 659.25, 587.33, 523.25),
        "retro" to listOf(783.99, 659.25, 523.25, 659.25, 880.00, 783.99, 659.25, 587.33,
            698.46, 783.99, 1046.50, 880.00, 783.99, 698.46, 659.25, 523.25)
    )

}

/** Chat card and fullscreen surface share one engine; detach only releases UI collectors. */
class ToyGameCardView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private var gameId = ToyGameId.WOLF_EGGS
    private var onClose: (() -> Unit)? = null
    private var scope: CoroutineScope? = null
    private val board = ToyBoardView(context)
    private val spiderPanel = SpiderSolitaireCardView(context).apply { visibility = GONE }
    private val title = TextView(context)
    private val status = TextView(context)
    private val sound = Button(context)
    private val speed = Button(context)
    private val pause = Button(context)
    private val melody = Button(context)
    private val fullscreen = Button(context)
    private val restart = Button(context)
    private var fullscreenMode = false
    private var onFullscreen: (() -> Unit)? = null
    private var boardTargetHeight = (300 * resources.displayMetrics.density).toInt()
    private val wolfControls = LinearLayout(context)
    private val tetrisControls = LinearLayout(context)
    private val contentRow = LinearLayout(context)
    private val controlsPanel = LinearLayout(context)
    private val options = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private var responsiveLandscape: Boolean? = null

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF10263F.toInt(), 0xFF1B3E5A.toInt(), 0xFF132D43.toInt())).apply { cornerRadius = dp(18).toFloat() }
        title.textSize = 19f; title.setTextColor(0xFF79DCCB.toInt()); title.setTypeface(null, Typeface.BOLD)
        addView(title, LayoutParams(-1, -2))
        status.textSize = 13f; status.setTextColor(0xFFE3F2F7.toInt())
        addView(status, LayoutParams(-1, -2))
        board.minimumHeight = 0
        contentRow.orientation = VERTICAL
        controlsPanel.orientation = VERTICAL
        options.orientation = HORIZONTAL
        options.gravity = Gravity.CENTER
        listOf(sound, speed, pause, melody).forEach {
            it.isAllCaps = false
            it.isSingleLine = true
            it.maxLines = 1
            it.ellipsize = android.text.TextUtils.TruncateAt.END
            it.gravity = Gravity.CENTER
            it.minWidth = 0
            it.setPadding(dp(2), 0, dp(2), 0)
            it.textSize = 10f
            it.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF267D91.toInt())
            it.setTextColor(0xFFFFFFFF.toInt())
        }
        options.addView(sound, LayoutParams(0, dp(46), 1f))
        options.addView(speed, LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        options.addView(pause, LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        options.addView(melody, LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        val close = Button(context).apply {
            text = label("Закрыть", "Close")
            isAllCaps = false
            setSingleLine(true)
            includeFontPadding = false
            textSize = 12f
            maxLines = 1
            setHorizontallyScrolling(true)
            ellipsize = null
            minWidth = 0
            setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF42677A.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { onClose?.invoke() ?: ToyGameRuntime.close() }
        }
        installGameTouchGuard(close)
        options.addView(close, LayoutParams(dp(88), dp(46)).apply { marginStart = dp(5) })
        controlsPanel.addView(options, LayoutParams(-1, -2))

        fullscreen.apply {
            isAllCaps = false; textSize = 12f
            minHeight = 0
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF168B83.toInt()); setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener { onFullscreen?.invoke() }
        }
        installGameTouchGuard(fullscreen)
        controlsPanel.addView(fullscreen, LayoutParams(-1, dp(40)).apply { topMargin = dp(4) })

        buildWolfControls()
        buildTetrisControls()
        controlsPanel.addView(wolfControls, LayoutParams(-1, -2))
        controlsPanel.addView(tetrisControls, LayoutParams(-1, -2))
        restart.text = label("Играть заново", "Play again")
        restart.isAllCaps = false
        restart.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF159A87.toInt())
        restart.setTextColor(0xFFFFFFFF.toInt())
        restart.setOnClickListener { ToyGameRuntime.restart() }
        installGameTouchGuard(restart)
        controlsPanel.addView(restart, LayoutParams(-1, dp(46)).apply { topMargin = dp(5) })
        restart.visibility = VISIBLE

        contentRow.addView(board, LayoutParams(-1, dp(300)))
        contentRow.addView(controlsPanel, LayoutParams(-1, -2))
        addView(contentRow, LayoutParams(-1, -2))
        addView(spiderPanel, LayoutParams(-1, dp(480)).apply { topMargin = dp(4) })

        sound.setOnClickListener { ToyGameRuntime.setSound(!(ToyGameRuntime.state.value?.soundEnabled ?: true)) }
        speed.setOnClickListener { ToyGameRuntime.setWolfSpeedMode(if ((ToyGameRuntime.state.value?.wolfSpeedMode ?: 0) == 0) 1 else 0) }
        pause.setOnClickListener { ToyGameRuntime.togglePause() }
        melody.setOnClickListener { ToyGameRuntime.cycleMelody() }
        listOf(sound, speed, pause, melody).forEach(::installGameTouchGuard)
    }

    private fun buildWolfControls() {
        wolfControls.orientation = VERTICAL
        wolfControls.gravity = Gravity.CENTER
        for (row in 0..1) {
            val line = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
            for (col in 0..1) {
                // Lane order matches the board coordinates: TL, BL, TR, BR.
                val lane = when {
                    row == 0 && col == 0 -> 0
                    row == 1 && col == 0 -> 1
                    row == 0 && col == 1 -> 2
                    else -> 3
                }
                val caption = when (lane) {
                    0 -> label("ВЕРХ-ЛЕВО", "TOP-LEFT")
                    1 -> label("НИЗ-ЛЕВО", "BOTTOM-LEFT")
                    2 -> label("ВЕРХ-ПРАВО", "TOP-RIGHT")
                    else -> label("НИЗ-ПРАВО", "BOTTOM-RIGHT")
                }
                val button = Button(context).apply {
                    tag = lane
                    text = caption; isAllCaps = false; textSize = 11f
                    backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF267D91.toInt())
                    setTextColor(0xFFFFFFFF.toInt())
                    setOnClickListener { ToyGameRuntime.move("lane:$lane") }
                }
                installGameTouchGuard(button)
                line.addView(button, LayoutParams(0, dp(48), 1f).apply { if (col > 0) marginStart = dp(6) })
            }
            wolfControls.addView(line, LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
    }

    private fun buildTetrisControls() {
        tetrisControls.orientation = VERTICAL
        val first = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        val second = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        fun control(parent: LinearLayout, caption: String, action: String, color: Int = 0xFF3478C8.toInt(), textSizeSp: Float = 20f) {
            val button = Button(context).apply {
                text = caption
                isAllCaps = false
                isSingleLine = true
                includeFontPadding = false
                textSize = textSizeSp
                minWidth = 0
                minHeight = dp(58)
                setPadding(dp(4), 0, dp(4), 0)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), 0x668FE3E0)
                }
                setTextColor(0xFFFFFFFF.toInt())
                setOnClickListener { if (action == "restart") ToyGameRuntime.restart() else ToyGameRuntime.move(action) }
            }
            installGameTouchGuard(button)
            parent.addView(button, LayoutParams(0, dp(58), 1f).apply { if (parent.childCount > 0) marginStart = dp(8) })
        }
        control(first, "◀", "left", textSizeSp = 25f)
        control(first, "▼", "down", 0xFF168B83.toInt(), 25f)
        control(first, "▶", "right", textSizeSp = 25f)
        control(second, label("ПОВОРОТ", "ROTATE"), "rotate", 0xFF368FA4.toInt(), 14f)
        control(second, label("СБРОС", "HARD DROP"), "drop", 0xFF42677A.toInt(), 14f)
        tetrisControls.addView(first, LayoutParams(-1, -2))
        tetrisControls.addView(second, LayoutParams(-1, -2).apply { topMargin = dp(5) })
    }

    fun bind(id: String, close: () -> Unit, fullscreen: Boolean = false, onFullscreen: (() -> Unit)? = null) {
        onClose = close; this.onFullscreen = onFullscreen
        if (id == "spider_solitaire") {
            scope?.cancel()
            scope = null
            title.visibility = GONE
            status.visibility = GONE
            contentRow.visibility = GONE
            spiderPanel.visibility = VISIBLE
            spiderPanel.layoutParams = LayoutParams(-1, if (fullscreen) 0 else dp(480), if (fullscreen) 1f else 0f).apply {
                topMargin = if (fullscreen) 0 else dp(4)
            }
            spiderPanel.bind(close, fullscreen) { this.onFullscreen?.invoke() }
            return
        }
        spiderPanel.visibility = GONE
        title.visibility = VISIBLE
        status.visibility = VISIBLE
        contentRow.visibility = VISIBLE
        gameId = if (id == "tetris") ToyGameId.TETRIS else ToyGameId.WOLF_EGGS
        setFullscreenMode(fullscreen)
        title.text = if (gameId == ToyGameId.TETRIS) label("ТЕТРИС · LCD", "TETRIS · LCD") else label("ВОЛК И ЯЙЦА · ЭЛЕКТРОНИКА", "WOLF AND EGGS · ELECTRONIKA")
        wolfControls.visibility = if (gameId == ToyGameId.WOLF_EGGS) VISIBLE else GONE
        tetrisControls.visibility = if (gameId == ToyGameId.TETRIS) VISIBLE else GONE
        melody.visibility = if (gameId == ToyGameId.TETRIS) VISIBLE else GONE
        speed.visibility = if (gameId == ToyGameId.WOLF_EGGS) VISIBLE else GONE
        post { if (width > 0 && height > 0) updateResponsiveLayout(width, height) }
        if (ToyGameRuntime.state.value?.gameId != gameId) ToyGameRuntime.start(context, gameId)
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { collector ->
            collector.launch {
                ToyGameRuntime.state.collect { snapshot ->
                    if (snapshot != null && snapshot.gameId == gameId) {
                        val statusText = if (gameId == ToyGameId.WOLF_EGGS) {
                            label("Уровень ${snapshot.level} · Счёт: ${snapshot.score} · Рекорд: ${snapshot.highScore}\nРазбито: ${snapshot.misses} · Жизни: ${(ToyGameEngine.MAX_MISSES - snapshot.misses).coerceAtLeast(0)}",
                                "Level ${snapshot.level} · Score: ${snapshot.score} · Best: ${snapshot.highScore}\nBroken: ${snapshot.misses} · Lives: ${(ToyGameEngine.MAX_MISSES - snapshot.misses).coerceAtLeast(0)}")
                        } else {
                            label("Счёт: ${snapshot.score} · Уровень: ${snapshot.level} · Линии: ${snapshot.lines} · Рекорд: ${snapshot.highScore}",
                                "Score: ${snapshot.score} · Level: ${snapshot.level} · Lines: ${snapshot.lines} · Best: ${snapshot.highScore}")
                        }
                        setTextIfChanged(status, statusText)
                        setTextIfChanged(sound, label(
                            if (snapshot.soundEnabled) "ЗВУК: ВКЛ" else "ЗВУК: ВЫКЛ",
                            if (snapshot.soundEnabled) "SOUND: ON" else "SOUND: OFF"
                        ))
                        setTextIfChanged(speed, if (snapshot.wolfSpeedMode == 0) label("МЕДЛЕННО", "SLOW") else label("БЫСТРО", "FAST"))
                        setEnabledIfChanged(speed, !snapshot.paused && !snapshot.gameOver)
                        setTextIfChanged(pause, label(if (snapshot.paused) "ПУСК" else "ПАУЗА", if (snapshot.paused) "RESUME" else "PAUSE"))
                        setTextIfChanged(melody, label("ТЕМА: ${melodyShortName(snapshot.melody)}", "TUNE: ${melodyShortName(snapshot.melody)}"))
                        setEnabledIfChanged(melody, snapshot.soundEnabled && !snapshot.paused && !snapshot.gameOver)
                        setEnabledIfChanged(pause, !snapshot.gameOver)
                        if (restart.visibility != VISIBLE) restart.visibility = VISIBLE
                        setTextIfChanged(restart, label("Начать заново", "Restart"))
                        setEnabledIfChanged(restart, true)
                        setEnabledIfChanged(sound, true)
                        if (gameId == ToyGameId.WOLF_EGGS) {
                            for (rowIndex in 0 until wolfControls.childCount) {
                                val row = wolfControls.getChildAt(rowIndex) as? LinearLayout ?: continue
                                for (buttonIndex in 0 until row.childCount) {
                                    val laneButton = row.getChildAt(buttonIndex) as? Button ?: continue
                                    val selected = (laneButton.tag as? Int) == snapshot.wolfLane
                                    if (laneButton.isSelected != selected) {
                                        laneButton.isSelected = selected
                                        laneButton.backgroundTintList = android.content.res.ColorStateList.valueOf(
                                            if (selected) 0xFF159A87.toInt() else 0xFF267D91.toInt()
                                        )
                                    }
                                    setEnabledIfChanged(laneButton, !snapshot.paused && !snapshot.gameOver)
                                }
                            }
                        } else {
                            for (rowIndex in 0 until tetrisControls.childCount) {
                                val row = tetrisControls.getChildAt(rowIndex) as? LinearLayout ?: continue
                                for (buttonIndex in 0 until row.childCount) {
                                    val control = row.getChildAt(buttonIndex)
                                    setEnabledIfChanged(control, !snapshot.paused && !snapshot.gameOver)
                                }
                            }
                        }
                        board.snapshot = snapshot
                    }
                }
            }
        }
    }

    /** Reflow the board and every control when the actual host changes orientation or size. */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) updateResponsiveLayout(w, h)
    }

    fun setFullscreenMode(fullscreen: Boolean) {
        fullscreenMode = fullscreen
        this.fullscreen.text = label(
            if (fullscreenMode) "Свернуть" else "На весь экран",
            if (fullscreenMode) "Minimize" else "Full screen"
        )
        this.fullscreen.visibility = if (fullscreenMode) GONE else VISIBLE
        contentRow.layoutParams = LayoutParams(-1, if (fullscreenMode) 0 else -2, if (fullscreenMode) 1f else 0f)
        requestLayout()
        updateResponsiveLayout(width, height)
    }

    private fun updateResponsiveLayout(hostWidth: Int, hostHeight: Int) {
        val landscape = if (hostWidth > 0 && hostHeight > 0) {
            hostWidth > hostHeight
        } else {
            resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
        }
        if (responsiveLandscape != landscape) {
            responsiveLandscape = landscape
            contentRow.orientation = if (landscape) HORIZONTAL else VERTICAL
            options.orientation = if (landscape) VERTICAL else HORIZONTAL
            options.gravity = if (landscape) Gravity.CENTER_HORIZONTAL else Gravity.CENTER
            title.textSize = if (landscape) 15f else 19f
            status.textSize = if (landscape) 11f else 13f
            status.maxLines = 2
            status.ellipsize = android.text.TextUtils.TruncateAt.END

            for (index in 0 until options.childCount) {
                val child = options.getChildAt(index)
                child.minimumWidth = 0
                child.minimumHeight = 0
                child.layoutParams = if (landscape) {
                    LayoutParams(-1, dp(26)).apply { topMargin = if (index == 0) 0 else dp(1) }
                } else if (index == options.childCount - 1) {
                    LayoutParams(dp(82), dp(44)).apply { marginStart = dp(4) }
                } else {
                    LayoutParams(0, dp(44), 1f).apply { marginStart = if (index == 0) 0 else dp(4) }
                }
            }

            // The compact chat card is operated by touch, so lane targets must be
            // comfortably larger than the Android minimum. Landscape keeps a
            // shorter target only where horizontal space is limited.
            val wolfButtonHeight = if (landscape) dp(44) else dp(54)
            for (rowIndex in 0 until wolfControls.childCount) {
                val row = wolfControls.getChildAt(rowIndex) as? LinearLayout ?: continue
                row.layoutParams = (row.layoutParams as LayoutParams).apply {
                    height = -2
                    topMargin = if (landscape) dp(1) else dp(2)
                }
                for (buttonIndex in 0 until row.childCount) {
                    val button = row.getChildAt(buttonIndex)
                    button.minimumHeight = wolfButtonHeight
                    button.layoutParams = (button.layoutParams as LayoutParams).apply { height = wolfButtonHeight }
                }
            }

            val tetrisButtonHeight = if (landscape) dp(36) else dp(54)
            for (rowIndex in 0 until tetrisControls.childCount) {
                val row = tetrisControls.getChildAt(rowIndex) as? LinearLayout ?: continue
                row.layoutParams = (row.layoutParams as LayoutParams).apply {
                    height = -2
                    topMargin = if (rowIndex == 0) 0 else dp(if (landscape) 3 else 5)
                }
                for (buttonIndex in 0 until row.childCount) {
                    val button = row.getChildAt(buttonIndex)
                    button.minimumHeight = 0
                    button.layoutParams = (button.layoutParams as LayoutParams).apply { height = tetrisButtonHeight }
                }
            }

            fullscreen.minimumHeight = 0
            fullscreen.layoutParams = LayoutParams(-1, dp(if (landscape) 30 else 44)).apply {
                topMargin = dp(if (landscape) 1 else 4)
            }
            restart.minimumHeight = 0
            restart.layoutParams = LayoutParams(-1, dp(if (landscape) 30 else 40)).apply {
                topMargin = dp(if (landscape) 1 else 3)
            }
        }

        contentRow.layoutParams = LayoutParams(-1, if (fullscreenMode) 0 else -2, if (fullscreenMode) 1f else 0f)
        controlsPanel.layoutParams = if (landscape) {
            LayoutParams(dp(156), if (fullscreenMode) -1 else -2).apply { marginStart = dp(5) }
        } else {
            LayoutParams(-1, -2)
        }

        val boardParams = board.layoutParams as LayoutParams
        if (landscape) {
            boardParams.width = 0
            boardParams.height = if (fullscreenMode) -1 else dp(250)
            boardParams.weight = 1f
        } else {
            boardParams.width = -1
            boardParams.weight = 0f
            val target = if (fullscreenMode && hostHeight > 0) {
                val panelWidth = (hostWidth - paddingLeft - paddingRight).coerceAtLeast(dp(120))
                controlsPanel.measure(
                    View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(hostHeight, View.MeasureSpec.AT_MOST)
                )
                val fixedUi = title.measuredHeight + status.measuredHeight +
                    controlsPanel.measuredHeight + paddingTop + paddingBottom
                // In fullscreen portrait, use the actual remaining screen height.
                // Capping this by the phone width left a large unused strip below the game.
                (hostHeight - fixedUi).coerceAtLeast(dp(190))
            } else {
                (hostWidth * if (gameId == ToyGameId.TETRIS) 0.88f else 0.92f)
                    .toInt().coerceIn(dp(230), dp(if (gameId == ToyGameId.WOLF_EGGS) 440 else 390))
            }
            boardParams.height = target
        }
        board.layoutParams = boardParams
        boardTargetHeight = boardParams.height.takeIf { it > 0 } ?: dp(300)
        contentRow.requestLayout()
    }

    fun dispose() {
        // A detach can happen at the exact end of a window animation. Snap to
        // the intended final size so the subsequent rebind cannot restart it.
        board.layoutParams = board.layoutParams.apply { height = boardTargetHeight }
        scope?.cancel()
        scope = null
        onClose = null
        onFullscreen = null
        board.snapshot = null
    }

    override fun onDetachedFromWindow() {
        dispose()
        super.onDetachedFromWindow()
    }
    /**
     * Game cards live inside a scrolling RecyclerView. Keep the parent from
     * stealing a control gesture after ACTION_DOWN (small finger movement can
     * otherwise turn a button tap into a chat-list scroll and cancel the click).
     * Returning false preserves the normal Button click/pressed-state handling.
     */
    private fun installGameTouchGuard(view: View) {
        view.isClickable = true
        view.isFocusable = true
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_MOVE -> touched.parent?.requestDisallowInterceptTouchEvent(true)
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> touched.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    }

    private fun setEnabledIfChanged(view: View, enabled: Boolean) {
        if (view.isEnabled != enabled) view.isEnabled = enabled
    }

    private fun setTextIfChanged(view: TextView, text: CharSequence) {
        if (view.text != text) view.text = text
    }

    private fun melodyShortName(id: String) = when (id) {
        "calm" -> label("МЯГК.", "SOFT")
        "retro" -> "8-BIT"
        else -> label("АРК.", "ARCADE")
    }
    private fun label(ru: String, en: String) = if (AppLanguage.current(context) == "en") en else ru
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

/** Canvas-only retro graphics. No Surface, bitmap placeholders or external assets. */
private class ToyBoardView(context: Context) : View(context) {
    var snapshot: ToyGameSnapshot? = null
        set(value) {
            if (field == value) return
            field = value
            postInvalidateOnAnimation()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }

    // Use the window's normal hardware-accelerated Canvas path. Do not pin this
    // frequently changing board to an extra off-screen hardware layer: invalidation
    // is scheduled on vsync and the window renderer already buffers each frame.
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val state = snapshot ?: return
        if (state.gameId == ToyGameId.WOLF_EGGS) drawWolfScene(canvas, state) else drawTetrisScreen(canvas, state)
        if (state.paused || state.gameOver) {
            p.shader = null
            p.style = Paint.Style.FILL
            p.color = if (state.gameOver) 0xCC071521.toInt() else 0x99071521.toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)

            val english = AppLanguage.current(context) == "en"
            val headline = when {
                state.gameOver && english -> "GAME OVER"
                state.gameOver -> "КОНЕЦ ИГРЫ"
                english -> "PAUSED"
                else -> "ПАУЗА"
            }
            val maxTextWidth = width * .90f
            p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            p.textAlign = Paint.Align.CENTER
            p.textSize = minOf(width * .075f, height * .13f)
            if (p.measureText(headline) > maxTextWidth) p.textSize *= maxTextWidth / p.measureText(headline)

            val panel = RectF(width * .055f, height * .34f, width * .945f, height * .66f)
            p.color = 0xDD102B40.toInt()
            canvas.drawRoundRect(panel, height * .035f, height * .035f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = maxOf(2f, minOf(width, height) * .006f)
            p.color = 0xFF79C7C3.toInt()
            canvas.drawRoundRect(panel, height * .035f, height * .035f, p)

            p.style = Paint.Style.STROKE
            p.strokeWidth = maxOf(2.5f, minOf(width, height) * .009f)
            p.strokeJoin = Paint.Join.ROUND
            p.color = 0xFF071521.toInt()
            canvas.drawText(headline, width / 2f, height * .475f, p)
            p.style = Paint.Style.FILL
            p.color = if (state.gameOver) 0xFFFFE08A.toInt() else 0xFFEAF6F4.toInt()
            canvas.drawText(headline, width / 2f, height * .475f, p)

            if (state.gameOver) {
                val prompt = if (english) "PRESS RESTART" else "НАЖМИТЕ «НАЧАТЬ ЗАНОВО»"
                p.textSize = minOf(width * .034f, height * .065f)
                if (p.measureText(prompt) > maxTextWidth) p.textSize *= maxTextWidth / p.measureText(prompt)
                p.style = Paint.Style.STROKE
                p.strokeWidth = maxOf(1.5f, minOf(width, height) * .004f)
                p.color = 0xFF071521.toInt()
                canvas.drawText(prompt, width / 2f, height * .565f, p)
                p.style = Paint.Style.FILL
                p.color = 0xFFFFFFFF.toInt()
                canvas.drawText(prompt, width / 2f, height * .565f, p)
            }
            p.style = Paint.Style.FILL
            p.shader = null
        }
    }

    private fun drawWolfScene(c: Canvas, s: ToyGameSnapshot) {
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

        // Draw into a stable portrait/landscape design viewport. Uniform scaling
        // preserves the wolf, hens and trough proportions after rotation/resizing.
        val landscape = viewW > viewH
        val designW = if (landscape) 1500f else 750f
        val designH = 1000f
        val scale = minOf(viewW / designW, viewH / designH)
        val offsetX = (viewW - designW * scale) / 2f
        val offsetY = (viewH - designH * scale) / 2f
        c.save()
        c.translate(offsetX, offsetY)
        c.scale(scale, scale)

        val w = designW
        val h = designH
        val unit = 1000f
        c.drawColor(0xFF10263F.toInt())
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF1D465B.toInt(), 0xFF183B51.toInt(), 0xFF102A40.toInt()),
            null, Shader.TileMode.CLAMP
        )
        val field = RectF(w * .025f, h * .025f, w * .975f, h * .975f)
        c.drawRoundRect(field, unit * .045f, unit * .045f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = unit * .008f
        p.color = 0xFF6B9EA8.toInt()
        c.drawRoundRect(field, unit * .045f, unit * .045f, p)
        p.style = Paint.Style.FILL

        // Inset hens from the frame so combs, beaks and feet remain fully visible.
        val cornerX = floatArrayOf(.135f, .135f, .865f, .865f)
        val cornerY = floatArrayOf(.145f, .855f, .145f, .855f)
        // Catch points sit slightly inward from the chute mouths, keeping the
        // wolf visually centered in the four gaps between the wooden channels.
        val catchX = floatArrayOf(.32f, .32f, .68f, .68f)
        val catchY = floatArrayOf(.32f, .68f, .32f, .68f)
        val selectedLane = s.wolfLane.coerceIn(0, 3)

        for (lane in 0..3) {
            val x1 = w * cornerX[lane]
            val y1 = h * cornerY[lane]
            val x2 = w * catchX[lane]
            val y2 = h * catchY[lane]
            drawChute(
                c, x1, y1, unit * .19f,
                if (cornerX[lane] < .5f) 1f else -1f,
                if (cornerY[lane] < .5f) 1f else -1f
            )
            drawChicken(c, x1, y1, unit * .068f)
            s.eggs.filter { it.lane == lane }.forEach { egg ->
                val progress = (egg.row / 10f).coerceIn(0f, 1f)
                drawEgg(c, x1 + (x2 - x1) * progress, y1 + (y2 - y1) * progress, unit * .028f)
            }
        }

        // The wolf artwork has a slightly heavier muzzle/tail on opposite sides;
        // compensate its visual mass so the body, not just its origin, is centered.
        val wolfX = w * catchX[selectedLane] - unit * .008f
        val wolfY = h * catchY[selectedLane] - unit * .012f
        p.color = 0x6639A99E.toInt()
        c.drawCircle(wolfX, wolfY + unit * .012f, unit * .084f, p)
        p.color = 0xFF2B6F78.toInt()
        c.drawCircle(wolfX, wolfY, unit * .080f, p)
        p.color = 0xFF83C9C2.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = unit * .008f
        c.drawCircle(wolfX, wolfY, unit * .080f, p)
        p.style = Paint.Style.FILL
        drawWolf(c, wolfX, wolfY + h * .018f, unit * .12f)

        p.color = 0xFFFFFFFF.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = minOf(h * .045f, w * .055f)
        val hud = if (AppLanguage.current(context) == "en") {
            "EGGS: ${s.score / 10}  ·  MISSES: ${s.misses}/3"
        } else {
            "ЯЙЦА: ${s.score / 10}  ·  ПРОМАХИ: ${s.misses}/3"
        }
        c.drawText(hud, w * .5f, h * .965f, p)
        c.restore()
    }

    private fun drawChicken(c: Canvas, x: Float, y: Float, r: Float) {
        val body = RectF(x-r*.62f,y-r*.42f,x+r*.62f,y+r*.48f)
        val wing = RectF(x-r*.2f,y-r*.32f,x+r*.72f,y+r*.46f)
        p.color = 0xFF263D4A.toInt()
        c.drawOval(RectF(body.left, body.top + r*.035f, body.right, body.bottom + r*.035f), p)
        p.shader = LinearGradient(x, body.top, x, body.bottom,
            intArrayOf(0xFFFFFDF3.toInt(), 0xFFE7D8B8.toInt()), null, Shader.TileMode.CLAMP)
        c.drawOval(body, p)
        p.shader = null
        p.color = 0xFF526B73.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = r*.08f
        c.drawOval(body, p)
        p.style = Paint.Style.FILL
        p.color = 0xFFF4E8CD.toInt()
        c.drawOval(wing, p)
        p.color = 0xFF526B73.toInt()
        p.style = Paint.Style.STROKE
        c.drawOval(wing, p)
        p.style = Paint.Style.FILL

        val comb = Path().apply { moveTo(x-r*.12f,y-r*.34f); lineTo(x-r*.22f,y-r*.72f); lineTo(x+r*.02f,y-r*.53f); lineTo(x+r*.2f,y-r*.75f); lineTo(x+r*.32f,y-r*.3f); close() }
        p.color = 0xFFD94C4A.toInt()
        c.drawPath(comb,p)
        p.color = 0xFF743D46.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.08f
        c.drawPath(comb,p); p.style = Paint.Style.FILL
        val beak = Path().apply { moveTo(x+r*.5f,y-r*.08f); lineTo(x+r*.98f,y+r*.02f); lineTo(x+r*.48f,y+r*.2f); close() }
        p.color = 0xFFE8A642.toInt()
        c.drawPath(beak,p)
        p.color = 0xFF704C38.toInt()
        p.style = Paint.Style.STROKE; c.drawPath(beak,p); p.style = Paint.Style.FILL
        p.color = 0xFF202A32.toInt(); c.drawCircle(x+r*.27f,y-r*.1f,r*.06f,p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(x+r*.285f,y-r*.12f,r*.018f,p)
        p.color = 0xFFB9782F.toInt()
        p.strokeWidth = r*.055f
        c.drawLine(x-r*.18f,y+r*.42f,x-r*.22f,y+r*.68f,p)
        c.drawLine(x+r*.18f,y+r*.42f,x+r*.22f,y+r*.68f,p)
    }

    private fun drawChute(c: Canvas, x: Float, y: Float, span: Float, inwardX: Float, inwardY: Float) {
        // Deep wooden trough: shaded bed, raised side walls and bright inner lips.
        val startX = x + inwardX * span * .12f
        val startY = y + inwardY * span * .12f
        val endX = x + inwardX * span * .88f
        val endY = y + inwardY * span * .88f
        val sideX = -inwardY * span * .115f
        val sideY = inwardX * span * .115f

        p.strokeCap = Paint.Cap.ROUND
        p.color = 0xFF091A25.toInt()
        p.strokeWidth = span * .205f
        c.drawLine(startX, startY, endX, endY, p)

        p.shader = LinearGradient(startX, startY, endX, endY,
            intArrayOf(0xFFE4B879.toInt(), 0xFFB87942.toInt(), 0xFF754323.toInt()),
            null, Shader.TileMode.CLAMP)
        p.strokeWidth = span * .17f
        c.drawLine(startX, startY, endX, endY, p)
        p.shader = null

        // Raised outer rails create a visible U-shaped channel around the egg path.
        p.color = 0xFF63391F.toInt()
        p.strokeWidth = span * .052f
        c.drawLine(startX + sideX, startY + sideY, endX + sideX, endY + sideY, p)
        c.drawLine(startX - sideX, startY - sideY, endX - sideX, endY - sideY, p)
        p.color = 0xFFFFD99A.toInt()
        p.strokeWidth = span * .018f
        c.drawLine(startX + sideX * .72f, startY + sideY * .72f, endX + sideX * .72f, endY + sideY * .72f, p)
        p.color = 0xFF9A5A2E.toInt()
        c.drawLine(startX - sideX * .72f, startY - sideY * .72f, endX - sideX * .72f, endY - sideY * .72f, p)

        // Inner channel remains lighter than the rails, reading as a hollow trough.
        p.color = 0xFF8A542F.toInt()
        p.strokeWidth = span * .075f
        c.drawLine(startX, startY, endX, endY, p)
        p.color = 0xFFDDA66A.toInt()
        p.strokeWidth = span * .026f
        c.drawLine(startX, startY, endX, endY, p)
        p.strokeCap = Paint.Cap.BUTT
    }

    private fun drawEgg(c: Canvas, x: Float, y: Float, r: Float) {
        val egg = RectF(x-r*.7f,y-r,x+r*.7f,y+r)
        p.color = 0x66071320
        c.drawOval(RectF(egg.left, egg.top + r*.12f, egg.right, egg.bottom + r*.12f), p)
        p.shader = LinearGradient(egg.left, egg.top, egg.right, egg.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFE9B7.toInt(), 0xFFD6A85D.toInt()),
            null, Shader.TileMode.CLAMP)
        c.drawOval(egg,p)
        p.shader = null
        p.color = 0xFF704C38.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = r*.21f
        c.drawOval(egg,p)
        p.style = Paint.Style.FILL
        p.color = 0xFFFFFFFF.toInt()
        c.drawOval(RectF(x-r*.28f,y-r*.55f,x-r*.02f,y-r*.2f),p)
    }

    private fun drawWolf(c: Canvas, x: Float, y: Float, r: Float) {
        // Tail and rear legs are drawn first so the complete body silhouette
        // remains readable while the wolf moves between all four catch points.
        p.color = 0xFF59636B.toInt()
        val tail = Path().apply {
            moveTo(x-r*.52f, y+r*.02f)
            cubicTo(x-r*1.35f, y-r*.42f, x-r*1.38f, y+r*.36f, x-r*.68f, y+r*.34f)
            cubicTo(x-r*.90f, y+r*.14f, x-r*.78f, y+r*.04f, x-r*.52f, y+r*.02f)
            close()
        }
        c.drawPath(tail, p)
        p.color = 0xFF78828A.toInt()
        val rearLeft = Path().apply {
            moveTo(x-r*.38f, y+r*.25f)
            cubicTo(x-r*.48f, y+r*.52f, x-r*.48f, y+r*.70f, x-r*.52f, y+r*.82f)
        }
        val rearRight = Path().apply {
            moveTo(x+r*.30f, y+r*.24f)
            cubicTo(x+r*.48f, y+r*.47f, x+r*.43f, y+r*.70f, x+r*.48f, y+r*.82f)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = r*.24f
        p.strokeCap = Paint.Cap.ROUND
        c.drawPath(rearLeft, p)
        c.drawPath(rearRight, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF343B41.toInt()
        c.drawOval(RectF(x-r*.70f, y+r*.72f, x-r*.30f, y+r*.94f), p)
        c.drawOval(RectF(x+r*.28f, y+r*.72f, x+r*.68f, y+r*.94f), p)

        // Torso, shoulder and chest form one continuous body rather than a
        // floating head above a detached basket.
        val torso = RectF(x-r*.70f, y-r*.34f, x+r*.57f, y+r*.58f)
        p.shader = LinearGradient(x-r, torso.top, x+r, torso.bottom,
            intArrayOf(0xFF9AA6AE.toInt(), 0xFF53616C.toInt()), null, Shader.TileMode.CLAMP)
        c.drawOval(torso, p)
        p.shader = null
        p.color = 0xFF273B49.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.05f
        c.drawOval(torso, p)
        p.style = Paint.Style.FILL
        p.color = 0xFFC5CDD0.toInt()
        c.drawOval(RectF(x-r*.37f, y-r*.20f, x+r*.34f, y+r*.49f), p)
        p.color = 0xFF65747D.toInt()
        c.drawOval(RectF(x-r*.18f, y+r*.02f, x+r*.42f, y+r*.48f), p)

        // Head, two pointed ears, muzzle, eye and nose.
        p.color = 0xFF69737B.toInt()
        val head = Path().apply {
            moveTo(x-r*.43f, y-r*.30f)
            lineTo(x-r*.57f, y-r*1.12f)
            lineTo(x-r*.12f, y-r*.72f)
            lineTo(x+r*.18f, y-r*1.08f)
            lineTo(x+r*.42f, y-r*.38f)
            cubicTo(x+r*.55f, y-r*.08f, x+r*.18f, y+r*.12f, x-r*.25f, y+r*.02f)
            close()
        }
        c.drawPath(head, p)
        p.color = 0xFF273B49.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.05f
        c.drawPath(head, p)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(x-r*.4f, y-r, x+r*.4f, y,
            intArrayOf(0xFFB9C2C7.toInt(), 0xFF687780.toInt()), null, Shader.TileMode.CLAMP)
        c.drawOval(RectF(x-r*.40f, y-r*.70f, x+r*.48f, y+r*.20f), p)
        p.shader = null
        p.color = 0xFF273B49.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.05f
        c.drawOval(RectF(x-r*.40f, y-r*.70f, x+r*.48f, y+r*.20f), p)
        p.style = Paint.Style.FILL
        p.color = 0xFF434B52.toInt()
        val innerEarLeft = Path().apply {
            moveTo(x-r*.48f, y-r*.47f); lineTo(x-r*.53f, y-r*.99f); lineTo(x-r*.22f, y-r*.63f); close()
        }
        val innerEarRight = Path().apply {
            moveTo(x+r*.12f, y-r*.48f); lineTo(x+r*.18f, y-r*.94f); lineTo(x+r*.34f, y-r*.53f); close()
        }
        c.drawPath(innerEarLeft, p)
        c.drawPath(innerEarRight, p)
        p.color = 0xFFE6E2D9.toInt()
        c.drawOval(RectF(x+r*.02f, y-r*.22f, x+r*.78f, y+r*.17f), p)
        p.color = 0xFF20252A.toInt()
        c.drawCircle(x+r*.17f, y-r*.43f, r*.055f, p)
        c.drawCircle(x+r*.76f, y-r*.05f, r*.075f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x+r*.19f, y-r*.45f, r*.018f, p)

        // Draw the basket first; forearms and paws are layered over its rim.
        drawBasket(c, x, y+r*.39f, r*.50f)
        // Both front legs bend forward and down to the basket rim.
        p.color = 0xFF657079.toInt()
        val frontLeft = Path().apply {
            moveTo(x-r*.38f, y-r*.02f)
            cubicTo(x-r*.62f, y+r*.19f, x-r*.48f, y+r*.39f, x-r*.20f, y+r*.43f)
        }
        val frontRight = Path().apply {
            moveTo(x+r*.30f, y-r*.02f)
            cubicTo(x+r*.57f, y+r*.18f, x+r*.43f, y+r*.39f, x+r*.18f, y+r*.43f)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = r*.19f
        p.strokeCap = Paint.Cap.ROUND
        c.drawPath(frontLeft, p)
        c.drawPath(frontRight, p)
        p.style = Paint.Style.FILL

        // The basket is behind the forearms; both paws visibly hold its rim.
        p.color = 0xFFB7BEC2.toInt()
        c.drawCircle(x-r*.19f, y+r*.43f, r*.105f, p)
        c.drawCircle(x+r*.19f, y+r*.43f, r*.105f, p)
        p.color = 0xFFE0E5E7.toInt()
        c.drawCircle(x-r*.19f, y+r*.43f, r*.068f, p)
        c.drawCircle(x+r*.19f, y+r*.43f, r*.068f, p)
    }

    private fun drawBasket(c: Canvas, x: Float, y: Float, r: Float) {
        val basket = Path().apply { moveTo(x-r*.82f,y+r*.08f); lineTo(x+r*.82f,y+r*.08f); lineTo(x+r*.58f,y+r*.72f); lineTo(x-r*.58f,y+r*.72f); close() }
        p.color = 0xFF273B49.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.10f
        c.drawPath(basket,p)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(x, y, x, y+r*.72f,
            intArrayOf(0xFFD99A4C.toInt(), 0xFF8B4F27.toInt()), null, Shader.TileMode.CLAMP)
        c.drawPath(basket,p)
        p.shader = null
        p.color = 0xFF4C342A.toInt()
        p.style = Paint.Style.STROKE; p.strokeWidth = r*.045f
        c.drawPath(basket,p)
        p.color = 0xFFFFD18A.toInt(); p.strokeWidth = r*.09f
        c.drawArc(RectF(x-r*.62f,y-r*.15f,x+r*.62f,y+r*.62f),180f,180f,false,p)
        for (i in -2..2) c.drawLine(x+i*r*.22f,y+r*.17f,x+i*r*.17f,y+r*.65f,p)
        p.style = Paint.Style.FILL
    }

    private fun drawTetrisScreen(c: Canvas, s: ToyGameSnapshot) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(0xFF07151B.toInt())
        p.color = 0xFF16343A.toInt()
        c.drawRoundRect(RectF(4f, 4f, w - 4f, h - 4f), 12f, 12f, p)
        p.color = 0xFF91B7A2.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 2f
        c.drawRoundRect(RectF(10f, 10f, w - 10f, h - 10f), 8f, 8f, p)
        p.style = Paint.Style.FILL

        // The playfield occupies about 70% of the card width. Slightly wider
        // cells in the compact chat card prevent the stats column splitting the screen.
        val cellWidth = w * .070f
        val cellHeight = h / 20.5f
        val left = w * .035f
        val top = (h - cellHeight * 20f) / 2f
        val boardRight = left + cellWidth * 10f
        p.color = 0xFF0A2025.toInt()
        c.drawRect(left, top, boardRight, top + cellHeight * 20f, p)
        for (row in 0 until 20) for (col in 0 until 10) {
            val value = s.board[row][col]
            val rect = RectF(left + col * cellWidth + 1f, top + row * cellHeight + 1f,
                left + (col + 1) * cellWidth - 1f, top + (row + 1) * cellHeight - 1f)
            if (value == 0) {
                p.color = 0xFF15343A.toInt()
                c.drawRect(rect, p)
            } else drawBlock(c, rect, value - 1)
        }
        s.activeCells.forEach { pos ->
            if (pos.y in 0..19 && pos.x in 0..9) {
                drawBlock(c, RectF(left + pos.x * cellWidth + 1f, top + pos.y * cellHeight + 1f,
                    left + (pos.x + 1) * cellWidth - 1f, top + (pos.y + 1) * cellHeight - 1f), s.activeShape)
            }
        }
        p.color = 0xFF5C9B83.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = 3f
        c.drawRect(left - 2f, top - 2f, boardRight + 2f, top + cellHeight * 20f + 2f, p)
        p.style = Paint.Style.FILL

        val sideX = boardRight + w * .025f
        val sideRight = w - w * .035f
        p.color = 0xFFB7E5C6.toInt()
        p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = minOf(h * .032f, w * .027f)
        val english = AppLanguage.current(context) == "en"
        c.drawText(if (english) "NEXT" else "СЛЕД.", sideX, top + cellHeight * 1.15f, p)

        // Fixed preview viewport. Normalize each piece's origin and center its bounds.
        val previewBox = RectF(sideX, top + cellHeight * 1.45f, sideRight, top + cellHeight * 6.15f)
        p.color = 0xFF0D252B.toInt()
        c.drawRoundRect(previewBox, 8f, 8f, p)
        p.color = 0xFF5C9B83.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        c.drawRoundRect(previewBox, 8f, 8f, p)
        p.style = Paint.Style.FILL

        val nextCells = ToyGameEngine.SHAPES[s.nextShape]
        val minCellX = nextCells.minOf { it.first }
        val maxCellX = nextCells.maxOf { it.first }
        val minCellY = nextCells.minOf { it.second }
        val maxCellY = nextCells.maxOf { it.second }
        val shapeColumns = maxCellX - minCellX + 1
        val shapeRows = maxCellY - minCellY + 1
        val previewPadding = minOf(w, h) * .018f
        val previewCell = minOf(
            (previewBox.width() - previewPadding * 2f) / shapeColumns,
            (previewBox.height() - previewPadding * 2f) / shapeRows
        ).coerceAtLeast(1f)
        val shapeWidth = shapeColumns * previewCell
        val shapeHeight = shapeRows * previewCell
        val previewLeft = previewBox.centerX() - shapeWidth / 2f
        val previewTop = previewBox.centerY() - shapeHeight / 2f
        c.save()
        c.clipRect(previewBox)
        nextCells.forEach { (sx, sy) ->
            val cellLeft = previewLeft + (sx - minCellX) * previewCell
            val cellTop = previewTop + (sy - minCellY) * previewCell
            drawBlock(c, RectF(cellLeft + 1f, cellTop + 1f,
                cellLeft + previewCell - 2f, cellTop + previewCell - 2f), s.nextShape)
        }
        c.restore()

        p.color = 0xFFB7E5C6.toInt()
        p.textSize = minOf(h * .029f, w * .024f)
        val infoY = top + cellHeight * 7f
        c.drawText(if (english) "SCORE" else "СЧЁТ", sideX, infoY, p)
        c.drawText(s.score.toString(), sideX, infoY + cellHeight, p)
        c.drawText(if (english) "LEVEL" else "УРОВ.", sideX, infoY + cellHeight * 3f, p)
        c.drawText(s.level.toString(), sideX, infoY + cellHeight * 4f, p)
        c.drawText(if (english) "LINES" else "ЛИНИИ", sideX, infoY + cellHeight * 6f, p)
        c.drawText(s.lines.toString(), sideX, infoY + cellHeight * 7f, p)
    }

    private fun drawBlock(c: Canvas, rect: RectF, shape: Int) {
        p.color = BLOCK_COLORS[shape % BLOCK_COLORS.size]; c.drawRoundRect(rect,3f,3f,p)
        p.color = 0x99FFFFFF.toInt(); c.drawLine(rect.left+2f,rect.top+2f,rect.right-2f,rect.top+2f,p)
        p.color = 0x66000000; c.drawLine(rect.left+2f,rect.bottom-2f,rect.right-2f,rect.bottom-2f,p)
    }
    companion object {
        private val BLOCK_COLORS = intArrayOf(0xFF38C9E8.toInt(),0xFFF4D35E.toInt(),0xFFE76F51.toInt(),0xFF58C98D.toInt(),0xFF9B8CFF.toInt(),0xFFFFA94D.toInt(),0xFF69A7FF.toInt())
    }
}

