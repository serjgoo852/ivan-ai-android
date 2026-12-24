package com.ivan.ai.plugins.notes

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Bounded reader for a Notes JSON package. Validates the SAF metadata and file signature
 * before constructing a String or invoking the JSON parser.
 */
object NotesPackageImportReader {
    private const val PREFIX_BYTES = 4096

    fun parse(input: InputStream, mimeType: String?, displayName: String?): NotesPackage {
        val name = displayName.orEmpty().trim()
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = mimeType.orEmpty().substringBefore(';').trim().lowercase()

        require(extension != "pdf" && mime != "application/pdf") {
            "Выбран PDF-файл. Для импорта заметок выберите JSON-пакет ivan-notes.json."
        }
        val jsonMime = mime == "application/json" || mime == "text/json" || mime.endsWith("+json")
        val genericMime = mime.isBlank() || mime == "application/octet-stream" || mime == "text/plain"
        require((extension == "json" && genericMime) ||
            (jsonMime && (extension.isBlank() || extension == "json"))) {
            "Неподдерживаемый файл. Для импорта заметок выберите JSON-пакет (.json)."
        }

        val output = ByteArrayOutputStream()
        val prefix = ByteArray(PREFIX_BYTES)
        var prefixSize = 0
        while (prefixSize < prefix.size) {
            val count = input.read(prefix, prefixSize, prefix.size - prefixSize)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                require(prefixSize + 1 <= NotesPackage.MAX_PACKAGE_BYTES) {
                    "JSON-пакет заметок превышает лимит 512 КиБ."
                }
                prefix[prefixSize++] = single.toByte()
                continue
            }
            prefixSize += count
            require(prefixSize <= NotesPackage.MAX_PACKAGE_BYTES) {
                "JSON-пакет заметок превышает лимит 512 КиБ."
            }
            // Stop as soon as a complete JSON opening is visible; the prefix remains bounded.
            val first = firstNonWhitespace(prefix, prefixSize)
            if (first >= 0) {
                // A SAF provider may deliver a signature one byte at a time. Give a
                // possible "%PDF-" header enough bytes to identify it before rejecting.
                if (prefix[first] == '%'.code.toByte() && prefixSize < first + 5) continue
                validateHeader(prefix, prefixSize, first)
                break
            }
        }
        require(prefixSize > 0) { "Выбран пустой файл. Ожидается JSON-пакет заметок." }
        val first = firstNonWhitespace(prefix, prefixSize)
        require(first >= 0) { "Выбран пустой файл. Ожидается JSON-пакет заметок." }
        validateHeader(prefix, prefixSize, first)
        output.write(prefix, 0, prefixSize)

        val buffer = ByteArray(8192)
        var total = prefixSize
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                require(total + 1 <= NotesPackage.MAX_PACKAGE_BYTES) {
                    "JSON-пакет заметок превышает лимит 512 КиБ."
                }
                output.write(single)
                total++
                continue
            }
            require(total + count <= NotesPackage.MAX_PACKAGE_BYTES) {
                "JSON-пакет заметок превышает лимит 512 КиБ."
            }
            output.write(buffer, 0, count)
            total += count
        }

        val bytes = output.toByteArray()
        require(bytes.isNotEmpty()) { "Выбран пустой файл. Ожидается JSON-пакет заметок." }
        require(bytes.none { value ->
            val byte = value.toInt() and 0xff
            byte == 0 || (byte < 0x20 && byte != 0x09 && byte != 0x0a && byte != 0x0d)
        }) { "Файл содержит бинарные данные, а не JSON-пакет заметок." }
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val json = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            NotesPackage.parse(json)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException(
                error.message?.takeIf { it.isNotBlank() } ?: "Не удалось разобрать JSON-пакет заметок.",
                error
            )
        } catch (error: Exception) {
            throw IllegalArgumentException("Файл не является корректным JSON-пакетом заметок.", error)
        }
    }

    private fun firstNonWhitespace(bytes: ByteArray, size: Int): Int {
        var index = 0
        if (size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()) {
            index = 3
        }
        while (index < size) {
            val value = bytes[index].toInt() and 0xff
            if (value != 0x20 && value != 0x09 && value != 0x0a && value != 0x0d) break
            index++
        }
        return if (index == size) -1 else index
    }

    private fun validateHeader(bytes: ByteArray, size: Int, first: Int) {
        val header = String(bytes, 0, size, StandardCharsets.ISO_8859_1)
        val trimmed = header.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        require(!trimmed.startsWith("%PDF-", ignoreCase = true)) {
            "Выбран PDF-файл. Для импорта заметок выберите JSON-пакет ivan-notes.json."
        }
        for (index in 0 until size) {
            val value = bytes[index].toInt() and 0xff
            require(value == 0x09 || value == 0x0a || value == 0x0d || value >= 0x20) {
                "Файл содержит бинарный заголовок, а не JSON-пакет заметок."
            }
        }
        require(bytes[first] == '{'.code.toByte()) {
            "Файл не похож на JSON-пакет заметок. Выберите файл ivan-notes.json."
        }
    }
}
