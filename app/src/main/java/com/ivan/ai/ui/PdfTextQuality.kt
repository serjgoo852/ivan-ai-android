package com.ivan.ai.ui

/**
 * Rejects PDF text layers that are technically non-empty but clearly damaged by
 * broken font maps, replacement glyphs, private-use glyphs or UTF-8 mojibake.
 * A rejected page is sent through the existing PDF page-rendering vision path.
 */
internal fun isUsablePdfExtractedText(text: String): Boolean {
    val value = text.trim()
    if (value.isEmpty()) return false

    val visible = value.filterNot(Char::isWhitespace)
    if (visible.length < 3) return false

    val letterOrDigitCount = visible.count(Char::isLetterOrDigit)
    if (letterOrDigitCount < 3 || letterOrDigitCount.toDouble() / visible.length < 0.35) {
        return false
    }

    val suspiciousCount = value.count { char ->
        char == '\uFFFD' ||
            char in '\uE000'..'\uF8FF' ||
            char in '\uFDD0'..'\uFDEF' ||
            (char.isISOControl() && !char.isWhitespace()) ||
            char in '\u200B'..'\u200F' ||
            char in '\u202A'..'\u202E'
    }
    if (suspiciousCount > 0) {
        return false
    }

    // Common UTF-8 decoded as Windows-1251/Latin-1 sequences seen in damaged PDF font maps.
    val mojibake = Regex(
        """(?:Р[џЃЎ°ёµЅє]|С[Ђѓ‚„…†‡€‰‹Љ]|Р Р°|РЎР|Ð[\x80-\xBF]|Ñ[\x80-\xBF]|Ã[\x80-\xBF]|Â[\x80-\xBF]|â€|ï¿½)""",
        RegexOption.IGNORE_CASE
    )
    if (mojibake.containsMatchIn(value)) return false

    return true
}

/** Zero-based index of the first page that must be rendered instead of trusting PDF text. */
internal fun firstPageRequiringVisualFallback(pageTexts: List<String>): Int? =
    pageTexts.indexOfFirst { !isUsablePdfExtractedText(it) }.takeIf { it >= 0 }

/** Streaming overload avoids retaining extracted text for every page in a large PDF. */
internal fun firstPageRequiringVisualFallback(pageCount: Int, pageTextAt: (Int) -> String): Int? {
    for (pageIndex in 0 until pageCount) {
        if (!isUsablePdfExtractedText(pageTextAt(pageIndex))) return pageIndex
    }
    return null
}
