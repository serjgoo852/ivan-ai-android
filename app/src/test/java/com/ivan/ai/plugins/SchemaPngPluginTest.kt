package com.ivan.ai.plugins
import com.ivan.ai.plugins.api.PluginResult
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import org.junit.Assert.*
import org.junit.Test
class SchemaPngPluginTest {
 @Test fun descriptorIsLocalAndNeedsNoPermissions() {
  val plugin=SchemaPngPlugin()
  assertEquals("diagram.png",plugin.descriptor.id)
  assertTrue(plugin.descriptor.requiredPermissions.isEmpty())
  assertTrue(plugin.descriptor.enabledByDefault)
 }
 @Test fun rejectsUnknownTool() {
  val result=SchemaPngPlugin().execute(null,"unknown",emptyMap())
  assertEquals("NOT_FOUND",(result as PluginResult.Failure).code)
 }
 @Test fun rejectsEmptyDiagram() {
  val result=SchemaPngPlugin().execute(null,SchemaPngPlugin.TOOL_RENDER,mapOf("title" to "Test","nodes" to " \n "))
  assertTrue(result is PluginResult.Failure)
 }
}
