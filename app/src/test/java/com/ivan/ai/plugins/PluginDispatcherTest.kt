package com.ivan.ai.plugins
import com.ivan.ai.plugins.api.*
import com.ivan.ai.plugins.core.*
import org.junit.Assert.assertEquals
import org.junit.Test
class PluginDispatcherTest {
 private val plugin=object:PluginContract {
  override val descriptor=PluginDescriptor("test.plugin","Test","1.0","test",listOf(PluginToolDescriptor("run","Run","Test")))
  override fun execute(context:android.content.Context?,toolId:String,input:Map<String,String>)=PluginResult.Success("executed")
 }
 private fun state(enabled:Boolean)=object:PluginEnabledState {
  override fun isEnabled(descriptor:PluginDescriptor)=enabled
 }
 @Test fun refusesDisabledPlugin() {
  val registry=PluginRegistry().apply { register(plugin) }
  val result=PluginToolDispatcher(registry,state(false)).dispatch(null,"test.plugin","run",emptyMap())
  assertEquals("DISABLED",(result as PluginResult.Failure).code)
 }
 @Test fun refusesUnregisteredTool() {
  val registry=PluginRegistry().apply { register(plugin) }
  val result=PluginToolDispatcher(registry,state(true)).dispatch(null,"test.plugin","missing",emptyMap())
  assertEquals("NOT_FOUND",(result as PluginResult.Failure).code)
 }
 @Test fun executesRegisteredEnabledTool() {
  val registry=PluginRegistry().apply { register(plugin) }
  val result=PluginToolDispatcher(registry,state(true)).dispatch(null,"test.plugin","run",emptyMap())
  assertEquals("executed",(result as PluginResult.Success).message)
 }
}
