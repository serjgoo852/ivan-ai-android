package com.ivan.ai.plugins.radio

/** Validates an audio response by MIME type and, for generic binary responses, file signature. */
internal object RadioAudioFileValidator {
    fun isSupported(contentType: String?, prefix: ByteArray): Boolean {
        if (prefix.isEmpty() || looksLikeText(prefix)) return false
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase()
        if (mime.startsWith("audio/")) return true
        if (mime !in setOf("", "application/octet-stream", "binary/octet-stream", "application/x-octet-stream")) {
            return false
        }
        return hasAudioSignature(prefix)
    }

    private fun looksLikeText(bytes: ByteArray): Boolean {
        val sample = bytes.take(16).toByteArray().toString(Charsets.ISO_8859_1)
            .trimStart('\u0000', ' ', '\t', '\r', '\n')
            .lowercase()
        return sample.startsWith("<") || sample.startsWith("{") || sample.startsWith("[")
    }

    private fun hasAudioSignature(bytes: ByteArray): Boolean {
        if (bytes.startsWithAscii("ID3") || bytes.startsWithAscii("OggS") ||
            bytes.startsWithAscii("fLaC") ||
            (bytes.size >= 12 && bytes.startsWithAscii("RIFF", 0) && bytes.startsWithAscii("WAVE", 8))
        ) return true

        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xE0) == 0xE0
        ) return true // MPEG audio frame or ADTS AAC

        if (bytes.size >= 12 && bytes.startsWithAscii("ftyp", 4)) {
            val brand = bytes.copyOfRange(8, 12).toString(Charsets.ISO_8859_1)
            if (brand in setOf("M4A ", "M4B ", "M4P ", "F4A ", "F4B ")) return true
        }

        // ASF/WMA file header.
        val asf = byteArrayOf(
            0x30, 0x26, 0xB2.toByte(), 0x75, 0x8E.toByte(), 0x66,
            0xCF.toByte(), 0x11, 0xA6.toByte(), 0xD9.toByte(), 0x00, 0xAA.toByte(),
            0x00, 0x62, 0xCE.toByte(), 0x6C
        )
        return bytes.size >= asf.size && asf.indices.all { bytes[it] == asf[it] }
    }

    private fun ByteArray.startsWithAscii(value: String, offset: Int = 0): Boolean {
        if (size < offset + value.length) return false
        return value.indices.all { this[offset + it].toInt() == value[it].code }
    }
}
