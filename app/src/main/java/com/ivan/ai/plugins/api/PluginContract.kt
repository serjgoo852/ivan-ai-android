package com.ivan.ai.plugins.api
import android.content.Context
/** Implementations are compiled into the APK. External executable content is never loaded. */
interface PluginContract {
 val descriptor:PluginDescriptor
 fun execute(context:Context?,toolId:String,input:Map<String,String>):PluginResult
}
