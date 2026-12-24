package com.ivan.ai.plugins.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.ivan.ai.R
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.core.PluginToolDispatcher

class SchemaPngDialog(
    private val context: Context,
    private val dispatcher: PluginToolDispatcher,
    private val onPngReady: (ByteArray) -> Unit,
    private val initialTitle: String = "",
    private val initialNodes: String? = null,
    private val pluginId: String = SchemaPngPlugin.PLUGIN_ID,
    private val toolId: String = SchemaPngPlugin.TOOL_RENDER
) {
    fun show() {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val title = EditText(context).apply {
            hint = context.getString(R.string.plugin_png_title_hint)
            setSingleLine(true)
            setText(initialTitle)
        }
        val nodes = EditText(context).apply {
            hint = context.getString(R.string.plugin_png_nodes_hint)
            minLines = 5
            maxLines = 10
            gravity = Gravity.TOP
            setText(initialNodes ?: context.getString(R.string.plugin_png_default_template_nodes))
        }

        fun addChoice(label: String, values: List<Pair<String, String>>): Spinner {
            container.addView(TextView(context).apply {
                text = label
                textSize = 13f
                setPadding(0, dp(8), 0, dp(3))
            })
            return Spinner(context).apply {
                adapter = ArrayAdapter(
                    context,
                    android.R.layout.simple_spinner_item,
                    values.map { it.first }
                ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
                tag = values
            }.also {
                container.addView(it, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }

        val direction = addChoice("Направление", listOf("Вертикально" to "vertical", "Горизонтально" to "horizontal"))
        val shape = addChoice("Форма блоков", listOf("Скруглённые" to "rounded", "Прямоугольные" to "rectangle", "Овальные" to "oval"))
        val palette = addChoice("Цветовая тема", listOf("Синяя" to "blue", "Зелёная" to "green", "Янтарная" to "amber", "Тёмная" to "dark"))

        container.addView(title, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        container.addView(nodes, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(150)
        ))

        fun selectedValue(spinner: Spinner): String {
            @Suppress("UNCHECKED_CAST")
            val options = spinner.tag as List<Pair<String, String>>
            return options[spinner.selectedItemPosition].second
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.plugin_png_dialog_title)
            .setView(container)
            .setNegativeButton(R.string.plugins_close, null)
            .setPositiveButton(R.string.plugin_png_create, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when (val result = dispatcher.dispatch(
                    context,
                    pluginId,
                    toolId,
                    mapOf(
                        "title" to title.text.toString(),
                        "nodes" to nodes.text.toString(),
                        "direction" to selectedValue(direction),
                        "shape" to selectedValue(shape),
                        "palette" to selectedValue(palette)
                    )
                )) {
                    is PluginResult.Success -> {
                        val bytes = result.outputBytes
                        if (bytes == null || bytes.isEmpty()) {
                            Toast.makeText(context, R.string.plugin_png_save_failed, Toast.LENGTH_LONG).show()
                        } else {
                            dialog.dismiss()
                            onPngReady(bytes)
                        }
                    }
                    is PluginResult.Failure -> {
                        val message = if (result.code == "DISABLED") context.getString(R.string.plugin_dispatch_disabled)
                        else context.getString(R.string.plugin_render_failed, result.message)
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
