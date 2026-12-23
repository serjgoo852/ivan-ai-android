package com.ivan.ai.plugins.builtin
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.ByteArrayOutputStream
object SchemaPngRenderer {
 const val MAX_NODES=12
 const val MAX_LABEL_LENGTH=100
 fun normalizeNodes(rawNodes:String):List<String> {
  val nodes=rawNodes.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
  require(nodes.isNotEmpty() && nodes.size<=MAX_NODES) { "Enter between 1 and $MAX_NODES blocks." }
  require(nodes.all { it.length<=MAX_LABEL_LENGTH }) { "Each block must be $MAX_LABEL_LENGTH characters or fewer." }
  return nodes
 }
 fun renderPng(title:String,rawNodes:String):ByteArray {
  val nodes=normalizeNodes(rawNodes)
  val safeTitle=title.trim().take(80).ifBlank { "Схема" }
  val width=1200
  val nodeWidth=860f
  val nodeHeight=104f
  val gap=66f
  val top=190f
  val height=(top+nodes.size*(nodeHeight+gap)+70f).toInt()
  val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(bitmap)
  canvas.drawColor(0xFFF5F7FB.toInt())
  val titlePaint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
   color=0xFF17243A.toInt(); textSize=46f; textAlign=Paint.Align.CENTER
   typeface=android.graphics.Typeface.create("sans-serif",android.graphics.Typeface.BOLD)
  }
  canvas.drawText(safeTitle,width/2f,92f,titlePaint)
  val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xFFFFFFFF.toInt(); style=Paint.Style.FILL }
  val border=Paint(Paint.ANTI_ALIAS_FLAG).apply {
   color=0xFF287A88.toInt(); style=Paint.Style.STROKE; strokeWidth=4f
  }
  val text=Paint(Paint.ANTI_ALIAS_FLAG).apply {
   color=0xFF17243A.toInt(); textSize=31f; textAlign=Paint.Align.CENTER
   typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
  }
  val arrow=Paint(Paint.ANTI_ALIAS_FLAG).apply {
   color=0xFF64748B.toInt(); strokeWidth=5f; style=Paint.Style.STROKE
  }
  val left=(width-nodeWidth)/2f
  nodes.forEachIndexed { index,label ->
   val y=top+index*(nodeHeight+gap)
   val rect=RectF(left,y,left+nodeWidth,y+nodeHeight)
   canvas.drawRoundRect(rect,24f,24f,fill); canvas.drawRoundRect(rect,24f,24f,border)
   text.textSize=if(label.isEmpty()) 31f else minOf(31f,(nodeWidth-64f)/label.length*1.75f)
   canvas.drawText(label,width/2f,y+64f,text)
   if(index<nodes.lastIndex) {
    val cx=width/2f; val sy=y+nodeHeight+8f; val ey=y+nodeHeight+gap-24f
    canvas.drawLine(cx,sy,cx,ey,arrow)
    canvas.drawLine(cx,ey,cx-13f,ey+15f,arrow); canvas.drawLine(cx,ey,cx+13f,ey+15f,arrow)
   }
  }
  return ByteArrayOutputStream().use { out ->
   check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out)) { "PNG encoding failed." }
   bitmap.recycle()
   out.toByteArray()
  }
 }
}
