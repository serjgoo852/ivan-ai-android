package com.ivan.ai.plugins
import com.ivan.ai.plugins.api.PluginPermission
import com.ivan.ai.plugins.core.PluginPermissionPolicy
import org.junit.Assert.*
import org.junit.Test
class PluginPermissionPolicyTest {
 private val policy=PluginPermissionPolicy()
 @Test fun allowsNoPermissionPlugin() { assertTrue(policy.allows(emptySet(),emptySet())) }
 @Test fun deniesMissingPermission() { assertFalse(policy.allows(setOf(PluginPermission.FILE_READ),emptySet())) }
 @Test fun requiresEveryPermission() {
  assertTrue(policy.allows(setOf(PluginPermission.FILE_READ,PluginPermission.FILE_WRITE),
   setOf(PluginPermission.FILE_READ,PluginPermission.FILE_WRITE,PluginPermission.NETWORK)))
 }
}
