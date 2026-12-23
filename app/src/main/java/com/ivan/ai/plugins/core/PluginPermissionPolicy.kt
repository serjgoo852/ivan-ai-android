package com.ivan.ai.plugins.core
import com.ivan.ai.plugins.api.PluginPermission
class PluginPermissionPolicy {
 fun allows(required:Set<PluginPermission>,granted:Set<PluginPermission>):Boolean=granted.containsAll(required)
}
