package com.projectathena.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSummarizerTest {
    private val opening = """
        Copyright © 2018 James Clear. All rights reserved. ISBN 978-0-7352-1129-2.

        Table of contents

        The Surprising Power of Atomic Habits

        On a blustery day in 2003, Dave Brailsford walked into the British Cycling headquarters. The team had almost no record of international success. Brailsford believed that small improvements, stacked together, could change that record. He called the idea the aggregation of marginal gains. If you improved every area by one percent, the gains would compound into a remarkable result.
    """.trimIndent()

    @Test
    fun overviewQuotesOpeningSentencesAndSkipsCopyright() {
        val summary = BookSummarizer.summarize(opening, BookSummarizer.Profile.OVERVIEW)
        assertTrue(summary != null)
        val text = checkNotNull(summary)
        assertTrue(text.contains("Dave Brailsford"))
        assertTrue(text.contains("marginal gains"))
        assertTrue(!text.contains("Copyright"))
        assertTrue(!text.contains("ISBN"))
        assertTrue(text.split(Regex("\\s+")).size <= 150)
    }

    @Test
    fun chapterSummaryIsShorterThanTheOverview() {
        val chapter = BookSummarizer.summarize(opening, BookSummarizer.Profile.CHAPTER)
        val overview = BookSummarizer.summarize(opening, BookSummarizer.Profile.OVERVIEW)
        assertTrue(checkNotNull(chapter).length <= checkNotNull(overview).length)
    }

    @Test
    fun scannedPlaceholderIsNotSummarized() {
        val text = "No extractable text found on Pages 1–8 of 200 (the page might be a scanned image)."
        assertNull(BookSummarizer.summarize(text, BookSummarizer.Profile.OVERVIEW))
        assertTrue(!BookSummarizer.isReadableBookText(text))
    }

    @Test
    fun chapterSummaryStopsBeforeTheNextBookmark() {
        assertEquals(13, BookSummarizer.chapterPageEnd(10, listOf(14, 30), maxPages = 10))
        assertEquals(13, BookSummarizer.chapterPageEnd(10, listOf(100), maxPages = 4))
        assertEquals(11, BookSummarizer.chapterPageEnd(10, listOf(10, 12), maxPages = 4))
        assertEquals(13, BookSummarizer.chapterPageEnd(10, emptyList(), maxPages = 4))
    }

    @Test
    fun chapterPickSkipsFrontMatterAndPrefersRealChapters() {
        val items = listOf(
            BookTocItem("Cover", level = 0, pageNumber = 1),
            BookTocItem("Contents", level = 0, pageNumber = 3),
            BookTocItem("Chapter 1", level = 0, pageNumber = 9),
            BookTocItem("Section 1.1", level = 1, pageNumber = 10),
            BookTocItem("Chapter 2", level = 0, pageNumber = 20),
            BookTocItem("Chapter 3", level = 0, pageNumber = 30),
        )
        val picked = BookSummarizer.chaptersToSummarize(items, limit = 8)
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3"), picked.map { it.title })
    }

    @Test
    fun preferredOpeningSkipsFrontMatter() {
        val items = listOf(
            BookTocItem("Cover", level = 0, pageNumber = 1),
            BookTocItem("Copyright", level = 0, pageNumber = 4),
            BookTocItem("Contents", level = 0, pageNumber = 7),
            BookTocItem("The Fundamentals", level = 0, pageNumber = 15),
            BookTocItem("How Habits Work", level = 1, pageNumber = 31),
        )
        assertEquals("The Fundamentals", BookSummarizer.preferredOpeningItem(items)?.title)
    }
}
