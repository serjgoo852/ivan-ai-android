package com.ivan.ai.plugins.catalog

/** Plain-text math for the study screen and all of its output destinations. */
object StudyAnswerNormalizer {
    fun normalize(raw: String): String {
        var text = raw.replace("\$\$", "").replace("\$", "")
        text = text.replace("\\cdot", "·").replace("\\times", "×")
            .replace("\\neq", "≠").replace("\\ne", "≠")
            .replace("\\leq", "≤").replace("\\geq", "≥")
            .replace("\\lt", "<").replace("\\gt", ">")
            .replace("\\pm", "±").replace("\\infty", "∞")
            .replace("\\left", "").replace("\\right", "")
            .replace("\\,", " ").replace("\\;", " ").replace("\\!", "")
            .replace("\\quad", " ").replace("\\qquad", " ")
            .replace("\\displaystyle", "")
        for (command in listOf("text", "mathrm", "mathbf", "mathit", "operatorname")) {
            text = text.replace(Regex("\\\\$command\\s*\\{([^{}]*)\\}"), "$1")
        }
        text = text.replace(Regex("""\*\*([^*\n]+)\*\*"""), "$1")
            .replace(Regex("""(?<![\w*])\*([^*\n]+)\*(?![\w*])"""), "$1")
            .replace("**", "").replace("\`", "")
        text = text.replace(Regex("""(?<=\d)\s*\*\s*(?=\d)"""), " × ")
        fun group(s: String, start: Int): Pair<String, Int>? {
            if (start >= s.length || s[start] != '{') return null
            var depth = 1
            var i = start + 1
            while (i < s.length && depth > 0) {
                if (s[i] == '{') depth++
                if (s[i] == '}') depth--
                i++
            }
            return if (depth == 0) s.substring(start + 1, i - 1) to i else null
        }
        var i = 0
        while (i < text.length) {
            val frac = text.startsWith("\\frac", i)
            val sqrt = text.startsWith("\\sqrt", i)
            if (!frac && !sqrt) { i++; continue }
            val first = group(text, i + 5)
            if (first == null) { i++; continue }
            val second = if (frac) group(text, first.second) else null
            if (frac && second == null) { i++; continue }
            val replacement = if (frac) "(\${first.first}) / (\${second!!.first})" else "√(\${first.first})"
            val end = second?.second ?: first.second
            text = text.substring(0, i) + replacement + text.substring(end)
            i++
        }
        text = text.replace(Regex("""([A-Za-z0-9)])\s*\^\s*2\b"""), "$1²")
            .replace(Regex("""x_\{?([12])\}?"""), "x$1")
            .replace("x1", "x₁").replace("x2", "x₂")
            .replace("√(D)", "√D")
        return text.replace("\\(", "").replace("\\)", "")
            .replace("\\[", "").replace("\\]", "")
            .replace(Regex("""\\[A-Za-z]+"""), "")
            .replace("\\", "")
            .replace(Regex("""</?[A-Za-z][^>]*>"""), "")
            .replace(Regex("""(?m)^\s*#{1,6}\s*"""), "")
            .replace(Regex("""\{([^{}]*)\}"""), "$1")
            .replace(Regex("""[ \t]{2,}"""), " ")
            .trim()
    }
}
