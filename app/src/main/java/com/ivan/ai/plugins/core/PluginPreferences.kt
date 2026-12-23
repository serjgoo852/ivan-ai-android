package com.ivan.ai.plugins.core
import android.content.Context
import com.ivan.ai.plugins.api.PluginDescriptor
interface PluginEnabledState { fun isEnabled(descriptor:PluginDescriptor):Boolean }
class PluginPreferences(context:Context):PluginEnabledState {
 private val prefs=context.getSharedPreferences("ivan_plugin_preferences_v1",Context.MODE_PRIVATE)
 override fun isEnabled(descriptor:PluginDescriptor)=prefs.getBoolean(key(descriptor.id),descriptor.enabledByDefault)
 fun isEnabled(pluginId:String, defaultEnabled:Boolean=true)=prefs.getBoolean(key(pluginId),defaultEnabled)
 fun setEnabled(pluginId:String,enabled:Boolean) { prefs.edit().putBoolean(key(pluginId),enabled).apply() }
 private fun key(id:String)="enabled_$id"
}
