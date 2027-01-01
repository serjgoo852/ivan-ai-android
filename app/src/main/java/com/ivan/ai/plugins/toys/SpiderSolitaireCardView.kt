package com.ivan.ai.plugins.toys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

private data class SpiderCard(val rank: Int, val faceUp: Boolean = true)
private data class SpiderState(
    val columns: List<List<SpiderCard>>,
    val stock: List<SpiderCard>,
    val completed: Int,
    val moves: Int,
    val selectedColumn: Int = -1,
    val selectedIndex: Int = -1
)

/** One-suit Spider Solitaire. State and undo history live with the existing Toys card. */
class SpiderSolitaireCardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val board = SpiderBoardView(context)
    private val score = TextView(context)
    private val history = ArrayDeque<SpiderState>()
    private var state: SpiderState = newDeal()
    private var onClose: (() -> Unit)? = null
    private var onFullscreen: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF10263F.toInt(), 0xFF1B3E5A.toInt(), 0xFF132D43.toInt())
        ).apply { cornerRadius = dp(16).toFloat() }
        addView(TextView(context).apply {
            text = label("ПАСЬЯНС ПАУК · 1 МАСТЬ", "SPIDER SOLITAIRE · 1 SUIT")
            textSize = 17f
            setTextColor(0xFF79DCCB.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }, LayoutParams(-1, -2))
        score.textSize = 13f
        score.setTextColor(0xFFE3F2F7.toInt())
        addView(score, LayoutParams(-1, dp(28)))
        board.state = state
        addView(board, LayoutParams(-1, 0, 1f))
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun button(text: String, action: () -> Unit) {
            row.addView(Button(context).apply {
                this.text = text
                isAllCaps = false
                textSize = 12f
                setTextColor(0xFFFFFFFF.toInt())
                backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF267D91.toInt())
                setOnClickListener(action)
            }, LayoutParams(0, dp(44), 1f).apply { marginStart = if (row.childCount == 0) 0 else dp(4) })
        }
        button(label("Сдать", "Deal")) { dealStock() }
        button(label("Отменить", "Undo")) { undo() }
        button(label("Новая игра", "New deal")) { newGame() }
        button(label("На весь экран", "Fullscreen")) { onFullscreen?.invoke() }
        button(label("Закрыть", "Close")) { onClose?.invoke() }
        addView(row, LayoutParams(-1, dp(48)))
        render()
    }

    fun bind(close: () -> Unit, isFullscreen: Boolean, fullscreen: (() -> Unit)?) {
        onClose = close
        onFullscreen = fullscreen
        val row = getChildAt(childCount - 1) as? LinearLayout
        val fullscreenButton = row?.getChildAt(3) as? Button
        fullscreenButton?.text = label(
            if (isFullscreen) "Свернуть" else "На весь экран",
            if (isFullscreen) "Minimize" else "Fullscreen"
        )
    }

    private fun newGame() {
        history.clear()
        state = newDeal()
        render()
    }

    private fun dealStock() {
        if (state.stock.isEmpty() || state.columns.any { it.isEmpty() }) return
        saveUndo()
        val nextStock = state.stock.toMutableList()
        val nextColumns = state.columns.map { it.toMutableList() }
        repeat(10) { column ->
            val card = nextStock.removeAt(nextStock.lastIndex)
            nextColumns[column].add(card.copy(faceUp = true))
        }
        state = state.copy(columns = nextColumns, stock = nextStock, moves = state.moves + 1,
            selectedColumn = -1, selectedIndex = -1)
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
        while (history.size > 100) history.removeFirst()
    }

    private fun tapColumn(column: Int, cardIndex: Int) {
        if (column !in 0..9) return
        val source = state.selectedColumn
        if (source < 0) {
            if (cardIndex < 0 || cardIndex >= state.columns[column].size) return
            saveUndo()
            state = state.copy(selectedColumn = column, selectedIndex = cardIndex)
            render()
            return
        }
        if (source == column) {
            state = state.copy(selectedColumn = -1, selectedIndex = -1)
            render()
            return
        }
        val from = state.columns[source]
        val to = state.columns[column]
        val index = state.selectedIndex
        if (index !in from.indices) {
            state = state.copy(selectedColumn = -1, selectedIndex = -1)
            render()
            return
        }
        val moving = from.subList(index, from.size)
        val first = moving.first()
        val target = to.lastOrNull()
        if (moving.zipWithNext().all { (a, b) -> a.rank == b.rank + 1 } &&
            (target == null || target.rank == first.rank + 1)
        ) {
            saveUndo()
            val columns = state.columns.map { it.toMutableList() }
            val cards = columns[source].subList(index, columns[source].size).toList()
            columns[source].subList(index, columns[source].size).clear()
            if (columns[source].isNotEmpty() && !columns[source].last().faceUp) {
                columns[source][columns[source].lastIndex] = columns[source].last().copy(faceUp = true)
            }
            columns[column].addAll(cards)
            state = state.copy(columns = columns, moves = state.moves + 1,
                selectedColumn = -1, selectedIndex = -1)
            removeCompletedRuns()
        } else {
            state = state.copy(selectedColumn = -1, selectedIndex = -1)
        }
        render()
    }

    private fun removeCompletedRuns() {
        val columns = state.columns.map { it.toMutableList() }
        var completed = state.completed
        columns.forEach { column ->
            if (column.size >= 13) {
                val tail = column.takeLast(13)
                if (tail.map { it.rank } == (13 downTo 1).toList() && tail.all { it.faceUp }) {
                    repeat(13) { column.removeAt(column.lastIndex) }
                    completed++
                    if (column.isNotEmpty() && !column.last().faceUp) {
                        column[column.lastIndex] = column.last().copy(faceUp = true)
                    }
                }
            }
        }
        state = state.copy(columns = columns, completed = completed)
    }

    private fun render() {
        score.text = label("Счёт: ${(500 - state.moves + state.completed * 100).coerceAtLeast(0)} · Ходы: ${state.moves} · Серии: ${state.completed}/8",
            "Score: ${(500 - state.moves + state.completed * 100).coerceAtLeast(0)} · Moves: ${state.moves} · Runs: ${state.completed}/8")
        board.state = state
        board.invalidate()
    }

    private fun label(ru: String, en: String) =
        if (com.ivan.ai.AppLanguage.current(context) == "en") en else ru

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun newDeal(): SpiderState {
        val deck = (0 until 8).flatMap { (13 downTo 1).map { rank -> SpiderCard(rank) } }.shuffled(Random)
        var offset = 0
        val columns = (0 until 10).map { column ->
            val count = if (column < 4) 6 else 5
            List(count) { index ->
                val card = deck[offset++]
                card.copy(faceUp = index == count - 1)
            }
        }
        return SpiderState(columns, deck.drop(offset), 0, 0)
    }

    private inner class SpiderBoardView(context: Context) : View(context) {
        var state: SpiderState? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val columnsBounds = ArrayList<RectF>()
        private var cardHeight = 0f
        private var cardWidth = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = state ?: return
            canvas.drawColor(0xFF123B36.toInt())
            val gap = width * .008f
            val side = width * .012f
            cardWidth = (width - side * 2f - gap * 9f) / 10f
            cardHeight = minOf(height * .20f, cardWidth * 1.42f).coerceAtLeast(dp(36).toFloat())
            columnsBounds.clear()
            for (column in 0 until 10) {
                val left = side + column * (cardWidth + gap)
                columnsBounds.add(RectF(left, dp(5).toFloat(), left + cardWidth, height.toFloat()))
                val cards = s.columns[column]
                cards.forEachIndexed { index, card ->
                    val top = dp(5).toFloat() + index * (cardHeight * .30f)
                    val rect = RectF(left, top, left + cardWidth, top + cardHeight)
                    val selected = s.selectedColumn == column && index >= s.selectedIndex
                    paint.color = when {
                        selected -> 0xFFFFD982.toInt()
                        !card.faceUp -> 0xFF244C6B.toInt()
                        else -> 0xFFF5F0E4.toInt()
                    }
                    canvas.drawRoundRect(rect, dp(4).toFloat(), dp(4).toFloat(), paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(1).toFloat()
                    paint.color = if (card.faceUp) 0xFFB8C5C9.toInt() else 0xFF75A9B2.toInt()
                    canvas.drawRoundRect(rect, dp(4).toFloat(), dp(4).toFloat(), paint)
                    paint.style = Paint.Style.FILL
                    if (card.faceUp) {
                        paint.color = 0xFF172B3C.toInt()
                        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        paint.textSize = minOf(cardWidth * .42f, dp(18).toFloat())
                        paint.textAlign = Paint.Align.LEFT
                        canvas.drawText(rankLabel(card.rank), left + dp(2), top + paint.textSize, paint)
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = minOf(cardWidth * .48f, dp(20).toFloat())
                        canvas.drawText("♠", left + cardWidth / 2f, top + cardHeight * .68f, paint)
                    } else {
                        paint.color = 0xFFB9DCE1.toInt()
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = minOf(cardWidth * .4f, dp(18).toFloat())
                        canvas.drawText("✦", left + cardWidth / 2f, top + cardHeight * .58f, paint)
                    }
                }
            }
            paint.color = 0xFFE8D49B.toInt()
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = dp(12).toFloat()
            canvas.drawText(label("Колода: ${s.stock.size / 10}", "Stock: ${s.stock.size / 10}"), side, height - dp(6).toFloat(), paint)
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

        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            if (event.action != android.view.MotionEvent.ACTION_UP) return true
            val s = state ?: return true
            val side = width * .012f
            val gap = width * .008f
            val column = ((event.x - side) / (cardWidth + gap)).toInt().coerceIn(0, 9)
            val cards = s.columns[column]
            val index = if (cards.isEmpty()) -1 else {
                val step = cardHeight * .30f
                ((event.y - dp(5)) / step).toInt().coerceIn(0, cards.lastIndex)
            }
            this@SpiderSolitaireCardView.tapColumn(column, index)
            return true
        }

        private fun rankLabel(rank: Int) = when (rank) {
            1 -> "A"; 11 -> "J"; 12 -> "Q"; 13 -> "K"; else -> rank.toString()
        }
    }
}
