package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.radio.RadioPlaybackService
import com.ivan.ai.plugins.radio.RadioPlugin

/** Dedicated station picker for the separately installed radio plugin. */
class RadioDialog(
    private val activity: Activity,
    private val plugin: RadioPlugin
) {
    private var dialog: AlertDialog? = null
    private lateinit var status: TextView
    private var selectedName: String? = null
    private var receiverRegistered = false
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: android.content.Intent?) {
            val message = intent?.getStringExtra(RadioPlaybackService.EXTRA_STATUS) ?: return
            if (::status.isInitialized) status.text = if (message.contains("В эфире")) "●  $message" else "◌  $message"
        }
    }

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setBackgroundColor(0xFF101827.toInt())
        }
        root.addView(TextView(activity).apply {
            text = "МУЗЫКА БЕЗ ГРАНИЦ"
            textSize = 11f
            letterSpacing = .16f
            setTextColor(0xFF65D6B0.toInt())
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(TextView(activity).apply {
            text = "Интернет-радио"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFF4F7FB.toInt())
            setPadding(0, dp(3), 0, dp(3))
        })
        root.addView(TextView(activity).apply {
            text = "Выберите канал и нажмите «Слушать»."
            textSize = 13f
            setTextColor(0xFF9AA9BD.toInt())
            setPadding(0, 0, 0, dp(12))
        })
        status = TextView(activity).apply {
            text = "●  Радио остановлено"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF65D6B0.toInt())
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = rounded(0xFF1B2A3B.toInt(), 12)
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val channels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        plugin.stations.forEachIndexed { index, station ->
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = rounded(0xFF1B2939.toInt(), 14)
            }
            val heading = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            heading.addView(TextView(activity).apply {
                text = "%02d".format(index + 1)
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(0xFF65D6B0.toInt())
                background = rounded(0xFF263D4C.toInt(), 9)
                setPadding(dp(10), dp(7), dp(10), dp(7))
            })
            val titles = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), 0, 0, 0)
            }
            titles.addView(TextView(activity).apply {
                text = station.name
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFF4F7FB.toInt())
            })
            titles.addView(TextView(activity).apply {
                text = station.genre
                textSize = 12f
                setTextColor(0xFF9AA9BD.toInt())
                setPadding(0, dp(2), 0, 0)
            })
            heading.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(heading)
            card.addView(Button(activity).apply {
                text = "▶  Слушать"
                isAllCaps = false
                textSize = 14f
                setTextColor(0xFF10251F.toInt())
                background = rounded(0xFF65D6B0.toInt(), 10)
                minHeight = dp(46)
                setOnClickListener { play(station.name, station.url) }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(11) })
            channels.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        val scroll = ScrollView(activity).apply {
            isFillViewport = false
            addView(channels, ScrollView.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(activity).apply {
            text = "■  Остановить радио"
            isAllCaps = false
            textSize = 14f
            minHeight = dp(48)
            setOnClickListener {
                activity.startService(Intent(activity, RadioPlaybackService::class.java).setAction(RadioPlaybackService.ACTION_STOP))
                selectedName = null
                status.text = "●  Радио остановлено"
                Toast.makeText(activity, "Воспроизведение остановлено", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(10) })

        dialog = AlertDialog.Builder(activity)
            .setView(root)
            .setNegativeButton("Закрыть", null)
            .create()
        dialog?.setOnDismissListener { unregisterStatusReceiver() }
        dialog?.show()
        dialog?.window?.setBackgroundDrawable(rounded(0xFF101827.toInt(), 18))
        registerStatusReceiver()
    }


    private fun registerStatusReceiver() {
        if (receiverRegistered) return
        ContextCompat.registerReceiver(
            activity,
            statusReceiver,
            IntentFilter(RadioPlaybackService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterStatusReceiver() {
        if (!receiverRegistered) return
        runCatching { activity.unregisterReceiver(statusReceiver) }
        receiverRegistered = false
    }

    private fun play(name: String, url: String) {
        val intent = Intent(activity, RadioPlaybackService::class.java).apply {
            action = RadioPlaybackService.ACTION_PLAY
            putExtra(RadioPlaybackService.EXTRA_NAME, name)
            putExtra(RadioPlaybackService.EXTRA_URL, url)
        }
        runCatching { ContextCompat.startForegroundService(activity, intent) }
            .onSuccess {
                selectedName = name
                status.text = "◌  Подключение: $name"
            }
            .onFailure {
                status.text = "Не удалось запустить радио"
                Toast.makeText(activity, it.message ?: "Ошибка запуска радио", Toast.LENGTH_LONG).show()
            }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
