package com.ivan.ai.plugins.builtin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.ByteArrayOutputStream

object SchemaPngRenderer {
    const val MAX_NODES = 12
    const val MAX_LABEL_LENGTH = 240
    private const val MAX_BITMAP_DIMENSION = 4096

    private data class Palette(
        val background: Int,
        val fill: Int,
        val border: Int,
        val text: Int,
        val connector: Int
    )

    fun normalizeNodes(rawNodes: String): List<String> {
        val nodes = rawNodes.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        require(nodes.isNotEmpty() && nodes.size <= MAX_NODES) {
            "Enter between 1 and $MAX_NODES blocks."
        }
        require(nodes.all { it.length <= MAX_LABEL_LENGTH }) {
            "Each block must be $MAX_LABEL_LENGTH characters or fewer."
        }
        return nodes
    }

    fun renderPng(
        title: String,
        rawNodes: String,
        direction: String = "vertical",
        shape: String = "rounded",
        paletteName: String = "blue"
    ): ByteArray {
        val nodes = normalizeNodes(rawNodes)
        require(direction in setOf("vertical", "horizontal")) { "Unsupported diagram direction." }
        require(shape in setOf("rounded", "rectangle", "oval")) { "Unsupported block shape." }
        val palette = palette(paletteName)
        val safeTitle = title.trim().take(100).ifBlank { "Схема" }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.text
            textSize = 46f
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.fill
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.border
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.connector
            strokeWidth = 10.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        val horizontal = direction == "horizontal"
        val width = if (horizontal) {
            (nodes.size * 260 + (nodes.size - 1) * 48 + 120).coerceAtMost(MAX_BITMAP_DIMENSION)
        } else 1200
        val nodeWidth = if (horizontal) 260f else 1000f
        val textSize = if (horizontal) 27f else 30f
        val lineHeight = 36f
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.text
            this.textSize = textSize
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(
                "sans-serif-medium", android.graphics.Typeface.NORMAL
            )
        }
        val textWidth = nodeWidth - if (horizontal) 48f else 100f
        val wrapped = nodes.map { wrapLabel(it, textPaint, textWidth, if (horizontal) 10 else 5) }
        val nodeHeights = wrapped.map { (48f + it.size * lineHeight + 28f).coerceAtLeast(136f) }
        val gap = if (horizontal) 48f else 64f
        val top = 170f
        val nodeHeight = if (horizontal) (nodeHeights.maxOrNull() ?: 180f) else 0f
        val height = if (horizontal) {
            (top + nodeHeight + 90f).toInt()
        } else {
            (top + nodeHeights.sum() + gap * (nodes.size - 1) + 90f).toInt()
        }
        require(width <= MAX_BITMAP_DIMENSION && height <= MAX_BITMAP_DIMENSION) {
            "The diagram exceeds the supported image size."
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.background)
            titlePaint.textSize = fitTextSize(safeTitle, titlePaint, width - 100f, 46f, 24f)
            canvas.drawText(safeTitle, width / 2f, 88f, titlePaint)

            val positions = mutableListOf<RectF>()
            if (horizontal) {
                val totalWidth = nodes.size * nodeWidth + (nodes.size - 1) * gap
                var x = (width - totalWidth) / 2f
                nodes.indices.forEach { index ->
                    val rect = RectF(x, top, x + nodeWidth, top + nodeHeight)
                    positions += rect
                    drawNode(canvas, rect, shape, fillPaint, borderPaint)
                    drawLabel(canvas, wrapped[index], rect, textPaint, lineHeight)
                    x += nodeWidth + gap
                }
                for (index in 0 until positions.lastIndex) {
                    val from = positions[index]
                    val to = positions[index + 1]
                    val y = (from.top + from.bottom) / 2f
                    drawArrow(canvas, from.right + 8f, y, to.left - 24f, y, arrowPaint)
                }
            } else {
                var y = top
                nodes.indices.forEach { index ->
                    val rect = RectF((width - nodeWidth) / 2f, y, (width + nodeWidth) / 2f, y + nodeHeights[index])
                    positions += rect
                    drawNode(canvas, rect, shape, fillPaint, borderPaint)
                    drawLabel(canvas, wrapped[index], rect, textPaint, lineHeight)
                    y += nodeHeights[index] + gap
                }
                for (index in 0 until positions.lastIndex) {
                    val from = positions[index]
                    val to = positions[index + 1]
                    val x = width / 2f
                    drawArrow(canvas, x, from.bottom + 8f, x, to.top - 26f, arrowPaint)
                }
            }

            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoding failed." }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun wrapLabel(value: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val remaining = value.trim()
        if (remaining.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        var start = 0
        while (start < remaining.length && lines.size < maxLines) {
            val count = paint.breakText(remaining, start, remaining.length, true, maxWidth, null)
                .coerceAtLeast(1)
            var end = (start + count).coerceAtMost(remaining.length)
            if (end < remaining.length) {
                val space = remaining.lastIndexOf(' ', end - 1)
                if (space > start) end = space
            }
            lines += remaining.substring(start, end).trim()
            start = end
            while (start < remaining.length && remaining[start].isWhitespace()) start++
        }
        if (start < remaining.length && lines.isNotEmpty()) {
            val last = lines.removeAt(lines.lastIndex)
            lines += last.dropLastWhile { it.isWhitespace() }.let {
                if (it.length > 1) it.dropLast(1) + "…" else "…"
            }
        }
        return lines.ifEmpty { listOf("") }
    }

    private fun drawNode(
        canvas: Canvas,
        rect: RectF,
        shape: String,
        fill: Paint,
        border: Paint
    ) {
        when (shape) {
            "rectangle" -> {
                canvas.drawRect(rect, fill)
                canvas.drawRect(rect, border)
            }
            "oval" -> {
                canvas.drawOval(rect, fill)
                canvas.drawOval(rect, border)
            }
            else -> {
                canvas.drawRoundRect(rect, 28f, 28f, fill)
                canvas.drawRoundRect(rect, 28f, 28f, border)
            }
        }
    }

    private fun drawLabel(canvas: Canvas, lines: List<String>, rect: RectF, paint: Paint, lineHeight: Float) {
        val totalHeight = lines.size * lineHeight
        var baseline = rect.centerY() - totalHeight / 2f + lineHeight * 0.78f
        lines.forEach { line ->
            canvas.drawText(line, rect.centerX(), baseline, paint)
            baseline += lineHeight
        }
    }

    private fun drawArrow(canvas: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, paint: Paint) {
        canvas.drawLine(sx, sy, ex, ey, paint)
        if (sx == ex) {
            // Downward arrow: enlarged wings trail behind the tip and stay clear of the next node.
            canvas.drawLine(ex, ey, ex - 26f, ey - 24f, paint)
            canvas.drawLine(ex, ey, ex + 26f, ey - 24f, paint)
        } else {
            // Rightward arrow: keep the enlarged wings inside the connector gap.
            canvas.drawLine(ex, ey, ex - 22f, ey - 22f, paint)
            canvas.drawLine(ex, ey, ex - 22f, ey + 22f, paint)
        }
    }

    private fun fitTextSize(text: String, paint: Paint, maxWidth: Float, preferred: Float, minimum: Float): Float {
        var size = preferred
        while (size > minimum) {
            paint.textSize = size
            if (paint.measureText(text) <= maxWidth) break
            size -= 2f
        }
        return size.coerceAtLeast(minimum)
    }

    private fun palette(name: String): Palette = when (name) {
        "green" -> Palette(0xFFF0F8F2.toInt(), 0xFFFFFFFF.toInt(), 0xFF27845A.toInt(), 0xFF18392A.toInt(), 0xFF174C37.toInt())
        "amber" -> Palette(0xFFFFF8EB.toInt(), 0xFFFFFFFF.toInt(), 0xFFC47A18.toInt(), 0xFF493016.toInt(), 0xFF5A3300.toInt())
        "dark" -> Palette(0xFF172033.toInt(), 0xFF25334A.toInt(), 0xFF65B8C8.toInt(), 0xFFF2F6FC.toInt(), 0xFFEAF7FF.toInt())
        else -> Palette(0xFFF2F6FC.toInt(), 0xFFFFFFFF.toInt(), 0xFF287A88.toInt(), 0xFF17243A.toInt(), 0xFF172B47.toInt())
    }
}
