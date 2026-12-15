package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Loads only the approved complete light-hoodie portrait.
 *
 * Opaque atlas cells are intentionally not exposed as runtime layers or poses.
 * This prevents future callers from accidentally overlaying duplicate faces,
 * bodies or hands on top of the approved portrait.
 */
internal object AvatarBitmapProvider {
    private const val ASSET_NAME = "f057f76e-3300-4d03-8aeb-c550385ad345.png"

    @Volatile private var cachedPortrait: Bitmap? = null

    fun get(context: Context): Bitmap? = getPortrait(context)

    fun getPortrait(context: Context): Bitmap? {
        cachedPortrait?.let { return it }
        return synchronized(this) {
            cachedPortrait?.let { return@synchronized it }
            val portrait = context.assets.open(ASSET_NAME).use { stream ->
                val source = BitmapFactory.decodeStream(stream) ?: return@synchronized null
                try {
                    // Approved left portrait only; excludes headings, footer cards and borders.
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
}
