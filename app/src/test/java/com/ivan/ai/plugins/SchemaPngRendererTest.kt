package com.ivan.ai.plugins
import com.ivan.ai.plugins.builtin.SchemaPngRenderer
import org.junit.Assert.*
import org.junit.Test
class SchemaPngRendererTest {
 @Test fun trimsAndSkipsEmptyLines() {
  assertEquals(listOf("Первый","Второй"),SchemaPngRenderer.normalizeNodes("  Первый  \n\n Второй "))
 }
 @Test fun rejectsMoreThanMaximumNodes() {
  val input=(1..13).joinToString("\n") { "Блок $it" }
  assertThrows(IllegalArgumentException::class.java) { SchemaPngRenderer.normalizeNodes(input) }
 }
 @Test fun rejectsOversizedLabel() {
  assertThrows(IllegalArgumentException::class.java) { SchemaPngRenderer.normalizeNodes("А".repeat(101)) }
 }
}
