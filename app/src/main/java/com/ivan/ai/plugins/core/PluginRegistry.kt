package com.ivan.ai.plugins.core
import com.ivan.ai.plugins.api.PluginContract
class PluginRegistry {
 private val plugins=LinkedHashMap<String,PluginContract>()
 @Synchronized fun register(plugin:PluginContract) {
  val id=plugin.descriptor.id
  require(!plugins.containsKey(id)) { "Plugin already registered: $id" }
  plugins[id]=plugin
 }
 @Synchronized fun replace(plugin:PluginContract) { plugins[plugin.descriptor.id]=plugin }
 @Synchronized fun remove(pluginId:String):PluginContract?=plugins.remove(pluginId)
 @Synchronized fun find(pluginId:String):PluginContract?=plugins[pluginId]
 @Synchronized fun all():List<PluginContract> = plugins.values.toList()
}
