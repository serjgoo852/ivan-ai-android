package com.ivan.ai.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkTextParserTest {
    @Test
    fun parsesMarkdownHttpAndHttpsLinksAsTitles() {
        val parsed = LinkTextParser.parse(
            "Сайты: [HTTP](http://example.com) и [HTTPS](https://example.org/path)."
        )

        assertEquals("Сайты: HTTP и HTTPS.", parsed.text)
        assertEquals(2, parsed.links.size)
        assertLink(parsed, 0, "HTTP", "http://example.com")
        assertLink(parsed, 1, "HTTPS", "https://example.org/path")
    }

    @Test
    fun unescapesMarkdownTitleBracketsAndParentheses() {
        val parsed = LinkTextParser.parse(
            "[Официальный \\[главный\\] \\(сайт\\)](https://example.com)"
        )

        assertEquals("Официальный [главный] (сайт)", parsed.text)
        assertEquals(1, parsed.links.size)
        assertEquals("https://example.com", parsed.links.single().url)
    }

    @Test
    fun preservesOrdinarySquareBracketText() {
        val source = "Статус [готово], а не ссылка [текст]."
        val parsed = LinkTextParser.parse(source)

        assertEquals(source, parsed.text)
        assertTrue(parsed.links.isEmpty())
    }

    @Test
    fun parsesMultipleMarkdownAndRawLinksInOneMessage() {
        val parsed = LinkTextParser.parse(
            "[Первый](https://one.example) затем https://two.example/path и " +
                "[третий](http://three.example)"
        )

        assertEquals("Первый затем https://two.example/path и третий", parsed.text)
        assertEquals(3, parsed.links.size)
        assertEquals("https://one.example", parsed.links[0].url)
        assertEquals("https://two.example/path", parsed.links[1].url)
        assertEquals("http://three.example", parsed.links[2].url)
    }

    @Test
    fun trimsSentencePunctuationFromRawUrls() {
        val parsed = LinkTextParser.parse(
            "Открой https://example.com/path, затем https://example.org/page!)."
        )

        assertEquals(
            "Открой https://example.com/path, затем https://example.org/page!).",
            parsed.text
        )
        assertEquals(2, parsed.links.size)
        assertEquals("https://example.com/path", parsed.links[0].url)
        assertEquals("https://example.org/page", parsed.links[1].url)
    }

    @Test
    fun retainsBalancedParenthesesInsideRawUrl() {
        val parsed = LinkTextParser.parse("https://example.com/a_(b)")
        assertEquals("https://example.com/a_(b)", parsed.text)
        assertEquals("https://example.com/a_(b)", parsed.links.single().url)
    }

    @Test
    fun acceptsRawHttpAndHttpsUrls() {
        val parsed = LinkTextParser.parse("http://example.com https://example.org")
        assertEquals(2, parsed.links.size)
        assertEquals("http://example.com", parsed.links[0].url)
        assertEquals("https://example.org", parsed.links[1].url)
    }

    @Test
    fun rejectsUnsafeMarkdownSchemesAndUrlsWithoutHost() {
        val inputs = listOf(
            "[script](javascript:alert(1))",
            "[file](file:///etc/passwd)",
            "[content](content://provider/item)",
            "[intent](intent://example.com)",
            "[missing](https:///missing-host)",
            "[empty](http://)"
        )

        inputs.forEach { source ->
            val parsed = LinkTextParser.parse(source)
            assertEquals(source, parsed.text)
            assertTrue("Unexpected link for $source", parsed.links.isEmpty())
        }
    }

    @Test
    fun rejectsUnsafeAndHostlessRawUrls() {
        val source = "javascript:alert(1) file:///etc/passwd content://provider/item " +
            "intent://example.com https:///missing-host http://"
        val parsed = LinkTextParser.parse(source)

        assertEquals(source, parsed.text)
        assertTrue(parsed.links.isEmpty())
    }

    @Test
    fun malformedMarkdownDoesNotDropTextAndStillFindsRawUrls() {
        val withRawUrl = listOf(
            "[missing](https://example.com",
            "[missing https://example.com)"
        )
        withRawUrl.forEach { source ->
            val parsed = LinkTextParser.parse(source)
            assertEquals(source, parsed.text)
            assertEquals("https://example.com", parsed.links.single().url)
        }

        val malformedOnly = "[broken](https:// example.com extra)"
        val parsed = LinkTextParser.parse(malformedOnly)
        assertEquals(malformedOnly, parsed.text)
        assertTrue(parsed.links.isEmpty())
    }

    @Test
    fun usesUrlAsDisplayTextForAnEmptyMarkdownTitle() {
        val parsed = LinkTextParser.parse("[](https://example.com)")
        assertEquals("https://example.com", parsed.text)
        assertEquals("https://example.com", parsed.links.single().url)
    }

    @Test
    fun returnsCorrectExclusiveRangesAfterMarkdownCompaction() {
        val parsed = LinkTextParser.parse("До [ссылки](https://example.com) после")
        val link = parsed.links.single()

        assertEquals("До ссылки после", parsed.text)
        assertEquals("ссылки", parsed.text.substring(link.start, link.endExclusive))
        assertEquals(3, link.start)
        assertEquals(9, link.endExclusive)
    }


    @Test
    fun removesBoldMarkdownMarkersAndPreservesDensityClarificationText() {
        val parsed = LinkTextParser.parse(
            "Для расчёта листа уточните **единицы измерения** и **плотность материала (кг/м³)**."
        )

        assertEquals(
            "Для расчёта листа уточните единицы измерения и плотность материала (кг/м³).",
            parsed.text
        )
        assertTrue(!parsed.text.contains("**"))
    }

    @Test
    fun remapsClickableLinkRangesAfterRemovingBoldMarkers() {
        val parsed = LinkTextParser.parse("До **[сайта](https://example.com)** после")
        val link = parsed.links.single()

        assertEquals("До сайта после", parsed.text)
        assertEquals("сайта", parsed.text.substring(link.start, link.endExclusive))
        assertEquals("https://example.com", link.url)
    }


    @Test
    fun stripsSingleAndDoubleEmphasisAndRemapsMarkdownLinkRanges() {
        val parsed = LinkTextParser.parse("*курсив* и **жирный**; **[ссылка](https://example.com)**")
        assertEquals("курсив и жирный; ссылка", parsed.text)
        val link = parsed.links.single()
        assertEquals("ссылка", parsed.text.substring(link.start, link.endExclusive))
        assertEquals("https://example.com", link.url)
    }

    @Test
    fun stripsEmphasisAroundMarkdownLinksWithoutMovingLinkRanges() {
        val parsed = LinkTextParser.parse("*[сайт](https://example.com)* и **[второй](https://example.org/path)**")
        assertEquals("сайт и второй", parsed.text)
        assertEquals(2, parsed.links.size)
        assertEquals("сайт", parsed.text.substring(parsed.links[0].start, parsed.links[0].endExclusive))
        assertEquals("https://example.com", parsed.links[0].url)
        assertEquals("второй", parsed.text.substring(parsed.links[1].start, parsed.links[1].endExclusive))
        assertEquals("https://example.org/path", parsed.links[1].url)
    }

    @Test
    fun preservesAsterisksInsideRawUrl() {
        val parsed = LinkTextParser.parse("Открой https://example.com/a*b")
        assertEquals("Открой https://example.com/a*b", parsed.text)
        assertEquals("https://example.com/a*b", parsed.links.single().url)
    }

    @Test
    fun preservesMathMultiplicationEscapedAndUnpairedAsterisks() {
        val source = "2 * 3 = 6; 2*3; x*y; a * b; \$a*b\$; \\\\(x*y\\\\); один * знак; **непарный"
        val parsed = LinkTextParser.parse(source)
        assertEquals(source, parsed.text)
        assertTrue(parsed.links.isEmpty())
    }

    private fun assertLink(
        parsed: ParsedLinkText,
        index: Int,
        title: String,
        url: String
    ) {
        val link = parsed.links[index]
        assertEquals(title, parsed.text.substring(link.start, link.endExclusive))
        assertEquals(url, link.url)
    }
}
