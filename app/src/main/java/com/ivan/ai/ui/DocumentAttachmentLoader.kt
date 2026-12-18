package com.ivan.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.ivan.ai.R
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.max
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

/** Offline PDF/DOCX/text reader. Scanned PDF pages use the existing Gemma vision path. */
internal object DocumentAttachmentLoader {
    data class ReadResult(val text: String, val pageCount: Int = 0, val isScannedPdf: Boolean = false)

    private const val MAX_DOCUMENT_BYTES = 20 * 1024 * 1024
    private const val MAX_EXTRACTED_CHARS = 200_000
    private const val MAX_PDF_PAGES = 200
    private const val MAX_DOCX_XML_BYTES = 8 * 1024 * 1024
    private const val MAX_RENDER_DIMENSION = 1024
    private const val WORD_NAMESPACE = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private val pdfInitialized = AtomicBoolean(false)

    fun read(context: Context, uri: Uri, extension: String): ReadResult {
        val bytes = readBounded(context, uri)
        return when (extension.lowercase(Locale.ROOT)) {
            "pdf" -> readPdf(context, bytes)
            "docx" -> ReadResult(readDocx(context, bytes))
            else -> ReadResult(decodeText(context, bytes))
        }
    }

    fun renderRelevantPdfPageBytes(context: Context, uri: Uri, question: String): ByteArray? {
        val bytes = readBounded(context, uri)
        initializePdfBox(context)
        PDDocument.load(bytes).use { document ->
            val pageCount = document.numberOfPages
            if (pageCount <= 0) throw IOException(context.getString(R.string.file_empty_or_invalid))
            val requestedPage = requestedPageNumber(question)?.minus(1)
            if (requestedPage != null && requestedPage !in 0 until pageCount) {
                throw IOException(context.getString(R.string.pdf_page_not_found, pageCount))
            }
            val pageIndex = if (requestedPage != null) {
                requestedPage
            } else {
                firstPageRequiringVisualFallback(minOf(pageCount, MAX_PDF_PAGES)) { pageIndex ->
                    extractPageText(document, pageIndex)
                } ?: return null
            }
            val pageBox = document.getPage(pageIndex).mediaBox
            val longestSide = max(pageBox.width, pageBox.height).coerceAtLeast(1f)
            val renderScale = minOf(1.25f, MAX_RENDER_DIMENSION / longestSide)
            return PDFRenderer(document).renderImage(pageIndex, renderScale, ImageType.RGB).toBoundedPng(context)
        }
    }

    private fun readPdf(context: Context, bytes: ByteArray): ReadResult {
        initializePdfBox(context)
        PDDocument.load(bytes).use { document ->
            val pageCount = document.numberOfPages
            if (pageCount <= 0) throw IOException(context.getString(R.string.file_empty_or_invalid))
            val output = StringBuilder()
            var rejectedPageCount = 0
            for (page in 0 until minOf(pageCount, MAX_PDF_PAGES)) {
                val pageText = extractPageText(document, page).trim()
                if (!isUsablePdfExtractedText(pageText)) {
                    rejectedPageCount++
                    continue
                }
                if (output.isNotEmpty()) output.append("\n\n")
                output.append("[Страница ").append(page + 1).append("]\n").append(pageText)
                if (output.length >= MAX_EXTRACTED_CHARS) break
            }
            if (rejectedPageCount > 0 && output.isNotEmpty()) {
                output.append("\n\n[Часть страниц имеет повреждённый или нечитаемый текстовый слой; такие страницы следует читать по изображению.]")
            }
            if (pageCount > MAX_PDF_PAGES) {
                output.append("\n\n").append(context.getString(R.string.pdf_page_limit_notice, MAX_PDF_PAGES, pageCount))
            }
            val text = output.toString().take(MAX_EXTRACTED_CHARS)
            return ReadResult(text, pageCount, text.isBlank())
        }
    }

    private fun extractPageText(document: PDDocument, pageIndex: Int): String =
        PDFTextStripper().apply {
            startPage = pageIndex + 1
            endPage = pageIndex + 1
            sortByPosition = true
        }.getText(document)

    private fun initializePdfBox(context: Context) {
        if (pdfInitialized.compareAndSet(false, true)) {
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
            } catch (error: Throwable) {
                pdfInitialized.set(false)
                throw error
            }
        }
    }

    private fun requestedPageNumber(question: String): Int? {
        val value = question.lowercase(Locale.ROOT)
        Regex("(?:страниц[а-яё]*|page)\\s*(?:№|#)?\\s*(\\d+)").find(value)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return Regex("(\\d+)\\s*(?:страниц[а-яё]*|page)").find(value)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun readDocx(context: Context, bytes: ByteArray): String {
        val parts = linkedMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (!entry.isDirectory && (name == "word/document.xml" ||
                        name.matches(Regex("word/(header|footer)\\d+\\.xml")))
                ) {
                    val data = zip.readBounded(MAX_DOCX_XML_BYTES, context.getString(R.string.file_too_large))
                    total += data.size
                    if (total > MAX_DOCUMENT_BYTES) throw IOException(context.getString(R.string.file_too_large))
                    parts[name] = data
                }
                zip.closeEntry()
            }
        }
        if (!parts.containsKey("word/document.xml")) {
            throw IOException(context.getString(R.string.file_empty_or_invalid))
        }
        val ordered = parts.entries.sortedWith(
            compareBy<Map.Entry<String, ByteArray>> { if (it.key == "word/document.xml") 0 else 1 }.thenBy { it.key }
        )
        val text = ordered.joinToString("\n") { (_, xml) -> extractWordXml(xml) }
            .trim().take(MAX_EXTRACTED_CHARS)
        if (text.isBlank()) throw IOException(context.getString(R.string.file_empty_or_invalid))
        return text
    }

    private fun extractWordXml(xml: ByteArray): String {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")
        val output = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when {
                    parser.name == "tab" && parser.namespace == WORD_NAMESPACE -> output.append('\t')
                    parser.name == "br" && parser.namespace == WORD_NAMESPACE -> output.append('\n')
                }
                XmlPullParser.TEXT -> output.append(parser.text)
                XmlPullParser.END_TAG -> if (parser.name == "p" && parser.namespace == WORD_NAMESPACE) {
                    output.append('\n')
                }
            }
            if (output.length >= MAX_EXTRACTED_CHARS) break
            event = parser.next()
        }
        return output.toString()
    }

    private fun decodeText(context: Context, bytes: ByteArray): String {
        if (bytes.isEmpty()) throw IOException(context.getString(R.string.file_empty_or_invalid))
        val decoded = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            else -> decodeUtf8OrWindows1251(bytes)
        }.trim()
        if (decoded.isBlank()) throw IOException(context.getString(R.string.file_empty_or_invalid))
        return decoded.take(MAX_EXTRACTED_CHARS)
    }

    private fun decodeUtf8OrWindows1251(bytes: ByteArray): String = try {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        String(bytes, charset("windows-1251"))
    }

    private fun readBounded(context: Context, uri: Uri): ByteArray =
        (context.contentResolver.openInputStream(uri) ?: throw IOException(context.getString(R.string.file_open_error)))
            .use { it.readBounded(MAX_DOCUMENT_BYTES, context.getString(R.string.file_too_large)) }

    private fun java.io.InputStream.readBounded(limit: Int, limitMessage: String = "Document part exceeds the safe size limit."): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) throw IOException(limitMessage)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun Bitmap.toBoundedPng(context: Context): ByteArray {
        var working = this
        try {
            val scale = minOf(MAX_RENDER_DIMENSION.toFloat() / width, MAX_RENDER_DIMENSION.toFloat() / height, 1f)
            if (scale < 1f) {
                val resized = Bitmap.createScaledBitmap(
                    working, (width * scale).toInt().coerceAtLeast(1),
                    (height * scale).toInt().coerceAtLeast(1), true
                )
                if (resized !== working) working.recycle()
                working = resized
            }
            return ByteArrayOutputStream().use { output ->
                if (!working.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw IOException(context.getString(R.string.file_read_error))
                }
                output.toByteArray().also {
                    if (it.size > 6 * 1024 * 1024) throw IOException(context.getString(R.string.file_too_large))
                }
            }
        } finally {
            if (!working.isRecycled) working.recycle()
        }
    }
}
