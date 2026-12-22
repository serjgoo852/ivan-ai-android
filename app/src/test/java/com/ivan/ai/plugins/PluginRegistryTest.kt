package com.ivan.ai.plugins
import com.ivan.ai.plugins.api.*
import com.ivan.ai.plugins.core.PluginRegistry
import org.junit.Assert.*
import org.junit.Test
class PluginRegistryTest {
 private fun plugin(id:String)=object:PluginContract {
  override val descriptor=PluginDescriptor(id,id,"1.0","test",listOf(PluginToolDescriptor("run","Run","Test")))
  override fun execute(context:android.content.Context?,toolId:String,input:Map<String,String>)=PluginResult.Success("ok")
 }
 @Test fun registersAndFindsBuiltInPlugin() {
  val registry=PluginRegistry(); val plugin=plugin("test.plugin"); registry.register(plugin)
  assertNotNull(registry.find("test.plugin")); assertEquals(1,registry.all().size)
 }
 @Test fun rejectsDuplicatePluginIds() {
  val registry=PluginRegistry(); registry.register(plugin("test.plugin"))
  assertThrows(IllegalArgumentException::class.java) { registry.register(plugin("test.plugin")) }
 }
 @Test fun removesPluginFromRegistry() {
  val registry=PluginRegistry(); registry.register(plugin("test.plugin"))
  assertNotNull(registry.remove("test.plugin"))
  assertNull(registry.find("test.plugin"))
  assertTrue(registry.all().isEmpty())
 }
}
