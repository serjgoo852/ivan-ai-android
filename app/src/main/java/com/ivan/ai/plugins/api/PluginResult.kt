package com.ivan.ai.plugins.api
sealed class PluginResult {
 data class Success(val message:String,val outputBytes:ByteArray?=null,val mimeType:String?=null):PluginResult()
 data class Failure(val message:String,val code:String):PluginResult()
}
