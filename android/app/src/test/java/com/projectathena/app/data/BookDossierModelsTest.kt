package com.projectathena.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BookDossierModelsTest {
    @Test
    fun capturedNoteWithBookId() {
        val note = CapturedNote(
            id = 10L,
            bookId = 42L,
            text = "Crucial insight about habit stacking",
            sourcePackage = "com.projectathena.app",
            collections = listOf("habits"),
            createdAt = 123456L,
        )

        assertEquals(42L, note.bookId)
        assertEquals("Crucial insight about habit stacking", note.text)
        assertEquals(listOf("habits"), note.collections)
    }

    @Test
    fun capturedNoteDefaultBookIdIsNull() {
        val note = CapturedNote(
            id = 11L,
            text = "General note without attached book",
            sourcePackage = null,
            createdAt = 123456L,
        )

        assertNull(note.bookId)
    }

    @Test
    fun bookSummaryImageProperties() {
        val summaryImage = BookSummaryImage(
            id = 1L,
            bookId = 42L,
            imagePath = "/data/user/0/com.projectathena.app/files/summaries/mindmap.jpg",
            caption = "Chapter 1-3 Mind Map",
            createdAt = 1000L,
        )

        assertEquals(1L, summaryImage.id)
        assertEquals(42L, summaryImage.bookId)
        assertEquals("Chapter 1-3 Mind Map", summaryImage.caption)
        assertNotNull(summaryImage.imagePath)
    }

    @Test
    fun bookCategoryPropertiesAndLabels() {
        val cat = BookCategory("startups", "Startups & Solopreneurship")
        assertEquals("startups", cat.id)
        assertEquals("Startups & Solopreneurship", cat.label)

        val book = Book(
            id = 1L,
            uri = "content://books/1",
            displayName = "the 100 startup.pdf",
            title = "The $100 Startup",
            author = "Chris Guillebeau",
            mimeType = "application/pdf",
            sizeBytes = 1000L,
            modifiedAt = 1000L,
            sha256 = "abc",
            coverPath = null,
            sourceFolder = null,
            folderName = null,
            collections = listOf("startups", "habits"),
            addedAt = 1000L,
            lastOpenedAt = null,
        )

        val labels = book.collectionLabels(listOf(cat))
        assertEquals(listOf("Startups & Solopreneurship", "Habits"), labels)
    }

    @Test
    fun bookTocItemAndChapterTextModels() {
        val tocItem = BookTocItem(
            title = "Chapter 1: The Renaissance of Self-Employment",
            level = 1,
            pageNumber = 15,
            resourceHref = "text/chapter1.xhtml",
        )
        assertEquals("Chapter 1: The Renaissance of Self-Employment", tocItem.title)
        assertEquals(1, tocItem.level)
        assertEquals(15, tocItem.pageNumber)
        assertEquals("text/chapter1.xhtml", tocItem.resourceHref)

        val chapterText = ChapterText(
            title = tocItem.title,
            text = "To succeed in a business project, you must find where your skills intersect with what other people value.",
            sourceRef = "Pages 15–24 of 280",
        )
        assertEquals(tocItem.title, chapterText.title)
        assertEquals("Pages 15–24 of 280", chapterText.sourceRef)
        assert(chapterText.text.contains("intersect"))
    }

    @Test
    fun backupPayloadSerializationAndDeserialization() {
        val payload = AthenaBackupPayload(
            version = 1,
            appVersion = "0.11.0",
            categories = listOf(
                BookCategory("psychology", "Psychology & Behavioral Science"),
                BookCategory("habits", "Habits"),
            ),
            libraryFolders = listOf("content://tree/primary:Books"),
            preferredViewerPackage = "com.flyersoft.moonreaderp",
            themeMode = "EINK",
            viewMode = "DETAILS",
            books = listOf(
                BookBackupRecord(
                    uri = "content://books/1",
                    sha256 = "abc123sha",
                    title = "Atomic Habits",
                    author = "James Clear",
                    tags = listOf("Productivity", "Habits"),
                    tagsManual = true,
                    collections = listOf("habits"),
                    collectionsManual = true,
                    readingStatus = "reading",
                ),
            ),
            notes = listOf(
                NoteBackupRecord(
                    text = "You do not rise to the level of your goals. You fall to the level of your systems.",
                    bookSha256 = "abc123sha",
                    bookTitle = "Atomic Habits",
                    collections = listOf("habits"),
                    createdAt = 123456789L,
                ),
            ),
            summaryImages = listOf(
                SummaryImageBackupRecord(
                    bookSha256 = "abc123sha",
                    bookTitle = "Atomic Habits",
                    relativePath = "summaries/mindmap_1.jpg",
                    caption = "4 Laws of Behavior Change",
                    createdAt = 123456789L,
                ),
            ),
            textSummaries = listOf(
                TextSummaryBackupRecord(
                    bookSha256 = "abc123sha",
                    bookTitle = "Atomic Habits",
                    kind = "overview",
                    chapterKey = "",
                    chapterTitle = "The Surprising Power of Atomic Habits",
                    sourceRef = "Pages 1–6 of 320",
                    text = "Small improvements compound when they are repeated.",
                    origin = "book",
                    updatedAt = 123456789L,
                ),
            ),
        )

        val jsonString = payload.toJson().toString()
        val parsed = parseBackupPayload(jsonString)

        assertEquals(1, parsed.version)
        assertEquals("0.11.0", parsed.appVersion)
        assertEquals("EINK", parsed.themeMode)
        assertEquals("DETAILS", parsed.viewMode)
        assertEquals("com.flyersoft.moonreaderp", parsed.preferredViewerPackage)
        assertEquals(2, parsed.categories.size)
        assertEquals("Psychology & Behavioral Science", parsed.categories[0].label)
        assertEquals(1, parsed.libraryFolders.size)
        assertEquals(1, parsed.books.size)
        assertEquals("Atomic Habits", parsed.books[0].title)
        assertEquals("reading", parsed.books[0].readingStatus)
        assertEquals(1, parsed.notes.size)
        assertEquals("abc123sha", parsed.notes[0].bookSha256)
        assertEquals(1, parsed.summaryImages.size)
        assertEquals("summaries/mindmap_1.jpg", parsed.summaryImages[0].relativePath)
        assertEquals("4 Laws of Behavior Change", parsed.summaryImages[0].caption)
        assertEquals(1, parsed.textSummaries.size)
        assertEquals("overview", parsed.textSummaries[0].kind)
        assertEquals("Pages 1–6 of 320", parsed.textSummaries[0].sourceRef)
        assertEquals("book", parsed.textSummaries[0].origin)
    }

    @Test
    fun olderBackupWithoutTextSummariesParses() {
        val parsed = parseBackupPayload("""{"version":1,"appVersion":"0.11.0","notes":[]}""")
        assertEquals(0, parsed.textSummaries.size)
        assertEquals("0.11.0", parsed.appVersion)
    }

    @Test
    fun chapterSummaryKeyStaysStable() {
        val item = BookTocItem(
            title = "Chapter 1: The Surprising Power",
            level = 0,
            pageNumber = 9,
            resourceHref = "text/ch1.xhtml#start",
        )
        assertEquals(item.summaryKey(), item.copy().summaryKey())
        assertEquals("chapter 1 the surprising power|9|text/ch1.xhtml", item.summaryKey())
    }
}
