package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.ivan.ai.R
import com.ivan.ai.llm.AssistantActivityEvent
import com.ivan.ai.llm.AssistantPhase
import com.ivan.ai.llm.AssistantSiteActivity
import com.ivan.ai.llm.AssistantResourceActivity
import com.ivan.ai.llm.AssistantResourceStage
import com.ivan.ai.llm.AssistantGigaChatActivity
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Collapsible activity history anchored above the warning and message composer. */
class AssistantActivityPanel(
    root: View,
    private val onOpenSite: (String) -> Unit
) {
    private val context: Context = root.context
    private val panel: LinearLayout = root.findViewById(R.id.assistantActivityPanel)
    private val summary: TextView = root.findViewById(R.id.assistantActivitySummary)
    private val toggle: Button = root.findViewById(R.id.assistantActivityToggle)
    private val details: View = root.findViewById(R.id.assistantActivityDetails)
    private val timeline: LinearLayout = root.findViewById(R.id.assistantActivityTimeline)
    private var expanded = false
    private var currentPhase = AssistantPhase.IDLE
    private var events: List<AssistantActivityEvent> = emptyList()

    init {
        toggle.setOnClickListener {
            expanded = !expanded
            render()
        }
        root.findViewById<View>(R.id.assistantActivityHeader).setOnClickListener {
            expanded = !expanded
            render()
        }
    }

    fun update(phase: AssistantPhase, activityEvents: List<AssistantActivityEvent>) {
        currentPhase = phase
        events = activityEvents
        render()
    }

    fun refreshLanguage() = render()

    private fun render() {
        val hasActivity = currentPhase != AssistantPhase.IDLE || events.isNotEmpty()
        panel.visibility = if (hasActivity) View.VISIBLE else View.GONE
        if (!hasActivity) return
        val currentLabel = if (currentPhase == AssistantPhase.IDLE) {
            context.getString(R.string.assistant_activity_done)
        } else {
            context.getString(currentPhase.labelRes)
        }
        summary.text = context.getString(R.string.assistant_activity_title) + " · " + currentLabel
        toggle.text = context.getString(
            if (expanded) R.string.assistant_activity_collapse
            else R.string.assistant_activity_expand
        )
        details.visibility = if (expanded) View.VISIBLE else View.GONE
        if (!expanded) return
        timeline.removeAllViews()
        events.forEach { event ->
            when {
                event.phase != null -> addPhaseRow(event.phase)
                event.site != null -> addSiteRow(event.site)
                event.resource != null -> addResourceRow(event.resource)
                event.gigaChat != null -> addGigaChatRow(event.gigaChat)
            }
        }
    }

    private fun addPhaseRow(phase: AssistantPhase) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(TextView(context).apply {
            text = phase.icon
            textSize = 17f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(32), dp(28)))
        row.addView(TextView(context).apply {
            text = context.getString(phase.labelRes)
            textSize = 11f
            setTextColor(context.getColor(R.color.text_primary))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeline.addView(row)
    }

    private fun addSiteRow(activity: AssistantSiteActivity) {
        val host = runCatching { Uri.parse(activity.url).host.orEmpty() }.getOrDefault("")
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        if (host.isBlank()) {
            row.addView(TextView(context).apply {
                text = "🔎"
                textSize = 18f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
        } else {
            val icon = ImageView(context).apply {
                setImageResource(android.R.drawable.ic_menu_search)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = host
                tag = host
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)))
            loadFavicon(host, icon)
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(context).apply {
            text = activity.title.ifBlank { host }
            textSize = 11f
            setTextColor(context.getColor(R.color.text_primary))
            maxLines = 2
        })
        column.addView(TextView(context).apply {
            val stage = context.getString(activity.stage.labelRes)
            text = if (activity.detail.isBlank()) stage else stage + " · " + activity.detail.take(180)
            textSize = 10f
            setTextColor(context.getColor(R.color.blue_700))
            maxLines = 2
        })
        row.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        if (host.isNotBlank()) {
            row.isClickable = true
            row.setOnClickListener { onOpenSite(activity.url) }
        }
        timeline.addView(row)
    }

    private fun addGigaChatRow(activity: AssistantGigaChatActivity) {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(TextView(context).apply {
            text = activity.stage.icon
            textSize = 17f
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(32), dp(28)))
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = "GigaChat"
                textSize = 11f
                setTextColor(context.getColor(R.color.text_primary))
            })
            addView(TextView(context).apply {
                val label = context.getString(activity.stage.labelRes)
                text = if (activity.detail.isBlank()) label else "$label · ${activity.detail.take(180)}"
                textSize = 10f
                setTextColor(context.getColor(
                    if (activity.stage == com.ivan.ai.llm.AssistantGigaChatStage.FAILED) R.color.text_secondary
                    else R.color.blue_700
                ))
                maxLines = 2
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        timeline.addView(row)
    }

    private fun addResourceRow(activity: AssistantResourceActivity) {
        val extension = activity.title.substringAfterLast('.', "").lowercase()
        val isImage = activity.mimeType.startsWith("image/", ignoreCase = true) ||
            extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic")
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        val icon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = activity.title
            if (isImage) setImageResource(android.R.drawable.ic_menu_gallery)
            else setImageResource(
                when (extension) {
                    "pdf" -> android.R.drawable.ic_menu_view
                    "doc", "docx", "rtf" -> android.R.drawable.ic_menu_agenda
                    "txt", "md", "csv", "json", "xml" -> android.R.drawable.ic_menu_edit
                    else -> android.R.drawable.ic_menu_save
                }
            )
            tag = activity.uri
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
        if (isImage && activity.uri.isNotBlank()) loadImageThumbnail(activity.uri, icon)

        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(context).apply {
            text = activity.title
            textSize = 11f
            setTextColor(context.getColor(R.color.text_primary))
            maxLines = 2
        })
        column.addView(TextView(context).apply {
            val stage = context.getString(activity.stage.labelRes)
            text = if (activity.detail.isBlank()) stage else "$stage · ${activity.detail.take(120)}"
            textSize = 10f
            setTextColor(context.getColor(R.color.blue_700))
            maxLines = 2
        })
        row.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        timeline.addView(row)
    }

    private fun loadImageThumbnail(uriString: String, image: ImageView) {
        thumbnailCache[uriString]?.let {
            image.setImageBitmap(it)
            return
        }
        if (!loadingThumbnails.add(uriString)) return
        thumbnailExecutor.execute {
            var bitmap: Bitmap? = null
            try {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 128) sample *= 2
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, options)
                    }
                }
            } catch (_: Exception) {
                // Keep the genuine image placeholder when the URI cannot be reopened.
            }
            val loaded = bitmap
            loadingThumbnails.remove(uriString)
            if (loaded != null) thumbnailCache[uriString] = loaded
            mainHandler.post {
                if (loaded != null) {
                    for (index in 0 until timeline.childCount) {
                        val row = timeline.getChildAt(index) as? LinearLayout ?: continue
                        val icon = row.getChildAt(0) as? ImageView ?: continue
                        if (icon.tag == uriString) icon.setImageBitmap(loaded)
                    }
                }
            }
        }
    }

    private fun loadFavicon(host: String, image: ImageView) {
        faviconCache[host]?.let {
            image.setImageBitmap(it)
            return
        }
        if (!loadingFavicons.add(host)) return
        faviconExecutor.execute {
            var bitmap: Bitmap? = null
            val sources = listOf(
                "https://$host/favicon.ico",
                "https://$host/favicon.png",
                "https://icons.duckduckgo.com/ip3/$host.ico",
                "https://www.google.com/s2/favicons?domain=$host&sz=64"
            )
            for (source in sources) {
                try {
                    val connection = (URL(source).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2_500
                        readTimeout = 2_500
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "IvanAI-Android/1.0")
                    }
                    try {
                        if (connection.responseCode in 200..299) {
                            bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                        }
                    } finally {
                        connection.disconnect()
                    }
                    if (bitmap != null) break
                } catch (_: Exception) {
                    // Keep the search fallback icon when a favicon cannot be fetched.
                }
            }
            val loaded = bitmap
            loadingFavicons.remove(host)
            if (loaded != null) faviconCache[host] = loaded
            mainHandler.post {
                if (loaded != null) {
                    for (index in 0 until timeline.childCount) {
                        val row = timeline.getChildAt(index) as? LinearLayout ?: continue
                        val icon = row.getChildAt(0) as? ImageView ?: continue
                        if (icon.tag == host) icon.setImageBitmap(loaded)
                    }
                }
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private val faviconExecutor = Executors.newFixedThreadPool(2)
        private val faviconCache = ConcurrentHashMap<String, Bitmap>()
        private val loadingFavicons = ConcurrentHashMap.newKeySet<String>()
        private val thumbnailExecutor = Executors.newFixedThreadPool(2)
        private val thumbnailCache = ConcurrentHashMap<String, Bitmap>()
        private val loadingThumbnails = ConcurrentHashMap.newKeySet<String>()
        private val mainHandler = Handler(Looper.getMainLooper())
    }
}
