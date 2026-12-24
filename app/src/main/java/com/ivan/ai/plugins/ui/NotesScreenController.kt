package com.ivan.ai.plugins.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import com.ivan.ai.MainActivity

/**
 * Single navigation entry point for Notes from chat cards, voice and plugin screens.
 * Overlay surfaces are hidden by the running overlay service and restored by NotesActivity
 * when it finishes. Broadcasts are package-scoped and harmless when the overlay is stopped.
 */
object NotesScreenController {
    const val ACTION_HIDE_OVERLAY = "com.ivan.ai.notes.action.HIDE_OVERLAY"
    const val ACTION_RESTORE_OVERLAY = "com.ivan.ai.notes.action.RESTORE_OVERLAY"
    const val ACTION_CLOSE_SCREEN = "com.ivan.ai.notes.action.CLOSE_SCREEN"

    fun open(context: Context, noteId: String? = null) {
        val appContext = context.applicationContext
        send(appContext, ACTION_HIDE_OVERLAY)
        // Service-originated navigation is handed to MainActivity first.
        val intent = if (context is Activity) {
            Intent(context, NotesActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (!noteId.isNullOrBlank()) putExtra(NotesActivity.EXTRA_NOTE_ID, noteId)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_OPEN_NOTES_DIALOG, true)
            }
        }
        runCatching { context.startActivity(intent) }
            .onSuccess { Log.i("IvanAI.Notes", "NOTES_SCREEN_OPEN_REQUESTED: activityContext=" + (context is Activity)) }
            .onFailure {
                send(appContext, ACTION_RESTORE_OVERLAY)
                Log.e("IvanAI.Notes", "NOTES_SCREEN_OPEN_FAILED: activityContext=" + (context is Activity), it)
                throw it
            }
    }

    fun close(context: Context) {
        send(context.applicationContext, ACTION_CLOSE_SCREEN)
    }

    internal fun hideOverlay(context: Context) = send(context, ACTION_HIDE_OVERLAY)
    internal fun restoreOverlay(context: Context) = send(context, ACTION_RESTORE_OVERLAY)

    private fun send(context: Context, action: String) {
        context.sendBroadcast(Intent(action).setPackage(context.packageName))
    }
}
