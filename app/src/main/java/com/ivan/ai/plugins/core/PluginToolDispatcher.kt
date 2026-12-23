package com.ivan.ai.plugins.core
import android.content.Context
import com.ivan.ai.plugins.api.PluginPermission
import com.ivan.ai.plugins.api.PluginResult
class PluginToolDispatcher(
 private val registry:PluginRegistry,
 private val enabledState:PluginEnabledState,
 private val permissionPolicy:PluginPermissionPolicy=PluginPermissionPolicy(),
 private val grantedPermissions:Set<PluginPermission> = emptySet()
) {
 fun dispatch(context:Context?,pluginId:String,toolId:String,input:Map<String,String>):PluginResult {
  val plugin=registry.find(pluginId)
   ?: return PluginResult.Failure("Plugin or tool is not registered.","NOT_FOUND")
  val descriptor=plugin.descriptor
  if(descriptor.tools.none { it.id==toolId }) return PluginResult.Failure("Plugin or tool is not registered.","NOT_FOUND")
  if(!enabledState.isEnabled(descriptor)) return PluginResult.Failure("Plugin is disabled.","DISABLED")
  if(!permissionPolicy.allows(descriptor.requiredPermissions,grantedPermissions))
   return PluginResult.Failure("Required permissions are missing.","PERMISSION_DENIED")
  return runCatching { plugin.execute(context,toolId,input) }
   .getOrElse { PluginResult.Failure(it.message ?: "Plugin execution failed.","EXECUTION_ERROR") }
 }
}
