package com.ivan.ai.plugins.toys

import android.content.Context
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
        score.maxLines = 1
        addView(score, LayoutParams(-1, dp(25)))

        val difficultyRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = android.view.Gravity.CENTER }
        listOf(1 to label("1 масть", "1 suit"), 2 to label("2 масти", "2 suits"), 4 to label("4 масти", "4 suits")).forEach { (suits, caption) ->
            val b = makeButton(caption)
            difficultyButtons += b
            difficultyRow.addView(b, LayoutParams(0, dp(36), 1f).apply { marginStart = if (childCount == 0) 0 else dp(4) })
            b.setOnClickListener { if (state.difficulty != suits) newGame(suits) }
        }
        addView(difficultyRow, LayoutParams(-1, dp(40)))

        board.state = state
        addView(board, LayoutParams(-1, 0, 1f))

        val actionRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        addAction(actionRow, label("Отмена", "Undo")) { undo() }
        addAction(actionRow, label("Добор 10 карт", "Deal 10 cards")) { dealStock() }
        addAction(actionRow, label("Новая партия", "New game")) { newGame(state.difficulty) }
        addView(actionRow, LayoutParams(-1, dp(40)).apply { topMargin = dp(2) })
        render()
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
        button.setOnClickListener { action() }
        row.addView(button, LayoutParams(0, dp(40), 1f).apply {
            marginStart = if (row.childCount == 0) 0 else dp(4)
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
            render()
            return
        }
        if (source == column) {
            state = state.copy(selectedColumn = -1, selectedIndex = -1)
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
        score.text = label(
            "Счёт: $scoreValue · Ходы: ${state.moves} · Готово: ${state.completed}/8 · Колода: ${state.stock.size / 10}",
            "Score: $scoreValue · Moves: ${state.moves} · Done: ${state.completed}/8 · Stock: ${state.stock.size / 10}"
        )
        difficultyButtons.forEachIndexed { index, button ->
            val selected = listOf(1, 2, 4)[index] == state.difficulty
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(
                if (selected) 0xFF159A87.toInt() else 0xFF267D91.toInt()
            )
            button.isEnabled = !selected
        }
        actionButtons.firstOrNull()?.isEnabled = history.isNotEmpty()
        actionButtons.getOrNull(1)?.isEnabled = state.completed < 8
        actionButtons.getOrNull(2)?.isEnabled = state.completed < 8
        actionButtons.getOrNull(3)?.isEnabled = state.stock.size >= 10 && state.columns.none { it.isEmpty() }
        board.state = state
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
        private var cardHeight = 0f
        private var cardWidth = 0f
        private var verticalStep = 0f
        private var downX = 0f
        private var downY = 0f
        private var downColumn = -1
        private var downIndex = -1
        private var lastTapTime = 0L
        private var lastTapColumn = -1
        private var lastTapIndex = -1
        private var dragging = false

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = state ?: return
            canvas.drawColor(0xFF103B35.toInt())
            val gap = width * .0025f
            val side = width * .012f
            cardWidth = (width - side * 2f - gap * 9f) / 10f
            cardHeight = min(cardWidth * 1.38f, dp(66).toFloat()).coerceAtLeast(dp(38).toFloat())
            val maxCards = max(1, s.columns.maxOfOrNull { it.size } ?: 1)
            val usable = max(dp(24).toFloat(), height - cardHeight - dp(30).toFloat())
            val compressedStep = if (maxCards <= 1) cardHeight * .24f else
                min(cardHeight * .30f, usable / (maxCards - 1)).coerceAtLeast(dp(3).toFloat())
            verticalStep = compressedStep
            for (column in 0 until 10) {
                val left = side + column * (cardWidth + gap)
                if (column > 0) {
                    paint.color = 0x6679DCCB
                    paint.strokeWidth = dp(1).toFloat()
                    canvas.drawLine(left - gap / 2f, dp(3).toFloat(), left - gap / 2f,
                        height - dp(25).toFloat(), paint)
                }
                val cards = s.columns[column]
                val targetHint = s.hintTo == column
                if (targetHint) {
                    paint.color = 0x558BCB9A
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2).toFloat()
                    canvas.drawRoundRect(
                        RectF(left - dp(1), dp(3).toFloat(), left + cardWidth + dp(1),
                            max(dp(20).toFloat(), height - dp(25).toFloat())),
                        dp(4).toFloat(), dp(4).toFloat(), paint
                    )
                    paint.style = Paint.Style.FILL
                } else if (s.selectedColumn == column) {
                    paint.color = 0xFFFFC65C.toInt()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2).toFloat()
                    val selectedTop = if (s.selectedIndex in s.columns[column].indices) {
                        dp(4).toFloat() + s.columns[column].take(s.selectedIndex).sumOf {
                            (verticalStep * if (it.faceUp) 1.12f else 0.78f).toDouble()
                        }.toFloat()
                    } else dp(4).toFloat()
                    canvas.drawRoundRect(
                        RectF(left - dp(2), selectedTop - dp(2), left + cardWidth + dp(2),
                            max(selectedTop + cardHeight + dp(2), height - dp(25).toFloat())),
                        dp(4).toFloat(), dp(4).toFloat(), paint
                    )
                    paint.style = Paint.Style.FILL
                }
                var cardTop = dp(5).toFloat()
                cards.forEachIndexed { index, card ->
                    val top = cardTop
                    val rect = RectF(left, top, left + cardWidth, top + cardHeight)
                    val selected = s.selectedColumn == column && index >= s.selectedIndex
                    paint.color = when {
                        selected -> 0xFFF7F3E9.toInt()
                        !card.faceUp -> 0xFF244C6B.toInt()
                        else -> 0xFFF7F3E9.toInt()
                    }
                    canvas.drawRoundRect(rect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(1).toFloat()
                    paint.color = when {
                        selected -> 0xFFFFC65C.toInt()
                        !card.faceUp -> 0xFF79B9C2.toInt()
                        else -> 0xFF9EADB4.toInt()
                    }
                    canvas.drawRoundRect(rect, dp(3).toFloat(), dp(3).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                    if (card.faceUp) drawFace(canvas, card, left, top, selected)
                    else {
                        paint.color = 0xFFB9DCE1.toInt()
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = min(cardWidth * .42f, dp(15).toFloat())
                        paint.typeface = Typeface.DEFAULT_BOLD
                        canvas.drawText("✦", left + cardWidth / 2f, top + cardHeight * .62f, paint)
                    }
                    cardTop += verticalStep * if (card.faceUp) 1.12f else 0.78f
                }
                if (cards.isEmpty()) {
                    paint.color = 0x5579DCCB
                    paint.style = Paint.Style.STROKE
                    canvas.drawRoundRect(RectF(left, dp(5).toFloat(), left + cardWidth, dp(5).toFloat() + cardHeight),
                        dp(3).toFloat(), dp(3).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                }
            }
            for (i in 0 until s.completed) {
                val x = width - dp(9 + i * 13).toFloat()
                paint.color = 0xFFE9D7AA.toInt()
                canvas.drawRoundRect(RectF(x - dp(8), height - dp(19).toFloat(), x, height - dp(3).toFloat()),
                    dp(2).toFloat(), dp(2).toFloat(), paint)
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

        private fun drawFace(canvas: Canvas, card: SpiderCard, left: Float, top: Float, selected: Boolean) {
            val color = if (card.suit == 1 || card.suit == 3) 0xFFB52F3B.toInt() else 0xFF172B3C.toInt()
            paint.color = color
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textAlign = Paint.Align.LEFT
            val rank = rankLabel(card.rank)
            val indexText = "$rank${suitSymbol(card.suit)}"
            paint.textSize = min(cardWidth * .43f, dp(17).toFloat()).coerceAtLeast(dp(10).toFloat())
            canvas.drawText(indexText, left + dp(2), top + paint.textSize + dp(1), paint)
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = min(cardWidth * .30f, dp(12).toFloat()).coerceAtLeast(dp(9).toFloat())
            canvas.drawText(indexText, left + cardWidth - dp(2), top + cardHeight - dp(3).toFloat(), paint)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = min(cardWidth * .46f, dp(18).toFloat())
            canvas.drawText(suitSymbol(card.suit), left + cardWidth / 2f, top + cardHeight * .68f, paint)
            if (selected) {
                paint.color = 0xFFFFB52E.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                canvas.drawRoundRect(RectF(left + 1, top + 1, left + cardWidth - 1, top + cardHeight - 1),
                    dp(3).toFloat(), dp(3).toFloat(), paint)
                paint.style = Paint.Style.FILL
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val s = state ?: return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; dragging = false
                    val hit = locate(event.x, event.y, s)
                    downColumn = hit.first; downIndex = hit.second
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
                        val now = event.eventTime
                        if (now - lastTapTime < 330 && downColumn == lastTapColumn && downIndex == lastTapIndex) {
                            this@SpiderSolitaireCardView.autoMove(downColumn, downIndex)
                            lastTapTime = 0L
                        } else {
                            this@SpiderSolitaireCardView.selectOrMove(downColumn, downIndex)
                            lastTapTime = now; lastTapColumn = downColumn; lastTapIndex = downIndex
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return true
        }

        private fun locate(x: Float, y: Float, s: SpiderState): Pair<Int, Int> {
            val side = width * .012f
            val gap = width * .008f
            val column = ((x - side) / (cardWidth + gap)).toInt()
            if (column !in 0..9 || x < side || x > width - side) return -1 to -1
            val cards = s.columns[column]
            if (cards.isEmpty()) return column to -1
            var top = dp(5).toFloat()
            var hit = 0
            for (index in cards.indices) {
                hit = index
                val nextTop = top + verticalStep * if (cards[index].faceUp) 1.12f else 0.78f
                if (y < nextTop || index == cards.lastIndex) break
                top = nextTop
            }
            return column to hit
        }

        private fun rankLabel(rank: Int) = when (rank) {
            1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> rank.toString()
        }
        private fun suitSymbol(suit: Int) = when (suit) {
            0 -> "♠"; 1 -> "♥"; 2 -> "♣"; else -> "♦"
        }
    }
}
