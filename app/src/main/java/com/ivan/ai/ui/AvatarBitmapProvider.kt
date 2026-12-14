package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color

/**
 * Complete, mutually exclusive pose frames extracted from the approved atlas.
 * Each frame contains its own face and body and replaces the previous frame;
 * never composite these opaque poses over the white-hoodie portrait.
 */
internal object AvatarBitmapProvider {
    private const val ASSET_NAME = "f057f76e-3300-4d03-8aeb-c550385ad345.png"

    @Volatile private var cachedPortrait: Bitmap? = null
    @Volatile private var cachedFrames: List<Bitmap>? = null

    fun get(context: Context): Bitmap? = getPortrait(context)

    fun getPortrait(context: Context): Bitmap? {
        cachedPortrait?.let { return it }
        return synchronized(this) {
            cachedPortrait?.let { return@synchronized it }
            val portrait = context.assets.open(ASSET_NAME).use { stream ->
                val source = BitmapFactory.decodeStream(stream) ?: return@synchronized null
                try {
                    // Left approved portrait only: excludes headings, footer cards and borders.
                    val left = (source.width * 14f / 1536f).toInt().coerceIn(0, source.width - 1)
                    val right = (source.width * 498f / 1536f).toInt().coerceIn(left + 1, source.width)
                    val top = (source.height * 63f / 1024f).toInt().coerceIn(0, source.height - 1)
                    val bottom = (source.height * 864f / 1024f).toInt().coerceIn(top + 1, source.height)
                    Bitmap.createBitmap(source, left, top, right - left, bottom - top)
                        .copy(Bitmap.Config.ARGB_8888, false)
                } finally {
                    source.recycle()
                }
            }
            cachedPortrait = portrait
            portrait
        }
    }

    fun getFrames(context: Context): List<Bitmap> {
        cachedFrames?.let { return it }
        return synchronized(this) {
            cachedFrames?.let { return@synchronized it }
            val built = context.assets.open(ASSET_NAME).use { stream ->
                val source = BitmapFactory.decodeStream(stream)
                    ?: return@synchronized emptyList()
                try {
                    // Exact 3x3 pose-cell bounds; no blue title bars or footer labels.
                    val columns = arrayOf(
                        intArrayOf(849, 1094), intArrayOf(1097, 1324), intArrayOf(1327, 1524)
                    )
                    val rows = arrayOf(
                        intArrayOf(62, 366), intArrayOf(371, 662), intArrayOf(667, 984)
                    )
                    buildList(9) {
                        for (row in rows) {
                            for (column in columns) {
                                val left = (source.width * column[0] / 1536f).toInt()
                                    .coerceIn(0, source.width - 1)
                                val right = (source.width * column[1] / 1536f).toInt()
                                    .coerceIn(left + 1, source.width)
                                val top = (source.height * row[0] / 1024f).toInt()
                                    .coerceIn(0, source.height - 1)
                                val bottom = (source.height * row[1] / 1024f).toInt()
                                    .coerceIn(top + 1, source.height)
                                val layer = Bitmap.createBitmap(
                                    source, left, top, right - left, bottom - top
                                ).copy(Bitmap.Config.ARGB_8888, true)
                                prepareLayer(layer)
                                add(layer)
                            }
                        }
                    }
                } finally {
                    source.recycle()
                }
            }
            cachedFrames = built
            built
        }
    }

    /**
     * Remove the pale-blue cell background and recolor only dark neutral fabric
     * pixels in the lower torso. The result remains one complete transparent-
     * background pose image, including its own face, torso and hand gesture.
     */
    private fun prepareLayer(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val torsoStart = (height * 0.45f).toInt()
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val index = row + x
                val color = pixels[index]
                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)
                val backgroundBlue = blue > 205 && blue - red > 24 && green - red > 10
                if (backgroundBlue) {
                    pixels[index] = Color.TRANSPARENT
                    continue
                }
                if (y >= torsoStart) {
                    val max = maxOf(red, green, blue)
                    val min = minOf(red, green, blue)
                    val luminance = (red * 0.299f + green * 0.587f + blue * 0.114f).toInt()
                    if (max < 112 && max - min < 48 && luminance < 92) {
                        val fabric = (174 + luminance * 0.72f).toInt().coerceIn(174, 238)
                        pixels[index] = Color.rgb(fabric, fabric, (fabric * 0.985f).toInt())
                    }
                }
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
