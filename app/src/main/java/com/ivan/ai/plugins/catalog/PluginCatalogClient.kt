package com.ivan.ai.plugins.catalog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
data class PluginCatalogEntry(val id:String,val title:String,val description:String,val packageFile:String,val sha256:String)
class PluginCatalogClient{
 companion object{private const val BASE_URL="https://raw.githubusercontent.com/serjgoo852/ivan-ai-android/refs/heads/feature/professional-diagram-plugin/plugins/";private const val MAX_CATALOG_BYTES=65536}
 fun fetchCatalog():List<PluginCatalogEntry>{
  val a=JSONObject(readHttps(BASE_URL+"catalog.json",MAX_CATALOG_BYTES)).getJSONArray("plugins")
  require(a.length() in 1..PluginPackage.MAX_PACKAGES){"Invalid catalog size."}
  return(0 until a.length()).map{i->val o=a.getJSONObject(i);val file=o.getString("packageFile");val hash=o.getString("sha256").lowercase()
   require(file.matches(Regex("[a-z0-9][a-z0-9._-]{1,80}\\.json"))&&hash.matches(Regex("[a-f0-9]{64}"))){"Invalid catalog package."}
   PluginCatalogEntry(o.getString("id"),o.getString("title"),o.getString("description"),file,hash)}
 }
 fun downloadFromUrl(address:String):PluginPackage{val u=URL(address.trim());require(u.protocol=="https"&&u.userInfo==null&&(u.port==-1||u.port==443)&&u.host.isNotBlank()){"Only direct HTTPS links are supported."};require(u.host !in setOf("localhost","127.0.0.1","10.0.2.2")){"Local addresses are not allowed."};return PluginPackage.parse(readHttps(u.toString(),PluginPackage.MAX_PACKAGE_BYTES,true))}
 fun download(e:PluginCatalogEntry):PluginPackage{
  val bytes=readHttps(BASE_URL+"packages/"+e.packageFile,PluginPackage.MAX_PACKAGE_BYTES).toByteArray(Charsets.UTF_8)
  val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
  require(hash==e.sha256){"Plugin package checksum mismatch."};val p=PluginPackage.parse(String(bytes,Charsets.UTF_8))
  require(p.id==e.id&&p.title==e.title){"Package metadata mismatch."};return p
 }
 private fun readHttps(address:String,max:Int,any:Boolean=false):String{
  val u=URL(address);require(u.protocol=="https"&&(u.host=="raw.githubusercontent.com"||any)){"Untrusted plugin host."}
  val c=(u.openConnection() as HttpURLConnection).apply{connectTimeout=12000;readTimeout=20000;requestMethod="GET";instanceFollowRedirects=false;setRequestProperty("User-Agent","IvanAI-PluginCatalog/1")}
  try{require(c.responseCode==200){"Catalog server returned HTTP "+c.responseCode};val b=c.inputStream.use{i->val o=java.io.ByteArrayOutputStream();val buf=ByteArray(4096);var n=0;while(true){val k=i.read(buf);if(k<0)break;n+=k;require(n<=max){"Downloaded data too large."};o.write(buf,0,k)};o.toByteArray()};return String(b,Charsets.UTF_8)}finally{c.disconnect()}
 }
}
