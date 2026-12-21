package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ivan.ai.R
import com.ivan.ai.plugins.radio.RadioPlaybackService
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationStore

class RadioDialog(private val activity: Activity) {
    private val store = RadioStationStore(activity)
    private var selectedIndex = 0
    private lateinit var stationsList: LinearLayout
    private var status: TextView? = null

    fun show() {
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(8)) }
        status = TextView(activity).apply { text = "Выбери радиостанцию"; textSize = 13f; setPadding(0, 0, 0, dp(8)) }
        root.addView(status)
        stationsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stationsList)
        root.addView(Button(activity).apply {
            text = "＋ Добавить свою станцию"; isAllCaps = false
            setOnClickListener { addStation() }
        })
        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun control(label: String, action: String) = Button(activity).apply {
            text = label; isAllCaps = false; setOnClickListener { send(action); status?.text = label }
        }
        controls.addView(control("Prev", RadioPlaybackService.ACTION_PREVIOUS), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Pause", RadioPlaybackService.ACTION_PAUSE), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Stop", RadioPlaybackService.ACTION_STOP), LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(control("Next", RadioPlaybackService.ACTION_NEXT), LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(controls)
        val scroll = ScrollView(activity).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) }
        AlertDialog.Builder(activity).setTitle("Интернет-радио").setView(scroll).setPositiveButton("Закрыть", null).show()
        renderStations()
    }

    private fun renderStations() {
        stationsList.removeAllViews()
        store.all().forEachIndexed { index, station ->
            val card = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); setBackgroundColor(if (index == selectedIndex) 0xFFE2ECF8.toInt() else 0xFFF0F4F8.toInt()) }
            card.addView(TextView(activity).apply { text = station.name; textSize = 15f; typeface = Typeface.DEFAULT_BOLD })
            card.addView(TextView(activity).apply { text = station.genre; textSize = 12f })
            card.addView(Button(activity).apply {
                text = "▶ Play"; isAllCaps = false
                setOnClickListener { selectedIndex = index; play(station); renderStations() }
            })
            stationsList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
    }

    private fun addStation() {
        val name = EditText(activity).apply { hint = "Название станции" }
        val url = EditText(activity).apply { hint = "HTTPS URL аудиопотока" }
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0); addView(name); addView(url) }
        AlertDialog.Builder(activity).setTitle("Добавить радиостанцию").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Добавить") { _, _ ->
                runCatching { store.add(name.text.toString(), url.text.toString()) }
                    .onSuccess { selectedIndex = store.all().lastIndex; renderStations(); Toast.makeText(activity, "Станция добавлена", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(activity, it.message ?: "Неверная ссылка", Toast.LENGTH_LONG).show() }
            }.show()
    }

    private fun play(station: RadioStation) {
        store.setCurrentIndex(selectedIndex)
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(RadioPlaybackService.ACTION_PLAY)
            .putExtra(RadioPlaybackService.EXTRA_NAME, station.name).putExtra(RadioPlaybackService.EXTRA_URL, station.streamUrl)
        ContextCompat.startForegroundService(activity, intent)
        status?.text = "Подключение: ${station.name}"
    }
    private fun send(action: String) {
        val intent = Intent(activity, RadioPlaybackService::class.java).setAction(action).putExtra(RadioPlaybackService.EXTRA_INDEX, selectedIndex)
        if (action == RadioPlaybackService.ACTION_STOP || action == RadioPlaybackService.ACTION_PAUSE) activity.startService(intent)
        else ContextCompat.startForegroundService(activity, intent)
    }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
