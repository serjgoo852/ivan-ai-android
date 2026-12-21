package com.ivan.ai.plugins.catalog
import org.json.JSONObject
data class PluginPackage(val id:String,val title:String,val description:String,val version:String,val engine:String,val templateTitle:String,val templateNodes:List<String>,val layout:String=LAYOUT_VERTICAL,val theme:String=THEME_NAVY){
 companion object{
  const val ENGINE_SCHEMA_PNG="schema_png";const val ENGINE_DIAGRAM_PRO="diagram_pro"
  const val LAYOUT_VERTICAL="vertical";const val LAYOUT_HORIZONTAL="horizontal"
  const val THEME_NAVY="navy";const val THEME_EMERALD="emerald";const val THEME_VIOLET="violet"
  const val MAX_PACKAGE_BYTES=32*1024;const val MAX_PACKAGES=30
  fun parse(json:String):PluginPackage{
   require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_PACKAGE_BYTES){"Plugin package is empty or too large."}
   val o=JSONObject(json);val id=o.getString("id");val title=o.getString("title").trim();val desc=o.getString("description").trim()
   val version=o.getString("version").trim();val engine=o.getString("engine");val template=o.getString("templateTitle").trim()
   val arr=o.getJSONArray("templateNodes");val layout=o.optString("layout",LAYOUT_VERTICAL);val theme=o.optString("theme",THEME_NAVY)
   require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))){"Invalid plugin id."}
   require(title.isNotBlank()&&title.length<=80&&desc.isNotBlank()&&desc.length<=240){"Invalid plugin metadata."}
   require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+"))){"Invalid version."}
   require(engine==ENGINE_SCHEMA_PNG||engine==ENGINE_DIAGRAM_PRO){"Unsupported engine."}
   require(template.isNotBlank()&&template.length<=80&&arr.length() in 1..12){"Invalid template."}
   require(layout==LAYOUT_VERTICAL||layout==LAYOUT_HORIZONTAL){"Invalid layout."}
   require(theme in setOf(THEME_NAVY,THEME_EMERALD,THEME_VIOLET)){"Invalid theme."}
   val nodes=(0 until arr.length()).map{i->arr.getString(i).trim().also{require(it.isNotBlank()&&it.length<=100){"Invalid node."}}}
   return PluginPackage(id,title,desc,version,engine,template,nodes,layout,theme)
  }
 }
 fun toJson()=JSONObject().apply{put("id",id);put("title",title);put("description",description);put("version",version);put("engine",engine);put("templateTitle",templateTitle);put("templateNodes",org.json.JSONArray(templateNodes));put("layout",layout);put("theme",theme)}.toString()
}
