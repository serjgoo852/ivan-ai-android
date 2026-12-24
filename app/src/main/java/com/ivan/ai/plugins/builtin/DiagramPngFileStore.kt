package com.ivan.ai.plugins.builtin

import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Stores chat-result images under filesDir rather than cacheDir.
 * Files remain available for persisted chat history until the app's private data is cleared.
 */
class DiagramPngFileStore(private val directory: File) {
    fun save(bytes: ByteArray): File {
        require(isPng(bytes)) { "The renderer did not return a valid PNG file." }
        require(bytes.size <= MAX_PNG_BYTES) { "The generated PNG is too large." }
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Could not create the diagram storage directory.")
        }

        val name = "diagram_${System.currentTimeMillis()}_${sequence.incrementAndGet()}.png"
        val destination = File(directory, name)
        val temporary = File(directory, "$name.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Could not finalize the diagram file.")
            }
            return destination
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    companion object {
        const val MAX_PNG_BYTES = 16 * 1024 * 1024
        private val sequence = AtomicLong()

        private fun isPng(bytes: ByteArray): Boolean =
            bytes.size >= PNG_SIGNATURE.size && PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] }

        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
    }
}
