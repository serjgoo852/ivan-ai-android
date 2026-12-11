package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color

/**
 * Builds a small pose atlas from the approved 3x3 reference grid already shipped
 * in assets. No generated/downloaded artwork is used.
 */
internal object AvatarBitmapProvider {
    @Volatile private var cachedFrames: List<Bitmap>? = null

    fun get(context: Context): Bitmap? = getFrames(context).getOrNull(4)

    fun getFrames(context: Context): List<Bitmap> {
        cachedFrames?.let { return it }
        return synchronized(this) {
            cachedFrames?.let { return@synchronized it }
            val built = context.assets.open("f057f76e-3300-4d03-8aeb-c550385ad345.png").use { stream ->
                val source = BitmapFactory.decodeStream(stream)
                    ?: return@synchronized emptyList()
                try {
                    // Cell bounds exclude the blue headings, gutters and footer labels.
                    val columns = arrayOf( intArrayOf(849, 1094), intArrayOf(1097, 1324), intArrayOf(1327, 1524) )
                    val rows = arrayOf( intArrayOf(62, 366), intArrayOf(371, 662), intArrayOf(667, 984) )
                    buildList(9) {
                        for (row in rows) {
                            for (column in columns) {
                                val left = (source.width * column[0] / 1536f).toInt().coerceIn(0, source.width - 1)
                                val right = (source.width * column[1] / 1536f).toInt().coerceIn(left + 1, source.width)
                                val top = (source.height * row[0] / 1024f).toInt().coerceIn(0, source.height - 1)
                                val bottom = (source.height * row[1] / 1024f).toInt().coerceIn(top + 1, source.height)
                                val frame = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
                                    .copy(Bitmap.Config.ARGB_8888, true)
                                harmonizeDarkClothing(frame)
                                add(frame)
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
     * The nine source poses wear a dark top. Re-map only dark, near-neutral pixels
     * in the lower torso region to a shaded warm white; skin, hair and background
     * remain untouched. This is a deterministic pixel treatment, not image generation.
     */
    private fun harmonizeDarkClothing(bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val torsoStart = (height * 0.57f).toInt()
        for (y in torsoStart until height) {
            val row = y * width
            for (x in 0 until width) {
                val index = row + x
                val color = pixels[index]
                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)
                val max = maxOf(red, green, blue)
                val min = minOf(red, green, blue)
                val luminance = (red * 0.299f + green * 0.587f + blue * 0.114f).toInt()
                if (max < 112 && max - min < 48 && luminance < 92) {
                    val fabric = (174 + luminance * 0.72f).toInt().coerceIn(174, 238)
                    val cool = (fabric * 0.985f).toInt()
                    pixels[index] = Color.rgb(fabric, fabric, cool)
                }
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
