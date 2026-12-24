package com.ivan.ai.plugins.ui

import android.content.Context
import android.content.Intent

/** Direct Activity navigation for Notes; does not attach or observe overlay UI. */
object NotesScreenController {
    const val ACTION_CLOSE_SCREEN = "com.ivan.ai.notes.action.CLOSE_SCREEN"

    fun open(context: Context) {
        val intent = Intent(context, NotesActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }

    fun close(context: Context) {
        context.sendBroadcast(Intent(ACTION_CLOSE_SCREEN).setPackage(context.packageName))
    }
}
