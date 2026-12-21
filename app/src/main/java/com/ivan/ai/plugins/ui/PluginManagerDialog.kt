package com.ivan.ai.plugins.ui
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ivan.ai.R
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
class PluginManagerDialog(private val activity:Activity,private val onPngReady:(ByteArray)->Unit) {
 private val preferences=PluginPreferences(activity)
 private val registry=PluginRegistry().apply { register(SchemaPngPlugin()) }
 private val dispatcher=PluginToolDispatcher(registry,preferences)
 private var dialog:AlertDialog?=null
 private lateinit var list:LinearLayout
 fun show() {
  val root=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(4)) }
  root.addView(TextView(activity).apply {
   text=activity.getString(R.string.plugins_screen_intro); textSize=13f; setTextColor(0xFF64748B.toInt())
   setPadding(0,0,0,dp(12))
  })
  list=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
  root.addView(list)
  val scroll=ScrollView(activity).apply { addView(root,ViewGroup.LayoutParams(-1,-2)) }
  dialog=AlertDialog.Builder(activity).setTitle(R.string.plugins_screen_title).setView(scroll)
   .setPositiveButton(R.string.plugins_close,null).create()
  renderCards()
  dialog?.show()
 }
 private fun renderCards() {
  list.removeAllViews()
  registry.all().forEach { registered ->
   val descriptor=registered.descriptor
   val enabled=preferences.isEnabled(descriptor)
   val card=LinearLayout(activity).apply {
    orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(12),dp(14),dp(12))
    setBackgroundColor(0xFFF0F4F8.toInt())
   }
   card.addView(TextView(activity).apply {
    text=activity.getString(R.string.plugin_png_name); textSize=17f
    typeface=Typeface.DEFAULT_BOLD; setTextColor(0xFF17243A.toInt())
   })
   card.addView(TextView(activity).apply {
    text=activity.getString(R.string.plugin_png_description); textSize=13f
    setTextColor(0xFF526174.toInt()); setPadding(0,dp(5),0,dp(8))
   })
   card.addView(TextView(activity).apply {
    text=activity.getString(if(enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled)
    textSize=12f; setTextColor(if(enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
   })
   val actions=LinearLayout(activity).apply { orientation=LinearLayout.HORIZONTAL }
   actions.addView(Button(activity).apply {
    text=activity.getString(if(enabled) R.string.plugins_toggle_off else R.string.plugins_toggle_on)
    isAllCaps=false
    setOnClickListener { preferences.setEnabled(descriptor.id,!enabled); renderCards() }
   },LinearLayout.LayoutParams(0,dp(48),1f))
   actions.addView(Button(activity).apply {
    text=activity.getString(R.string.plugins_run); isAllCaps=false; isEnabled=enabled
    setOnClickListener { SchemaPngDialog(activity,dispatcher,onPngReady).show() }
   },LinearLayout.LayoutParams(0,dp(48),1f).apply { marginStart=dp(8) })
   card.addView(actions)
   list.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(10) })
  }
 }
 private fun dp(value:Int)=(value*activity.resources.displayMetrics.density).toInt()
}
