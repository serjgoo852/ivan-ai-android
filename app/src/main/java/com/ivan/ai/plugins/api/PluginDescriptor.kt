package com.ivan.ai.plugins.api

data class PluginToolDescriptor(val id:String,val title:String,val description:String)
enum class PluginPermission { FILE_READ, FILE_WRITE, NETWORK }
data class PluginDescriptor(
 val id:String,val title:String,val version:String,val description:String,
 val tools:List<PluginToolDescriptor>,val requiredPermissions:Set<PluginPermission> = emptySet(),
 val enabledByDefault:Boolean = false
) {
 init {
  require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))) { "Invalid plugin id" }
  require(version.isNotBlank())
  require(tools.map { it.id }.distinct().size == tools.size) { "Duplicate tool id" }
 }
}
