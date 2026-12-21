package com.ivan.ai.plugins.catalog
import android.content.Context
import com.ivan.ai.plugins.api.*
import com.ivan.ai.plugins.builtin.ProfessionalDiagramRenderer
import com.ivan.ai.plugins.builtin.SchemaPngRenderer
class DownloadedSchemaPngPlugin(val pack:PluginPackage):PluginContract{
 override val descriptor=PluginDescriptor(id=pack.id,title=pack.title,version=pack.version,description=pack.description,tools=listOf(PluginToolDescriptor(TOOL_RENDER,"Создать PNG","Создаёт схему по установленному шаблону.")),enabledByDefault=true)
 override fun execute(context:Context?,toolId:String,input:Map<String,String>):PluginResult{
  if(toolId!=TOOL_RENDER)return PluginResult.Failure("Unknown tool.","NOT_FOUND")
  return runCatching{
   val title=input["title"].orEmpty().ifBlank{pack.templateTitle};val nodes=input["nodes"].orEmpty().ifBlank{pack.templateNodes.joinToString("\n")}
   val bytes=if(pack.engine==PluginPackage.ENGINE_DIAGRAM_PRO)ProfessionalDiagramRenderer.renderPng(title,nodes,pack.layout,pack.theme)else SchemaPngRenderer.renderPng(title,nodes)
   PluginResult.Success("PNG diagram created.",bytes,"image/png")
  }.getOrElse{PluginResult.Failure(it.message?:"Could not render diagram.","RENDER_FAILED")}
 }
 companion object{const val TOOL_RENDER="render"}
}
