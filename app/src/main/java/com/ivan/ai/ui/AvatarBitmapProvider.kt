package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.ivan.ai.R

internal object AvatarBitmapProvider {
    @Volatile private var cached: Bitmap? = null

    fun get(context: Context): Bitmap? {
        cached?.let { return it }
        return synchronized(this) {
            cached?.let { return@synchronized it }
            val encoded = context.resources.openRawResource(R.raw.ivan_avatar)
                .bufferedReader(Charsets.US_ASCII).use { it.readText() }
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size).also { cached = it }
        }
    }
}
