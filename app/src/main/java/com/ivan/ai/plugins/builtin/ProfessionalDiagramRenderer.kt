package com.ivan.ai.plugins.builtin
import android.graphics.*
import java.io.ByteArrayOutputStream

/** Offline high-resolution presentation renderer for process diagrams. */
object ProfessionalDiagramRenderer {
 data class Colors(val accent:Int,val soft:Int,val ink:Int,val muted:Int,val bg:Int)
 fun normalizeNodes(raw:String):List<String> {
  val n=raw.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
  require(n.isNotEmpty()&&n.size<=12){"Добавьте от 1 до 12 этапов."}
  require(n.all{it.length<=100}){"Название этапа слишком длинное."};return n
 }
 fun renderPng(title:String,raw:String,layout:String,theme:String):ByteArray {
  val nodes=normalizeNodes(raw);require(layout=="vertical"||layout=="horizontal"){"Неизвестная компоновка."}
  val p=colors(theme);val h=layout=="horizontal";val cw=if(h)390f else 1120f;val ch=if(h)230f else 150f;val gap=if(h)58f else 48f
  val w=if(h)(600f+nodes.size*cw+(nodes.size-1)*gap).toInt() else 1600
  val ht=if(h)920 else 330+nodes.size*(ch+gap).toInt();require(w<=12000&&ht<=5200){"Диаграмма слишком большая."}
  val bitmap=Bitmap.createBitmap(w,ht,Bitmap.Config.ARGB_8888)
  try {
   val c=Canvas(bitmap);c.drawColor(p.bg)
   val eyebrow=paint(p.accent,20f,true).apply{textAlign=Paint.Align.CENTER;letterSpacing=.12f}
   val heading=paint(p.ink,58f,true).apply{textAlign=Paint.Align.CENTER}
   val sub=paint(p.muted,21f,false).apply{textAlign=Paint.Align.CENTER}
   c.drawText("IVAN AI  /  PROCESS DESIGN",w/2f,88f,eyebrow)
   c.drawText(title.trim().take(80).ifBlank{"Карта процесса"},w/2f,174f,heading)
   c.drawText(nodes.size.toString()+" ЭТАПОВ  •  СХЕМА ПРОЦЕССА",w/2f,222f,sub)
   val shadow=Paint(3).apply{color=-1;style=Paint.Style.FILL;setShadowLayer(18f,0f,8f,0x180D1B2A)}
   val border=Paint(3).apply{color=0xFFE0E7EF.toInt();style=Paint.Style.STROKE;strokeWidth=2f}
   val accent=Paint(3).apply{color=p.accent};val soft=Paint(3).apply{color=p.soft}
   val line=Paint(3).apply{color=p.accent;strokeWidth=7f;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND}
   val num=paint(p.accent,24f,true).apply{textAlign=Paint.Align.CENTER}
   val label=paint(p.ink,if(h)26f else 34f,true).apply{textAlign=Paint.Align.CENTER}
   nodes.forEachIndexed{i,s->
    val x=if(h)300f+i*(cw+gap) else(w-cw)/2f;val y=if(h)410f else 290f+i*(ch+gap)
    val r=RectF(x,y,x+cw,y+ch);c.drawRoundRect(r,28f,28f,shadow);shadow.clearShadowLayer();c.drawRoundRect(r,28f,28f,border)
    c.drawRoundRect(RectF(x,y,x+12f,y+ch),8f,8f,accent)
    val badge=RectF(x+30f,y+28f,x+88f,y+86f);c.drawRoundRect(badge,18f,18f,soft)
    c.drawText((i+1).toString().padStart(2,'0'),badge.centerX(),badge.centerY()+8f,num)
    val lines=wrap(s,label,cw-(if(h)48f else 150f)).take(3);val lh=if(h)36f else 46f
    val ty=r.centerY()-(lines.size-1)*lh/2f+12f
    lines.forEachIndexed{j,t->c.drawText(t,r.centerX()+18f,ty+j*lh,label)}
    if(i<nodes.lastIndex){if(h){val m=r.centerY();c.drawLine(r.right+10f,m,r.right+gap-22f,m,line);arrow(c,r.right+gap-22f,m,true,p.accent)}else{val cx=r.centerX();c.drawLine(cx,r.bottom+8f,cx,r.bottom+gap-20f,line);arrow(c,cx,r.bottom+gap-20f,false,p.accent)}}
   }
   c.drawText("Создано локально в Ivan AI",w/2f,ht-38f,paint(p.muted,18f,false).apply{textAlign=Paint.Align.CENTER})
   return ByteArrayOutputStream().use{out->check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));out.toByteArray()}
  }finally{bitmap.recycle()}
 }
 private fun colors(t:String)=when(t){"emerald"->Colors(0xFF087F68.toInt(),0xFFE0F4EF.toInt(),0xFF102A27.toInt(),0xFF627A75.toInt(),0xFFF3F8F6.toInt());"violet"->Colors(0xFF6554C0.toInt(),0xFFEDE9FF.toInt(),0xFF211B3A.toInt(),0xFF746E87.toInt(),0xFFF7F6FB.toInt());else->Colors(0xFF2563A6.toInt(),0xFFE4EFFB.toInt(),0xFF14263D.toInt(),0xFF68788B.toInt(),0xFFF4F7FB.toInt())}
 private fun paint(color:Int,size:Float,bold:Boolean)=Paint(3).apply{this.color=color;textSize=size;typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)}
 private fun wrap(s:String,p:Paint,max:Float):List<String>{val out=mutableListOf<String>();var line="";s.split(Regex("\\s+")).forEach{word->val next=if(line.isEmpty())word else line+" "+word;if(line.isNotEmpty()&&p.measureText(next)>max){out+=line;line=word}else line=next};if(line.isNotEmpty())out+=line;return out.ifEmpty{listOf(s)}}
 private fun arrow(c:Canvas,x:Float,y:Float,h:Boolean,color:Int){val p=Path();if(h){p.moveTo(x,y);p.lineTo(x-20f,y-14f);p.lineTo(x-20f,y+14f)}else{p.moveTo(x,y);p.lineTo(x-14f,y-20f);p.lineTo(x+14f,y-20f)};p.close();c.drawPath(p,Paint(3).apply{this.color=color})}
}
