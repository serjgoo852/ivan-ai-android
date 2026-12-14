package com.ivan.ai.attachment

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.googlecode.tesseract.android.TessBaseAPI
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Offline-only extraction for image attachments and common office documents.
 *
 * Gemma never receives image pixels. Images are summarized using bundled ML Kit
 * labels and local Tesseract OCR; PDFs are rendered and OCR'd; DOCX text is
 * extracted from its bounded XML package. The returned text is evidence/context,
 * not a claim that the language model directly saw the original file.
 */
internal object AttachmentContentExtractor {

    data class Result(
        val context: String? = null,
        val error: String? = null
    )

    private const val MAX_INPUT_BYTES = 20L * 1024L * 1024L
    private const val MAX_IMAGE_DIMENSION = 1_600
    private const val MAX_PDF_PAGE_WIDTH = 1_500
    private const val MAX_PDF_PAGE_HEIGHT = 2_000
    private const val MAX_PDF_PAGES = 3
    private const val MAX_DOCX_UNCOMPRESSED_BYTES = 25L * 1024L * 1024L
    private const val MAX_DOCX_XML_BYTES = 2 * 1024 * 1024
    private const val MAX_EXTRACTED_TEXT_CHARS = 10_000
    private const val RUS_MODEL_BYTES = 3_861_738L
    private const val ENG_MODEL_BYTES = 4_113_088L
    private const val OCR_DATA_DIRECTORY = "ivan-ocr"
    private const val OCR_LANGUAGE = "rus+eng"
    private val OCR_LOCK = Any()

    fun requiresPreprocessing(displayName: String, mimeType: String): Boolean {
        val extension = displayName.substringAfterLast('.', "").lowercase()
        return mimeType.startsWith("image/", ignoreCase = true) ||
            extension in IMAGE_EXTENSIONS ||
            extension == "pdf" ||
            mimeType.equals("application/pdf", ignoreCase = true) ||
            extension == "docx" ||
            mimeType.equals(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ignoreCase = true
            )
    }

    fun extract(
        context: Context,
        uri: Uri,
        displayName: String,
        mimeType: String
    ): Result {
        return try {
            enforceInputSize(context, uri)
            val extension = displayName.substringAfterLast('.', "").lowercase()
            when {
                mimeType.startsWith("image/", ignoreCase = true) || extension in IMAGE_EXTENSIONS ->
                    Result(context = analyzeImage(context, uri, displayName))
                extension == "pdf" || mimeType.equals("application/pdf", ignoreCase = true) ->
                    Result(context = analyzePdf(context, uri))
                extension == "docx" || mimeType.equals(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    ignoreCase = true
                ) -> Result(context = extractDocx(context, uri))
                else -> Result(error = "Этот формат пока не поддерживается.")
            }
        } catch (error: Exception) {
            Result(error = error.message?.take(240) ?: "Не удалось выполнить локальный анализ файла.")
        }
    }

    private fun enforceInputSize(context: Context, uri: Uri) {
        val size = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        }.getOrNull()
        if (size != null && size > MAX_INPUT_BYTES) {
            throw IOException("Файл больше 20 МБ. Для безопасной обработки выберите файл меньшего размера.")
        }
        if (size == null || size < 0L) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_INPUT_BYTES) {
                        throw IOException("Файл больше 20 МБ. Для безопасной обработки выберите файл меньшего размера.")
                    }
                }
            } ?: throw IOException("Не удалось проверить размер файла.")
        }
    }

    private fun analyzeImage(context: Context, uri: Uri, displayName: String): String {
        val bitmap = decodeImage(context, uri)
        try {
            val labelResult = runCatching { recognizeLabels(bitmap) }
            val ocrResult = runCatching { recognizeText(context, bitmap) }
            val labels = labelResult.getOrDefault(emptyList())
            val recognizedText = ocrResult.getOrDefault("")
            if (labels.isEmpty() && recognizedText.isBlank()) {
                throw IOException("Не удалось уверенно распознать объекты или текст на фотографии.")
            }

            val labelSummary = if (labels.isEmpty()) {
                if (labelResult.isFailure) "Локальная классификация объектов недоступна."
                else "Надёжные метки объектов не получены."
            } else {
                labels.sortedByDescending { it.confidence }
                    .take(MAX_IMAGE_LABELS)
                    .joinToString("; ") {
                        "${it.text} (${(it.confidence * 100).toInt()}%)"
                    }
            }
            val textSummary = when {
                recognizedText.isNotBlank() -> recognizedText.take(MAX_EXTRACTED_TEXT_CHARS)
                ocrResult.isFailure -> "Локальный OCR не выполнился; текст не подтверждён."
                else -> "Текст на изображении не обнаружен."
            }

            return buildString {
                append("Файл изображения «")
                append(displayName.take(120))
                append("». Возможные объекты по локальной классификации ML Kit: ")
                append(labelSummary)
                append("\nТекст, распознанный локальным OCR Tesseract (русский и английский):\n")
                append(textSummary)
                append("\nОграничения анализа: метки объектов вероятностные, OCR может ошибаться. ")
                append("Gemma получает только эти результаты, а не пиксели фотографии. ")
                append("Не делай выводов о деталях, которых нет в метках или распознанном тексте.")
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeImage(context: Context, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: throw IOException("Не удалось открыть изображение.")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Формат изображения не поддерживается или файл повреждён.")
        }

        var sampleSize = 1
        while (
            maxOf(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_IMAGE_DIMENSION
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: throw IOException("Не удалось декодировать изображение.")

        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        }
        if (matrix.isIdentity) return decoded
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (oriented !== decoded) decoded.recycle()
        return oriented
    }

    private fun recognizeLabels(bitmap: Bitmap): List<ImageLabel> {
        val options = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.35f)
            .build()
        val labeler = ImageLabeling.getClient(options)
        val latch = CountDownLatch(1)
        var labels: List<ImageLabel> = emptyList()
        var failure: Exception? = null
        try {
            labeler.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener {
                    labels = it
                    latch.countDown()
                }
                .addOnFailureListener {
                    failure = it
                    latch.countDown()
                }
            if (!latch.await(25, TimeUnit.SECONDS)) {
                throw IOException("Истекло время локального распознавания объектов.")
            }
            failure?.let { throw IOException("ML Kit: ${it.message ?: "ошибка анализа"}") }
            return labels
        } finally {
            labeler.close()
        }
    }

    private fun recognizeText(context: Context, bitmap: Bitmap): String = synchronized(OCR_LOCK) {
        ensureOcrModels(context)
        val api = TessBaseAPI()
        try {
            val dataPath = File(context.filesDir, OCR_DATA_DIRECTORY).absolutePath
            if (!api.init(dataPath, OCR_LANGUAGE)) {
                throw IOException("Не удалось инициализировать русский и английский OCR.")
            }
            api.setImage(bitmap)
            api.getUTF8Text().orEmpty().trim()
        } finally {
            api.recycle()
        }
    }

    private fun ensureOcrModels(context: Context) {
        val base = File(context.filesDir, OCR_DATA_DIRECTORY)
        val tessdata = File(base, "tessdata")
        if (!tessdata.exists() && !tessdata.mkdirs()) {
            throw IOException("Не удалось создать каталог локальных OCR-моделей.")
        }
        copyModelIfNeeded(context, tessdata, "rus.traineddata", RUS_MODEL_BYTES)
        copyModelIfNeeded(context, tessdata, "eng.traineddata", ENG_MODEL_BYTES)
    }

    private fun copyModelIfNeeded(
        context: Context,
        destinationDirectory: File,
        fileName: String,
        expectedBytes: Long
    ) {
        val destination = File(destinationDirectory, fileName)
        if (destination.isFile && destination.length() == expectedBytes) return
        val temporary = File(destinationDirectory, "$fileName.tmp")
        temporary.delete()
        context.assets.open("tessdata/$fileName").use { input ->
            FileOutputStream(temporary).use { output -> input.copyTo(output) }
        }
        if (temporary.length() != expectedBytes) {
            temporary.delete()
            throw IOException("Повреждена встроенная OCR-модель $fileName.")
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            throw IOException("Не удалось установить OCR-модель $fileName.")
        }
    }

    private fun analyzePdf(context: Context, uri: Uri): String {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Не удалось открыть PDF.")
        val extractedPages = mutableListOf<String>()
        var totalPages = 0
        PdfRenderer(descriptor).use { renderer ->
            totalPages = renderer.pageCount
            if (totalPages <= 0) throw IOException("PDF не содержит страниц.")
            val pagesToRead = minOf(totalPages, MAX_PDF_PAGES)
            for (index in 0 until pagesToRead) {
                val page = renderer.openPage(index)
                try {
                    val scale = minOf(
                        2f,
                        MAX_PDF_PAGE_WIDTH.toFloat() / page.width,
                        MAX_PDF_PAGE_HEIGHT.toFloat() / page.height
                    )
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val text = runCatching { recognizeText(context, bitmap) }.getOrDefault("")
                        if (text.isNotBlank()) extractedPages += "Страница ${index + 1}:\n$text"
                    } finally {
                        bitmap.recycle()
                    }
                } finally {
                    page.close()
                }
            }
        }
        if (extractedPages.isEmpty()) {
            throw IOException("На первых страницах PDF не удалось распознать текст.")
        }
        return buildString {
            append("Текст PDF, распознанный офлайн (первые ${minOf(totalPages, MAX_PDF_PAGES)} из $totalPages страниц):\n")
            append(extractedPages.joinToString("\n\n").take(MAX_EXTRACTED_TEXT_CHARS))
            if (totalPages > MAX_PDF_PAGES) {
                append("\n\nОстальные страницы не обрабатывались: лимит безопасной обработки — $MAX_PDF_PAGES страницы.")
            }
            append("\nOCR может ошибаться; сверяй важные числа и реквизиты с оригиналом.")
        }
    }

    private fun extractDocx(context: Context, uri: Uri): String {
        val documentXml = context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zip ->
                var totalUncompressed = 0L
                var document: ByteArray? = null
                var entry = zip.nextEntry
                while (entry != null) {
                    val isDocument = entry.name == "word/document.xml"
                    val output = if (isDocument) ByteArrayOutputStream() else null
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        totalUncompressed += count
                        if (totalUncompressed > MAX_DOCX_UNCOMPRESSED_BYTES) {
                            throw IOException("DOCX слишком велик после распаковки.")
                        }
                        if (output != null) {
                            if (output.size() + count > MAX_DOCX_XML_BYTES) {
                                throw IOException("Основной XML документа превышает безопасный лимит.")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                    if (output != null) document = output.toByteArray()
                    zip.closeEntry()
                    if (document != null) break
                    entry = zip.nextEntry
                }
                document
            }
        } ?: throw IOException("Не удалось открыть DOCX или найти word/document.xml.")

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setInput(ByteArrayInputStream(documentXml), "UTF-8")
        val text = StringBuilder()
        var insideText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && text.length < MAX_EXTRACTED_TEXT_CHARS) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                    "t" -> insideText = true
                    "tab" -> text.append('\t')
                    "br" -> text.append('\n')
                }
                XmlPullParser.TEXT -> if (insideText) text.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name.substringAfter(':')) {
                    "t" -> insideText = false
                    "p" -> text.append('\n')
                }
            }
            event = parser.next()
        }
        val extracted = text.toString().trim()
        if (extracted.isBlank()) throw IOException("В DOCX не найден читаемый текст.")
        return buildString {
            append("Текст документа DOCX:\n")
            append(extracted)
            append("\n\nВстроенные изображения документа отдельно не анализировались.")
        }
    }

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    private const val MAX_IMAGE_LABELS = 6
}
