package com.ivan.ai.plugins.toys

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private data class SpiderCard(val rank: Int, val suit: Int, val faceUp: Boolean = true)
private data class SpiderState(
    val columns: List<List<SpiderCard>>,
    val stock: List<SpiderCard>,
    val completed: Int,
    val moves: Int,
    val difficulty: Int,
    val selectedColumn: Int = -1,
    val selectedIndex: Int = -1,
    val hintFrom: Int = -1,
    val hintTo: Int = -1
)

/** Spider Solitaire is an additional game inside the existing Toys plugin. */
class SpiderSolitaireCardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val board = SpiderBoardView(context)
    private val score = TextView(context)
    private val history = ArrayDeque<SpiderState>()
    private val difficultyButtons = mutableListOf<Button>()
    private val actionButtons = mutableListOf<Button>()
    private lateinit var headerRow: LinearLayout
    private lateinit var difficultyRow: LinearLayout
    private lateinit var hintButton: Button
    private var landscapeLayout = false
    private var state: SpiderState = newDeal(1)
    private var onClose: (() -> Unit)? = null
    private var onFullscreen: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF10263F.toInt(), 0xFF1B3E5A.toInt(), 0xFF132D43.toInt())
        ).apply { cornerRadius = dp(15).toFloat() }
        // The fullscreen host supplies the single game title; keep this panel compact.
        score.textSize = 11f
        score.setTextColor(0xFFE3F2F7.toInt())
        score.maxLines = 2
        score.minWidth = 0
        score.includeFontPadding = false
        score.ellipsize = android.text.TextUtils.TruncateAt.END
        headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        headerRow.addView(score, LayoutParams(0, dp(38), 1f))
        hintButton = makeButton(label("Подсказка", "Hint")).apply {
            textSize = 10f
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { showHint() }
        }
        headerRow.addView(hintButton, LayoutParams(dp(88), dp(26)))
        addView(headerRow, LayoutParams(-1, dp(38)))

        difficultyRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = android.view.Gravity.CENTER
            clipChildren = false
            clipToPadding = false
        }
        listOf(1 to label("1 масть", "1 suit"), 2 to label("2 масти", "2 suits"), 4 to label("4 масти", "4 suits")).forEach { (suits, caption) ->
            val b = makeButton(caption).apply {
                // Text size is fitted to the measured width after each configuration change.
                setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
            }
            difficultyButtons += b
            b.gravity = android.view.Gravity.CENTER
            b.includeFontPadding = false
            b.minimumHeight = dp(40)
            b.maxLines = 1
            b.isSingleLine = true
            b.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) configureDifficultyButton(b)
            }
            difficultyRow.addView(b, LayoutParams(0, dp(40), 1f).apply { marginStart = if (childCount == 0) 0 else dp(3) })
            b.setOnClickListener { if (state.difficulty != suits) newGame(suits) }
        }
        addView(difficultyRow, LayoutParams(-1, dp(42)))

        board.state = state
        addView(board, LayoutParams(-1, 0, 1f))

        val actionRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        addAction(actionRow, label("Отмена", "Undo")) { undo() }
        addAction(actionRow, label("Добор 10 карт", "Deal 10 cards")) { dealStock() }
        addAction(actionRow, label("Новая партия", "New game")) { newGame(state.difficulty) }
        addView(actionRow, LayoutParams(-1, dp(38)).apply { topMargin = dp(2) })
        render()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val useLandscapeLayout = w > h && w > 0 && h > 0
        if (!::headerRow.isInitialized || landscapeLayout == useLandscapeLayout) return
        landscapeLayout = useLandscapeLayout
        val compactLabels = listOf("1", "2", "4")
        difficultyButtons.forEachIndexed { index, button ->
            button.text = if (landscapeLayout) compactLabels[index] else
                listOf(label("1 масть", "1 suit"), label("2 масти", "2 suits"), label("4 масти", "4 suits"))[index]
            configureDifficultyButton(button)
        }
        (difficultyRow.parent as? LinearLayout)?.removeView(difficultyRow)
        if (landscapeLayout) {
            difficultyRow.layoutParams = LayoutParams(dp(108), dp(24))
            headerRow.addView(difficultyRow, 0, LayoutParams(dp(108), dp(24)))
            headerRow.layoutParams = LayoutParams(-1, dp(26))
            score.maxLines = 1
            score.textSize = 9f
            score.layoutParams = LayoutParams(0, dp(26), 1f)
            hintButton.layoutParams = LayoutParams(dp(62), dp(24))
            setPadding(dp(3), dp(1), dp(3), dp(1))
        } else {
            headerRow.removeView(difficultyRow)
            addView(difficultyRow, 1, LayoutParams(-1, dp(42)))
            headerRow.layoutParams = LayoutParams(-1, dp(38))
            score.maxLines = 2
            score.textSize = 10f
            score.layoutParams = LayoutParams(0, dp(38), 1f)
            hintButton.layoutParams = LayoutParams(dp(88), dp(30))
            difficultyRow.layoutParams = LayoutParams(-1, dp(42))
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        requestLayout()
        board.postInvalidateOnAnimation()
    }

    private fun configureDifficultyButton(button: Button) {
        button.maxLines = 1
        button.isSingleLine = true
        button.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
        button.setPadding(dp(1), 0, dp(1), 0)
        if (landscapeLayout) {
            button.textSize = 9f
        } else {
            // Wait until the parent has restored the portrait row width. Autosize can
            // retain a stale size across a detach/re-add during display rotation.
            button.post {
                if (button.parent == difficultyRow && !landscapeLayout && button.width > 0) {
                    button.textSize = 12f
                    val available = (button.width - button.paddingLeft - button.paddingRight).toFloat()
                    val measured = button.paint.measureText(button.text.toString())
                    if (measured > available && measured > 0f) {
                        val fittedSp = (12f * available / measured).coerceIn(7f, 12f)
                        button.textSize = fittedSp
                    }
                    button.invalidate()
                }
            }
        }
        button.invalidate()
    }

    private fun makeButton(caption: String) = Button(context).apply {
        text = caption
        isAllCaps = false
        isSingleLine = true
        textSize = 11f
        minWidth = 0
        setPadding(dp(2), 0, dp(2), 0)
        setTextColor(0xFFFFFFFF.toInt())
        backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF267D91.toInt())
    }

    private fun addAction(row: LinearLayout, caption: String, action: () -> Unit) {
        val button = makeButton(caption)
        actionButtons += button
        button.textSize = 10f
        button.setOnClickListener { action() }
        row.addView(button, LayoutParams(0, dp(36), 1f).apply {
            marginStart = if (row.childCount == 0) 0 else dp(3)
        })
    }

    fun bind(close: () -> Unit, isFullscreen: Boolean, fullscreen: (() -> Unit)?) {
        onClose = close
        onFullscreen = fullscreen
        // Fullscreen collapse is owned by the single host top bar; no duplicate control here.
    }

    private fun newGame(suits: Int = state.difficulty) {
        history.clear()
        state = newDeal(suits)
        render()
    }

    private fun dealStock() {
        if (state.stock.size < 10 || state.columns.any { it.isEmpty() } || state.completed == 8) return
        saveUndo()
        val stock = state.stock.toMutableList()
        val columns = state.columns.map { it.toMutableList() }
        repeat(10) { column -> columns[column].add(stock.removeAt(stock.lastIndex).copy(faceUp = true)) }
        state = state.copy(columns = columns, stock = stock, moves = state.moves + 1,
            selectedColumn = -1, selectedIndex = -1, hintFrom = -1, hintTo = -1)
        removeCompletedRuns()
        render()
    }

    private fun undo() {
        if (history.isEmpty()) return
        state = history.removeLast()
        render()
    }

    private fun saveUndo() {
        history.addLast(state.copy(columns = state.columns.map { it.toList() }, stock = state.stock.toList()))
        while (history.size > 150) history.removeFirst()
    }

    private fun selectOrMove(column: Int, cardIndex: Int) {
        if (column !in 0..9) return
        val source = state.selectedColumn
        if (source < 0) {
            if (cardIndex !in state.columns[column].indices || !state.columns[column][cardIndex].faceUp) return
            if (!isMovableRun(state.columns[column], cardIndex)) return
            state = state.copy(selectedColumn = column, selectedIndex = cardIndex, hintFrom = -1, hintTo = -1)
            board.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            render()
            return
        }
        if (source == column) {
            if (cardIndex == state.selectedIndex) {
                state = state.copy(selectedColumn = -1, selectedIndex = -1)
            } else if (cardIndex in state.columns[column].indices && isMovableRun(state.columns[column], cardIndex)) {
                state = state.copy(selectedColumn = column, selectedIndex = cardIndex, hintFrom = -1, hintTo = -1)
                board.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            render()
            return
        }
        moveRun(source, state.selectedIndex, column)
    }

    private fun moveRun(source: Int, index: Int, target: Int): Boolean {
        if (source !in 0..9 || target !in 0..9 || source == target) return false
        val from = state.columns[source]
        val to = state.columns[target]
        if (!isMovableRun(from, index)) return false
        val moving = from.subList(index, from.size)
        val first = moving.first()
        val targetCard = to.lastOrNull()
        if (targetCard != null && targetCard.rank != first.rank + 1) return false
        saveUndo()
        val columns = state.columns.map { it.toMutableList() }
        val cards = columns[source].subList(index, columns[source].size).toList()
        columns[source].subList(index, columns[source].size).clear()
        if (columns[source].isNotEmpty() && !columns[source].last().faceUp) {
            columns[source][columns[source].lastIndex] = columns[source].last().copy(faceUp = true)
        }
        columns[target].addAll(cards)
        state = state.copy(columns = columns, moves = state.moves + 1,
            selectedColumn = -1, selectedIndex = -1, hintFrom = -1, hintTo = -1)
        removeCompletedRuns()
        board.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        render()
        return true
    }

    private fun isMovableRun(cards: List<SpiderCard>, index: Int): Boolean {
        if (index !in cards.indices || !cards[index].faceUp) return false
        for (i in index until cards.lastIndex) {
            val a = cards[i]; val b = cards[i + 1]
            if (!b.faceUp || a.suit != b.suit || a.rank != b.rank + 1) return false
        }
        return true
    }

    private fun autoMove(column: Int, index: Int) {
        if (!isMovableRun(state.columns[column], index)) return
        for (target in 0..9) {
            if (target == column) continue
            val top = state.columns[target].lastOrNull()
            if (top == null || top.rank == state.columns[column][index].rank + 1) {
                if (moveRun(column, index, target)) return
            }
        }
        state = state.copy(selectedColumn = column, selectedIndex = index)
        render()
    }

    private fun showHint() {
        for (from in 0..9) {
            val cards = state.columns[from]
            for (index in cards.indices) {
                if (!isMovableRun(cards, index)) continue
                for (to in 0..9) {
                    if (to == from) continue
                    val top = state.columns[to].lastOrNull()
                    if (top == null || top.rank == cards[index].rank + 1) {
                        state = state.copy(selectedColumn = from, selectedIndex = index, hintFrom = from, hintTo = to)
                        render()
                        return
                    }
                }
            }
        }
        if (state.stock.size >= 10 && state.columns.none { it.isEmpty() }) {
            state = state.copy(selectedColumn = -1, selectedIndex = -1, hintFrom = -1, hintTo = -1)
            score.text = label("Нет хода — можно раздать новую линию.", "No move — deal another row.")
        } else {
            score.text = label("Допустимых ходов нет.", "No legal moves.")
        }
        board.invalidate()
    }

    private fun removeCompletedRuns() {
        val columns = state.columns.map { it.toMutableList() }
        var completed = state.completed
        columns.forEach { column ->
            var changed = true
            while (changed && column.size >= 13) {
                changed = false
                val tail = column.takeLast(13)
                if (tail.all { it.faceUp } && tail.map { it.rank } == (13 downTo 1).toList() &&
                    tail.map { it.suit }.distinct().size == 1
                ) {
                    repeat(13) { column.removeAt(column.lastIndex) }
                    completed++
                    if (column.isNotEmpty() && !column.last().faceUp) {
                        column[column.lastIndex] = column.last().copy(faceUp = true)
                    }
                    changed = true
                }
            }
        }
        state = state.copy(columns = columns, completed = completed)
    }

    private fun render() {
        val scoreValue = (500 - state.moves + state.completed * 100).coerceAtLeast(0)
        score.text = if (landscapeLayout) label(
            "Счёт: $scoreValue · Ходы: ${state.moves} · Готово: ${state.completed}/8 · Колода: ${state.stock.size / 10}",
            "Score: $scoreValue · Moves: ${state.moves} · Done: ${state.completed}/8 · Stock: ${state.stock.size / 10}"
        ) else label(
            "Счёт: $scoreValue · Ходы: ${state.moves}\nГотово: ${state.completed}/8\u00A0·\u00A0Колода: ${state.stock.size / 10}",
            "Score: $scoreValue · Moves: ${state.moves}\nDone: ${state.completed}/8 · Stock: ${state.stock.size / 10}"
        )
        difficultyButtons.forEachIndexed { index, button ->
            val selected = listOf(1, 2, 4)[index] == state.difficulty
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (selected) 0xFF159A87.toInt() else 0xFF267D91.toInt()
            )
            button.isEnabled = !selected
        }
        actionButtons.firstOrNull()?.isEnabled = history.isNotEmpty()
        actionButtons.getOrNull(1)?.isEnabled = state.stock.size >= 10 && state.columns.none { it.isEmpty() }
        actionButtons.getOrNull(2)?.isEnabled = state.completed < 8
        board.state = state
        if (board.width > 0 && board.height > 0) board.prepareEmblemCache(board.width, board.height)
        board.invalidate()
    }

    private fun label(ru: String, en: String) =
        if (com.ivan.ai.AppLanguage.current(context) == "en") en else ru

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun newDeal(suits: Int): SpiderState {
        val deck = (0 until 8).flatMap { deckIndex ->
            (13 downTo 1).map { rank -> SpiderCard(rank, deckIndex % suits) }
        }.shuffled(Random)
        var offset = 0
        val columns = (0 until 10).map { column ->
            val count = if (column < 4) 6 else 5
            List(count) { index ->
                deck[offset++].copy(faceUp = index == count - 1)
            }
        }
        return SpiderState(columns, deck.drop(offset), 0, 0, suits)
    }

    private inner class SpiderBoardView(context: Context) : View(context) {
        var state: SpiderState? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val faceTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        // Rasterized face emblems are prepared on size changes, never during onDraw().
        private val emblemBitmaps = HashMap<Int, Bitmap>()
        private var emblemWidth = 0
        private var emblemHeight = 0
        private val cardRect = RectF()
        private val selectedRect = RectF()
        private val emptyRect = RectF()
        private val completedRect = RectF()
        private val pressedRect = RectF()
        private var pressedColumn = -1
        private var pressedIndex = -1
        private var cardHeight = 0f
        private var boardSide = 0f
        private var boardGap = 0f
        private var cardWidth = 0f
        private var verticalStep = 0f
        private var downX = 0f
        private var downY = 0f
        private var downColumn = -1
        private var downIndex = -1
        private var dragging = false

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            // A display rotation invalidates any in-flight drag coordinates. The
            // next draw recomputes card geometry from the new measured bounds.
            downColumn = -1
            downIndex = -1
            dragging = false
            if (w > 0 && h > 0) {
                prepareEmblemCache(w, h)
                postInvalidateOnAnimation()
            }
        }

        fun prepareEmblemCache(viewWidth: Int, viewHeight: Int) {
            emblemBitmaps.values.forEach { it.recycle() }
            emblemBitmaps.clear()
            val side = dp(1).toFloat()
            val gap = dp(1).toFloat()
            val nextCardWidth = ((viewWidth - side * 2f - gap * 9f) / 10f).coerceAtLeast(1f)
            val landscape = viewWidth > viewHeight
            var advances = 1f
            state?.columns?.forEach { column ->
                var units = 0f
                for (index in 0 until (column.size - 1).coerceAtLeast(0)) {
                    units += if (column[index].faceUp) {
                        if (landscape) .82f else 1.12f
                    } else {
                        if (landscape) .40f else .78f
                    }
                }
                if (units > advances) advances = units
            }
            val usableBoard = (viewHeight - dp(if (landscape) 4 else 12).toFloat()).coerceAtLeast(1f)
            val maxHeight = min(nextCardWidth * 1.38f, dp(if (landscape) 88 else 66).toFloat())
            val nextCardHeight = if (landscape) {
                min(maxHeight, usableBoard / (1f + advances * .70f)).coerceAtLeast(dp(20).toFloat())
            } else {
                min(maxHeight, usableBoard / (1f + advances * .42f)).coerceAtLeast(dp(28).toFloat())
            }
            // Keep face emblems proportionate while leaving the top-left rank index clear.
            emblemWidth = (nextCardWidth * .48f).toInt().coerceAtLeast(1)
            emblemHeight = min((emblemWidth * 1.15f).toInt(), (nextCardHeight * .55f).toInt()).coerceAtLeast(1)
            val emblemPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (rank in intArrayOf(1, 11, 12, 13)) {
                for (suit in 0..3) {
                    val bitmap = Bitmap.createBitmap(emblemWidth, emblemHeight, Bitmap.Config.ARGB_8888)
                    val emblemCanvas = Canvas(bitmap)
                    val color = if (suit == 1 || suit == 3) 0xFFB52F3B.toInt() else 0xFF172B3C.toInt()
                    val gold = 0xFFC49A52.toInt()
                    emblemPaint.style = Paint.Style.STROKE
                    emblemPaint.strokeWidth = (emblemHeight * .045f).coerceAtLeast(1f)
                    emblemPaint.color = gold
                    val inset = emblemWidth * .07f
                    val emblemBounds = RectF(inset, emblemHeight * .06f, emblemWidth - inset, emblemHeight * .94f)
                    emblemCanvas.drawRoundRect(emblemBounds, emblemWidth * .12f, emblemWidth * .12f, emblemPaint)
                    emblemPaint.style = Paint.Style.FILL
                    emblemPaint.color = color
                    emblemPaint.textAlign = Paint.Align.CENTER
                    emblemPaint.typeface = faceTypeface
                    emblemPaint.textSize = (emblemHeight * .52f).coerceAtLeast(dp(7).toFloat())
                    val glyph = when (rank) { 1 -> "A"; 11 -> "J"; 12 -> "Q"; else -> "K" }
                    emblemCanvas.drawText(glyph, emblemWidth * .5f, emblemHeight * .68f, emblemPaint)
                    // Small suit-colored crest distinguishes the four court/ace emblems.
                    emblemPaint.textSize = (emblemHeight * .22f).coerceAtLeast(dp(4).toFloat())
                    emblemPaint.color = color
                    emblemCanvas.drawText(suitSymbol(suit), emblemWidth * .5f, emblemHeight * .91f, emblemPaint)
                    when (rank) {
                        11 -> { // Jack: a knight's plume, not a ballet figure.
                            emblemPaint.color = gold
                            emblemPaint.strokeWidth = (emblemHeight * .055f).coerceAtLeast(1f)
                            emblemCanvas.drawLine(emblemWidth * .5f, emblemHeight * .12f,
                                emblemWidth * .68f, emblemHeight * .28f, emblemPaint)
                            emblemCanvas.drawLine(emblemWidth * .68f, emblemHeight * .28f,
                                emblemWidth * .56f, emblemHeight * .38f, emblemPaint)
                        }
                        12, 13 -> {
                            emblemPaint.color = gold
                            emblemPaint.strokeWidth = (emblemHeight * .045f).coerceAtLeast(1f)
                            emblemCanvas.drawLine(emblemWidth * .27f, emblemHeight * .24f,
                                emblemWidth * .5f, emblemHeight * .12f, emblemPaint)
                            emblemCanvas.drawLine(emblemWidth * .5f, emblemHeight * .12f,
                                emblemWidth * .73f, emblemHeight * .24f, emblemPaint)
                            emblemCanvas.drawCircle(emblemWidth * .5f, emblemHeight * .12f,
                                (emblemHeight * .045f).coerceAtLeast(1f), emblemPaint)
                        }
                        1 -> {
                            emblemPaint.color = gold
                            emblemCanvas.drawCircle(emblemWidth * .5f, emblemHeight * .18f,
                                (emblemHeight * .055f).coerceAtLeast(1f), emblemPaint)
                        }
                    }
                    emblemBitmaps[emblemKey(rank, suit)] = bitmap
                }
            }
        }

        private fun emblemKey(rank: Int, suit: Int) = (rank shl 3) or suit

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = state ?: return
            canvas.drawColor(0xFF103B35.toInt())
            if (width <= 0 || height <= 0) return
            boardSide = dp(1).toFloat()
            boardGap = dp(1).toFloat()
            cardWidth = ((width - boardSide * 2f - boardGap * 9f) / 10f).coerceAtLeast(1f)
            val landscape = width > height
            var maxAdvanceUnits = 1f
            for (column in s.columns) {
                var units = 0f
                for (index in 0 until (column.size - 1).coerceAtLeast(0)) {
                    units += if (column[index].faceUp) {
                        if (landscape) .82f else 1.12f
                    } else {
                        if (landscape) .40f else .78f
                    }
                }
                if (units > maxAdvanceUnits) maxAdvanceUnits = units
            }
            val advances = maxAdvanceUnits
            val usableBoard = (height - dp(if (landscape) 4 else 12).toFloat()).coerceAtLeast(1f)
            val maxCardHeight = min(cardWidth * 1.38f, dp(if (landscape) 88 else 66).toFloat())
            cardHeight = if (landscape) {
                min(maxCardHeight, usableBoard / (1f + advances * .70f)).coerceAtLeast(dp(20).toFloat())
            } else {
                min(maxCardHeight, usableBoard / (1f + advances * .42f)).coerceAtLeast(dp(28).toFloat())
            }
            val usable = (height - cardHeight - dp(if (landscape) 6 else 10).toFloat()).coerceAtLeast(1f)
            verticalStep = if (landscape) {
                // Use more of the available height for short stacks; cap the step so
                // long cascades still remain inside the board's lower boundary.
                min(cardHeight * .70f, usable / advances).coerceAtLeast(dp(1).toFloat())
            } else {
                min(cardHeight * .42f, usable / advances).coerceAtLeast(dp(8).toFloat())
            }
            for (column in 0 until 10) {
                val left = boardSide + column * (cardWidth + boardGap)
                if (column > 0) {
                    paint.color = 0x6679DCCB
                    paint.strokeWidth = dp(1).toFloat()
                    canvas.drawLine(left - boardGap / 2f, dp(3).toFloat(), left - boardGap / 2f,
                        height - dp(25).toFloat(), paint)
                }
                val cards = s.columns[column]
                val targetHint = s.hintTo == column
                var cardTop = dp(5).toFloat()
                cards.forEachIndexed { index, card ->
                    val top = cardTop
                    cardRect.set(left, top, left + cardWidth, top + cardHeight)
                    paint.color = if (!card.faceUp) 0xFF244C6B.toInt() else 0xFFF7F3E9.toInt()
                    canvas.drawRoundRect(cardRect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(1).toFloat()
                    paint.color = if (!card.faceUp) 0xFF79B9C2.toInt() else 0xFF9EADB4.toInt()
                    canvas.drawRoundRect(cardRect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                    if (card.faceUp) drawFace(canvas, card, left, top)
                    else {
                        paint.color = 0xFFB9DCE1.toInt()
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = min(cardWidth * .42f, dp(15).toFloat())
                        paint.typeface = Typeface.DEFAULT_BOLD
                        canvas.drawText("✦", left + cardWidth / 2f, top + cardHeight * .62f, paint)
                    }
                    cardTop += verticalStep * if (card.faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
                }
                if (s.selectedColumn == column && s.selectedIndex in cards.indices) {
                    var selectedTop = dp(5).toFloat()
                    for (index in 0 until s.selectedIndex) {
                        selectedTop += verticalStep * if (cards[index].faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
                    }
                    val lastAdvance = if (cards.last().faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
                    val stackBottom = cardTop - verticalStep * lastAdvance
                    paint.color = 0xFFFFB52E.toInt()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2).toFloat()
                    selectedRect.set(left - dp(1), selectedTop - dp(1), left + cardWidth + dp(1), stackBottom + cardHeight + dp(1))
                    canvas.drawRoundRect(selectedRect, dp(4).toFloat(), dp(4).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                }
                if (pressedColumn == column && pressedIndex in cards.indices &&
                    (s.selectedColumn != pressedColumn || s.selectedIndex != pressedIndex)) {
                    var pressedTop = dp(5).toFloat()
                    for (index in 0 until pressedIndex) {
                        pressedTop += verticalStep * if (cards[index].faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
                    }
                    val lastAdvance = if (cards.last().faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
                    val stackBottom = cardTop - verticalStep * lastAdvance
                    pressedRect.set(left, pressedTop, left + cardWidth, stackBottom + cardHeight)
                    paint.color = 0xFFFFD66B.toInt()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2).toFloat()
                    canvas.drawRoundRect(pressedRect, dp(4).toFloat(), dp(4).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                }
                if (cards.isEmpty()) {
                    paint.color = 0x5579DCCB
                    paint.style = Paint.Style.STROKE
                    emptyRect.set(left, dp(5).toFloat(), left + cardWidth, dp(5).toFloat() + cardHeight)
                    canvas.drawRoundRect(emptyRect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    if (pressedColumn == column) {
                        paint.color = 0xFFFFD66B.toInt()
                        paint.strokeWidth = dp(2).toFloat()
                        canvas.drawRoundRect(emptyRect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    }
                    paint.style = Paint.Style.FILL
                }
            }
            for (i in 0 until s.completed) {
                val x = width - dp(9 + i * 13).toFloat()
                paint.color = 0xFFE9D7AA.toInt()
                completedRect.set(x - dp(8), height - dp(19).toFloat(), x, height - dp(3).toFloat())
                canvas.drawRoundRect(completedRect, dp(2).toFloat(), dp(2).toFloat(), paint)
                paint.color = 0xFF244C6B.toInt()
                paint.textSize = dp(8).toFloat()
                canvas.drawText("K", x - dp(6).toFloat(), height - dp(8).toFloat(), paint)
            }
            if (s.completed == 8) {
                paint.color = 0xDD102B40.toInt()
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                paint.color = 0xFFFFE08A.toInt()
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = dp(28).toFloat()
                paint.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText(label("ПОБЕДА!", "YOU WIN!"), width / 2f, height / 2f, paint)
            }
        }

        private fun drawFace(canvas: Canvas, card: SpiderCard, left: Float, top: Float) {
            val color = if (card.suit == 1 || card.suit == 3) 0xFFB52F3B.toInt() else 0xFF172B3C.toInt()
            paint.color = color
            paint.typeface = faceTypeface
            paint.textAlign = Paint.Align.LEFT
            val rank = rankLabel(card.rank)
            // A compact single-line face keeps both rank and suit inside the exposed strip.
            val textSize = if (width > height) {
                min(cardWidth * .34f, min(dp(16).toFloat(), cardHeight * .43f)).coerceAtLeast(dp(8).toFloat())
            } else {
                min(cardWidth * .34f, min(dp(11).toFloat(), cardHeight * .25f)).coerceAtLeast(dp(7).toFloat())
            }
            paint.textSize = textSize
            val textX = left + dp(2)
            val baseline = top + textSize + dp(1)
            canvas.drawText(rank, textX, baseline, paint)
            val rankWidth = paint.measureText(rank)
            paint.textSize = (textSize * .88f).coerceAtLeast(dp(6).toFloat())
            canvas.drawText(suitSymbol(card.suit), textX + rankWidth + dp(1), baseline, paint)

            if (card.rank == 1 || card.rank == 11 || card.rank == 12 || card.rank == 13) {
                val emblem = emblemBitmaps[emblemKey(card.rank, card.suit)]
                if (emblem != null && !emblem.isRecycled) {
                    // Keep the rank+suit index unobstructed in the upper-left exposed strip.
                    val emblemLeft = left + cardWidth - emblemWidth - dp(2)
                    val emblemTop = top + cardHeight - emblemHeight - dp(2)
                    canvas.drawBitmap(emblem, emblemLeft, emblemTop, null)
                }
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val s = state ?: return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; dragging = false
                    val hit = locate(event.x, event.y, s)
                    downColumn = hit.first; downIndex = hit.second
                    pressedColumn = downColumn
                    pressedIndex = downIndex
                    // Give immediate visual feedback on finger-down; commit selection on ACTION_UP.
                    postInvalidateOnAnimation()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(event.x - downX) > dp(10) || kotlin.math.abs(event.y - downY) > dp(10)) dragging = true
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (event.y >= height - dp(28) && event.x < dp(100)) {
                        pressedColumn = -1
                        pressedIndex = -1
                        postInvalidateOnAnimation()
                        this@SpiderSolitaireCardView.dealStock()
                        return true
                    }
                    val destination = locate(event.x, event.y, s).first
                    if (dragging && downColumn >= 0 && destination >= 0 && downIndex >= 0) {
                        if (s.selectedColumn != downColumn || s.selectedIndex != downIndex) {
                            this@SpiderSolitaireCardView.selectOrMove(downColumn, downIndex)
                        }
                        val currentState = this@SpiderSolitaireCardView.state
                        if (currentState.selectedColumn == downColumn) {
                            this@SpiderSolitaireCardView.selectOrMove(destination, currentState.columns[destination].lastIndex)
                        }
                    } else if (downColumn >= 0) {
                        this@SpiderSolitaireCardView.selectOrMove(downColumn, downIndex)
                    }
                    pressedColumn = -1
                    pressedIndex = -1
                    postInvalidateOnAnimation()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    pressedColumn = -1
                    pressedIndex = -1
                    postInvalidateOnAnimation()
                    return true
                }
            }
            return true
        }

        private fun locate(x: Float, y: Float, s: SpiderState): Pair<Int, Int> {
            if (cardWidth <= 0f || x < boardSide || x > width - boardSide) return -1 to -1
            val column = ((x - boardSide) / (cardWidth + boardGap)).toInt().coerceIn(0, 9)
            val cards = s.columns[column]
            // Empty columns accept taps throughout the board's vertical play area.
            if (cards.isEmpty()) return if (y >= 0f && y <= height.toFloat()) column to -1 else -1 to -1
            var top = dp(5).toFloat()
            var hit = -1
            for (index in cards.indices) {
                val bottom = top + cardHeight
                if (y >= top && y <= bottom) hit = index
                top += verticalStep * if (cards[index].faceUp) { if (width > height) .82f else 1.12f } else { if (width > height) .40f else .78f }
            }
            // The last card owns the remaining vertical play area, making short exposed
            // strips and taps near the bottom edge easier to hit.
            if (y >= top - verticalStep && y <= height.toFloat()) hit = cards.lastIndex
            return if (hit >= 0) column to hit else -1 to -1
        }

        private fun rankLabel(rank: Int) = when (rank) {
            1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> rank.toString()
        }
        private fun suitSymbol(suit: Int) = when (suit) {
            0 -> "♠"; 1 -> "♥"; 2 -> "♣"; else -> "♦"
        }
    }
}
