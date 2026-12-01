package com.projectathena.app.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.documentfile.provider.DocumentFile
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper
import android.content.SharedPreferences
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

class EbookRepository(private val context: Context) {
    private val database = AthenaDatabase(context)
    private val resolver: ContentResolver = context.contentResolver

    init {
        PDFBoxResourceLoader.init(context)
    }

    fun books(): List<Book> = database.books()

    fun notes(): List<CapturedNote> = database.notes()

    fun notesForBook(bookId: Long): List<CapturedNote> = database.notesForBook(bookId)

    fun catalogStats(): CatalogStats = database.catalogStats()

    fun captureNote(text: String, sourcePackage: String?, bookId: Long? = null) {
        if (text.isNotBlank()) database.addNote(text, sourcePackage, bookId = bookId)
    }

    fun deleteNote(noteId: Long) {
        database.deleteNote(noteId)
    }

    fun bookImages(bookId: Long): List<BookSummaryImage> = database.bookImages(bookId)

    fun addSummaryImage(bookId: Long, sourceUri: Uri, caption: String? = null): BookSummaryImage? {
        val summariesDir = File(context.filesDir, "summaries").apply { mkdirs() }
        val filename = "summary_${bookId}_${UUID.randomUUID()}.jpg"
        val destination = File(summariesDir, filename)
        val copied = runCatching {
            resolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output)
                }
            }
        }.isSuccess
        if (!copied || !destination.isFile) return null
        val id = database.addBookImage(bookId, destination.absolutePath, caption)
        return BookSummaryImage(
            id = id,
            bookId = bookId,
            imagePath = destination.absolutePath,
            caption = caption,
        )
    }

    fun deleteSummaryImage(imageId: Long) {
        val path = database.deleteBookImage(imageId)
        if (path != null) {
            runCatching { File(path).delete() }
        }
    }

    fun updateMetadata(bookId: Long, title: String, author: String?) {
        if (title.isNotBlank()) database.updateMetadata(bookId, title, author)
    }

    fun updateOrganization(
        bookId: Long,
        title: String,
        author: String?,
        tags: List<String>,
        collections: List<String>,
        readingStatus: ReadingStatus,
    ) {
        if (title.isBlank()) return
        database.updateOrganization(
            bookId = bookId,
            title = title,
            author = author,
            tags = tags,
            collections = collections,
            readingStatus = readingStatus,
        )
    }

    fun updateReadingStatus(bookId: Long, status: ReadingStatus) {
        database.updateReadingStatus(bookId, status)
    }

    fun updateNoteCollections(noteId: Long, collections: List<String>) {
        database.updateNoteCollections(noteId, collections)
    }

    fun categories(): List<BookCategory> = database.categories()

    fun addCategory(label: String): BookCategory? = database.addCategory(label)

    fun updateCategory(id: String, newLabel: String): Boolean = database.updateCategory(id, newLabel)

    fun deleteCategory(id: String) = database.deleteCategory(id)

    fun markOpened(bookId: Long) = database.markOpened(bookId)

    fun extractTableOfContents(book: Book): List<BookTocItem> {
        val uri = Uri.parse(book.uri)
        return when (book.mimeType) {
            PDF_MIME -> extractPdfToc(uri)
            EPUB_MIME -> extractEpubToc(uri)
            else -> emptyList()
        }
    }

    fun extractChapterText(book: Book, tocItem: BookTocItem, toc: List<BookTocItem> = emptyList()): ChapterText? {
        val uri = Uri.parse(book.uri)
        return when (book.mimeType) {
            PDF_MIME -> extractPdfChapterText(uri, tocItem, toc)
            EPUB_MIME -> extractEpubChapterText(uri, tocItem)
            else -> null
        }
    }

    fun extractSummarySources(book: Book, knownToc: List<BookTocItem>): SummarySources {
        val uri = Uri.parse(book.uri)
        return when (book.mimeType) {
            PDF_MIME -> extractPdfSummary(uri, knownToc)
            EPUB_MIME -> extractEpubSummary(uri, knownToc)
            else -> SummarySources(toc = knownToc)
        }
    }

    fun textSummaries(bookId: Long): List<BookTextSummary> = database.textSummaries(bookId)

    fun saveTextSummary(summary: BookTextSummary): Long = database.upsertTextSummary(summary)

    fun deleteTextSummary(summaryId: Long) = database.deleteTextSummary(summaryId)

    fun exportBackup(targetUri: Uri, preferences: SharedPreferences): BackupOperationResult = runCatching {
        val books = database.books()
        val booksMap = books.associateBy { it.id }

        val categories = database.categories()
        val storedFolders = preferences.getStringSet("library_folders", null)?.toList().orEmpty()
        val legacyFolder = preferences.getString("library_folder", null)
        val allFolders = (storedFolders + listOfNotNull(legacyFolder)).distinct()

        val allNotes = database.notes()
        val noteRecords = allNotes.map { note ->
            val linkedBook = note.bookId?.let { booksMap[it] }
            NoteBackupRecord(
                text = note.text,
                bookSha256 = linkedBook?.sha256,
                bookTitle = linkedBook?.title,
                sourcePackage = note.sourcePackage,
                collections = note.collections,
                createdAt = note.createdAt,
            )
        }

        val allSummaries = database.allTextSummaries()
        val textSummaryRecords = allSummaries.map { summary ->
            val linkedBook = booksMap[summary.bookId]
            TextSummaryBackupRecord(
                bookSha256 = linkedBook?.sha256,
                bookTitle = linkedBook?.title,
                kind = summary.kind.storage,
                chapterKey = summary.chapterKey,
                chapterTitle = summary.chapterTitle,
                pageNumber = summary.pageNumber,
                sourceRef = summary.sourceRef,
                text = summary.text,
                origin = summary.origin.storage,
                updatedAt = summary.updatedAt,
            )
        }

        val allImages = database.allBookImages()
        val imageRecords = mutableListOf<SummaryImageBackupRecord>()
        val filesToZip = mutableListOf<Pair<File, String>>()

        allImages.forEach { img ->
            val linkedBook = booksMap[img.bookId]
            val file = File(img.imagePath)
            if (file.isFile) {
                val relPath = "summaries/${file.name}"
                filesToZip += file to relPath
                imageRecords += SummaryImageBackupRecord(
                    bookSha256 = linkedBook?.sha256,
                    bookTitle = linkedBook?.title,
                    relativePath = relPath,
                    caption = img.caption,
                    createdAt = img.createdAt,
                )
            }
        }

        val bookRecords = books.map { book ->
            BookBackupRecord(
                uri = book.uri,
                sha256 = book.sha256,
                title = book.title,
                author = book.author,
                tags = book.tags,
                tagsManual = book.tagsManual,
                collections = book.collections,
                collectionsManual = book.collectionsManual,
                readingStatus = book.readingStatus.storage,
                addedAt = book.addedAt,
                lastOpenedAt = book.lastOpenedAt,
            )
        }

        val payload = AthenaBackupPayload(
            categories = categories,
            libraryFolders = allFolders,
            preferredViewerPackage = preferences.getString("preferred_viewer_package", null),
            themeMode = preferences.getString("theme_mode", "DAY") ?: "DAY",
            viewMode = preferences.getString("library_view_mode", "TILES") ?: "TILES",
            books = bookRecords,
            notes = noteRecords,
            summaryImages = imageRecords,
            textSummaries = textSummaryRecords,
        )

        resolver.openOutputStream(targetUri)?.use { out ->
            ZipOutputStream(out).use { zipOut ->
                // Write athena_backup.json
                zipOut.putNextEntry(ZipEntry("athena_backup.json"))
                zipOut.write(payload.toJson().toString(2).toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()

                // Write each summary image file
                val buffer = ByteArray(8192)
                filesToZip.forEach { (file, entryName) ->
                    zipOut.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { fileIn ->
                        var read = fileIn.read(buffer)
                        while (read != -1) {
                            zipOut.write(buffer, 0, read)
                            read = fileIn.read(buffer)
                        }
                    }
                    zipOut.closeEntry()
                }
            }
        } ?: return BackupOperationResult(false, "Could not open destination file for writing.")

        BackupOperationResult(
            success = true,
            message = "Backup created: ${noteRecords.size} notes, ${imageRecords.size} mind maps, ${textSummaryRecords.size} summaries, ${categories.size} categories saved.",
            notesCount = noteRecords.size,
            imagesCount = imageRecords.size,
            categoriesCount = categories.size,
            booksCount = bookRecords.size,
            summariesCount = textSummaryRecords.size,
        )
    }.getOrElse { error ->
        BackupOperationResult(false, "Export failed: ${error.localizedMessage ?: error.message}")
    }

    fun restoreBackup(sourceUri: Uri, preferences: SharedPreferences): BackupOperationResult = runCatching {
        var jsonContent: String? = null
        val summariesDir = File(context.filesDir, "summaries").apply { mkdirs() }
        var restoredImagesOnDisk = 0

        resolver.openInputStream(sourceUri)?.use { input ->
            ZipInputStream(input).use { zipIn ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    if (entry.name.endsWith(".json", ignoreCase = true)) {
                        jsonContent = String(readLimited(zipIn, 10 * 1024 * 1024), Charsets.UTF_8)
                    } else if (entry.name.startsWith("summaries/") && !entry.isDirectory) {
                        val fileName = entry.name.substringAfterLast('/')
                        if (fileName.isNotBlank()) {
                            val destFile = File(summariesDir, fileName)
                            FileOutputStream(destFile).use { fileOut ->
                                var read = zipIn.read(buffer)
                                while (read != -1) {
                                    fileOut.write(buffer, 0, read)
                                    read = zipIn.read(buffer)
                                }
                            }
                            restoredImagesOnDisk++
                        }
                    }
                    zipIn.closeEntry()
                }
            }
        } ?: return BackupOperationResult(false, "Could not open backup archive.")

        if (jsonContent.isNullOrBlank()) {
            return BackupOperationResult(false, "No valid backup metadata found in archive.")
        }

        val payload = parseBackupPayload(jsonContent!!)

        // 1. Restore Categories
        payload.categories.forEach { cat ->
            database.insertCategory(cat.id, cat.label)
        }

        // 2. Restore Preferences
        preferences.edit().apply {
            if (payload.libraryFolders.isNotEmpty()) {
                val existing = preferences.getStringSet("library_folders", emptySet()).orEmpty()
                putStringSet("library_folders", (existing + payload.libraryFolders).toSet())
            }
            if (!payload.preferredViewerPackage.isNullOrBlank()) {
                putString("preferred_viewer_package", payload.preferredViewerPackage)
            }
            if (payload.themeMode.isNotBlank()) {
                putString("theme_mode", payload.themeMode)
                putBoolean("dark_mode", payload.themeMode.equals("DARK", ignoreCase = true))
            }
            if (payload.viewMode.isNotBlank()) {
                putString("library_view_mode", payload.viewMode)
            }
            apply()
        }

        val currentBooks = database.books()
        val booksBySha = currentBooks.associateBy { it.sha256 }.toMutableMap()
        val booksByTitle = currentBooks.associateBy { it.title.lowercase() }.toMutableMap()

        // 3. Restore Book Organizations (tags, collections, reading status)
        var restoredBookCount = 0
        payload.books.forEach { bookRecord ->
            val matchedBook = booksBySha[bookRecord.sha256] ?: booksByTitle[bookRecord.title.lowercase()]
            if (matchedBook != null) {
                database.updateOrganization(
                    bookId = matchedBook.id,
                    title = matchedBook.title,
                    author = matchedBook.author,
                    tags = (matchedBook.tags + bookRecord.tags).distinct(),
                    collections = (matchedBook.collections + bookRecord.collections).distinct(),
                    readingStatus = ReadingStatus.fromStorage(bookRecord.readingStatus),
                )
                restoredBookCount++
            }
        }

        // 4. Restore Notes
        val existingNotes = database.notes()
        val existingTexts = existingNotes.map { it.text.trim() }.toSet()
        var restoredNoteCount = 0

        payload.notes.forEach { noteRecord ->
            if (noteRecord.text.trim() !in existingTexts) {
                val linkedBook = noteRecord.bookSha256?.let { booksBySha[it] }
                    ?: noteRecord.bookTitle?.let { booksByTitle[it.lowercase()] }
                database.addNote(
                    text = noteRecord.text,
                    sourcePackage = noteRecord.sourcePackage,
                    collections = noteRecord.collections,
                    bookId = linkedBook?.id,
                )
                restoredNoteCount++
            }
        }

        // 5. Restore Mind Maps / Summary Images
        var restoredImageCount = 0
        payload.summaryImages.forEach { imgRecord ->
            val fileName = imgRecord.relativePath.substringAfterLast('/')
            val diskFile = File(summariesDir, fileName)
            if (diskFile.isFile) {
                val linkedBook = imgRecord.bookSha256?.let { booksBySha[it] }
                    ?: imgRecord.bookTitle?.let { booksByTitle[it.lowercase()] }
                if (linkedBook != null) {
                    val existingForBook = database.bookImages(linkedBook.id)
                    val alreadyAdded = existingForBook.any { File(it.imagePath).name == fileName }
                    if (!alreadyAdded) {
                        database.addBookImage(
                            bookId = linkedBook.id,
                            imagePath = diskFile.absolutePath,
                            caption = imgRecord.caption,
                        )
                        restoredImageCount++
                    }
                }
            }
        }

        var restoredSummaryCount = 0
        payload.textSummaries.forEach { record ->
            if (record.text.isBlank()) return@forEach
            val linkedBook = record.bookSha256?.let { booksBySha[it] }
                ?: record.bookTitle?.let { booksByTitle[it.lowercase()] }
            if (linkedBook == null) return@forEach
            val existing = database.textSummaries(linkedBook.id)
            val alreadySaved = existing.any {
                it.kind.storage == record.kind && it.chapterKey == record.chapterKey
            }
            if (!alreadySaved) {
                database.upsertTextSummary(
                    BookTextSummary(
                        bookId = linkedBook.id,
                        kind = TextSummaryKind.fromStorage(record.kind),
                        chapterKey = record.chapterKey,
                        chapterTitle = record.chapterTitle,
                        pageNumber = record.pageNumber,
                        sourceRef = record.sourceRef,
                        text = record.text,
                        origin = TextSummaryOrigin.fromStorage(record.origin),
                    ),
                )
                restoredSummaryCount++
            }
        }

        BackupOperationResult(
            success = true,
            message = "Restore complete: $restoredNoteCount notes, $restoredImageCount mind maps, $restoredSummaryCount summaries, ${payload.categories.size} categories restored.",
            notesCount = restoredNoteCount,
            imagesCount = restoredImageCount,
            categoriesCount = payload.categories.size,
            booksCount = restoredBookCount,
            summariesCount = restoredSummaryCount,
        )
    }.getOrElse { error ->
        BackupOperationResult(false, "Restore failed: ${error.localizedMessage ?: error.message}")
    }

    private fun extractPdfToc(uri: Uri): List<BookTocItem> = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { document -> readPdfOutline(document) }
        } ?: emptyList()
    }.getOrDefault(emptyList())

    private fun extractPdfSummary(uri: Uri, knownToc: List<BookTocItem>): SummarySources = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { document ->
                val toc = knownToc.ifEmpty { readPdfOutline(document) }
                val overview = pdfOverview(document, toc)
                val chapters = BookSummarizer.chaptersToSummarize(toc).map { item ->
                    val index = toc.indexOf(item)
                    val following = toc.drop(index + 1).mapNotNull { it.pageNumber }
                    val start = item.pageNumber ?: 1
                    // shortcut: 4 pages, so a point that starts later in a long chapter is missed
                    val end = BookSummarizer.chapterPageEnd(start, following, maxPages = 4)
                    item to pdfSpan(document, item.title, start, end)
                }
                SummarySources(toc, overview, chapters)
            }
        } ?: SummarySources(toc = knownToc)
    }.getOrElse { SummarySources(toc = knownToc) }

    private fun readPdfOutline(document: PDDocument): List<BookTocItem> {
        val outline = document.documentCatalog.documentOutline ?: return emptyList()
        val items = mutableListOf<BookTocItem>()
        fun traverse(node: PDOutlineNode, level: Int) {
            var current: PDOutlineItem? = node.firstChild
            while (current != null) {
                val title = current.title?.trim().orEmpty()
                val pageNumber = runCatching {
                    val dest = current.destination
                    val page = when {
                        dest is com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination -> dest.page
                        current.action is com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo -> {
                            val action = current.action as com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
                            (action.destination as? com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination)?.page
                        }
                        else -> null
                    }
                    if (page != null) document.pages.indexOf(page) + 1 else null
                }.getOrNull()?.takeIf { it > 0 }

                if (title.isNotBlank()) {
                    items += BookTocItem(title = title, level = level, pageNumber = pageNumber)
                }
                if (current.hasChildren()) traverse(current, level + 1)
                current = current.nextSibling
            }
        }
        traverse(outline, 0)
        return items
    }

    private fun extractPdfChapterText(uri: Uri, tocItem: BookTocItem, toc: List<BookTocItem>): ChapterText? = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { document ->
                val index = toc.indexOf(tocItem)
                val following = if (index >= 0) toc.drop(index + 1).mapNotNull { it.pageNumber } else emptyList()
                val start = tocItem.pageNumber ?: 1
                val end = BookSummarizer.chapterPageEnd(start, following, maxPages = 8)
                pdfSpan(document, tocItem.title, start, end)
            }
        }
    }.getOrNull()

    private fun pdfOverview(document: PDDocument, toc: List<BookTocItem>): ChapterText? {
        if (document.numberOfPages == 0) return null
        val opening = BookSummarizer.preferredOpeningItem(toc)
        if (opening == null) return pdfSpan(document, "Opening", 1, 6)
        val start = opening.pageNumber ?: 1
        val index = toc.indexOf(opening)
        val following = if (index >= 0) toc.drop(index + 1).mapNotNull { it.pageNumber } else emptyList()
        val end = BookSummarizer.chapterPageEnd(start, following, maxPages = 6)
        val fromContents = pdfSpan(document, opening.title, start, end)
        if (BookSummarizer.isReadableBookText(fromContents.text) || start == 1) return fromContents
        val fallback = pdfSpan(document, "Opening", 1, 6)
        return if (BookSummarizer.isReadableBookText(fallback.text)) fallback else fromContents
    }

    private fun pdfSpan(document: PDDocument, title: String, startPage: Int, endPage: Int): ChapterText {
        val totalPages = document.numberOfPages
        val start = startPage.coerceIn(1, totalPages.coerceAtLeast(1))
        val end = endPage.coerceIn(start, totalPages.coerceAtLeast(start))
        val text = if (totalPages == 0) {
            ""
        } else {
            PDFTextStripper().apply {
                this.startPage = start
                this.endPage = end
            }.getText(document).trim()
        }
        val pageRef = if (start == end) "Page $start" else "Pages $start–$end of $totalPages"
        return ChapterText(
            title = title,
            text = text.ifBlank { "No extractable text found on $pageRef (the page might be a scanned image)." },
            sourceRef = pageRef,
        )
    }

    private fun extractEpubSummary(uri: Uri, knownToc: List<BookTocItem>): SummarySources = runCatching {
        val toc = knownToc.ifEmpty { extractEpubToc(uri) }
        val selected = BookSummarizer.chaptersToSummarize(toc)
        val openingItem = BookSummarizer.preferredOpeningItem(toc)
        val wanted = buildList {
            openingItem?.resourceHref?.substringBefore('#')?.let { add(it) }
            selected.forEach { item -> item.resourceHref?.substringBefore('#')?.let { add(it) } }
        }.distinct()
        val texts = HashMap<String, ChapterText>()
        var fallback: ChapterText? = null
        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var checked = 0
                while (texts.size < wanted.size || (fallback == null && checked < 12)) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    val match = wanted.firstOrNull { hrefMatches(name, it) }
                    if (match != null && match !in texts) {
                        val raw = try {
                            readLimited(zip, 1024 * 1024)
                        } catch (_: IllegalArgumentException) {
                            break
                        }
                        texts[match] = ChapterText(
                            title = "",
                            text = stripHtmlToText(raw.toString(Charsets.UTF_8)),
                            sourceRef = name.substringAfterLast('/'),
                        )
                        continue
                    }
                    if (fallback == null && checked < 12 && isContentHtml(name)) {
                        checked++
                        val raw = try {
                            readLimited(zip, 512 * 1024)
                        } catch (_: IllegalArgumentException) {
                            break
                        }
                        val text = stripHtmlToText(raw.toString(Charsets.UTF_8))
                        if (BookSummarizer.isReadableBookText(text)) {
                            fallback = ChapterText("Opening", text, name.substringAfterLast('/'))
                        }
                    }
                }
            }
        }
        val openingText = openingItem?.let { item ->
            item.resourceHref?.substringBefore('#')?.let { href -> texts[href] }
                ?.copy(title = item.title)
                ?.takeIf { BookSummarizer.isReadableBookText(it.text) }
        } ?: fallback
        val chapters = selected.mapNotNull { item ->
            val href = item.resourceHref?.substringBefore('#') ?: return@mapNotNull null
            val found = texts[href] ?: return@mapNotNull null
            item to found.copy(title = item.title)
        }
        SummarySources(toc, openingText, chapters)
    }.getOrElse { SummarySources(toc = knownToc) }

    private fun hrefMatches(entryName: String, href: String): Boolean {
        val entry = entryName.substringBefore('#').trimStart('/')
        val target = href.substringBefore('#').trimStart('/')
        return entry.equals(target, ignoreCase = true) || entry.endsWith("/$target", ignoreCase = true)
    }

    private fun isContentHtml(name: String): Boolean {
        val lower = name.lowercase()
        val isHtml = lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm")
        return isHtml && !lower.contains("nav") && !lower.contains("toc") && !lower.contains("cover")
    }

    private fun extractEpubToc(uri: Uri): List<BookTocItem> = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use zipUse@ { zip ->
                var opfEntry: String? = null
                var ncxEntry: String? = null
                var navXhtmlEntry: String? = null
                val zipEntries = mutableMapOf<String, ByteArray>()

                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val lower = entry.name.lowercase()
                        if (lower.endsWith(".opf")) {
                            opfEntry = entry.name
                            zipEntries[entry.name] = readLimited(zip, 2 * 1024 * 1024)
                        } else if (lower.endsWith(".ncx")) {
                            ncxEntry = entry.name
                            zipEntries[entry.name] = readLimited(zip, 2 * 1024 * 1024)
                        } else if (lower.contains("nav") && (lower.endsWith(".xhtml") || lower.endsWith(".html"))) {
                            navXhtmlEntry = entry.name
                            zipEntries[entry.name] = readLimited(zip, 2 * 1024 * 1024)
                        }
                    }
                }

                // Try parsing NCX (EPUB 2 / standard) first
                val ncxBytes = ncxEntry?.let { zipEntries[it] }
                if (ncxBytes != null) {
                    val ncxItems = parseNcxToc(ncxBytes, opfEntry.orEmpty())
                    if (ncxItems.isNotEmpty()) return@zipUse ncxItems
                }

                // Fallback to EPUB 3 Navigation Document
                val navBytes = navXhtmlEntry?.let { zipEntries[it] }
                if (navBytes != null) {
                    val navItems = parseNavXhtmlToc(navBytes, opfEntry.orEmpty())
                    if (navItems.isNotEmpty()) return@zipUse navItems
                }

                emptyList()
            }
        } ?: emptyList()
    }.getOrDefault(emptyList())

    private fun parseNcxToc(bytes: ByteArray, opfEntry: String): List<BookTocItem> = runCatching {
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(bytes.toString(Charsets.UTF_8)))
        }
        val items = mutableListOf<BookTocItem>()
        var currentLevel = 0
        var currentTitle: String? = null
        var currentSrc: String? = null

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    when (name) {
                        "navpoint" -> currentLevel++
                        "text" -> {
                            if (currentTitle == null) {
                                currentTitle = runCatching { parser.nextText() }.getOrNull()?.trim()
                            }
                        }
                        "content" -> {
                            currentSrc = parser.attribute("src")
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "navpoint") {
                        if (!currentTitle.isNullOrBlank()) {
                            val resolved = currentSrc?.let { resolveZipEntry(opfEntry, it) }
                            items += BookTocItem(
                                title = currentTitle,
                                level = (currentLevel - 1).coerceAtLeast(0),
                                resourceHref = resolved ?: currentSrc,
                            )
                        }
                        currentTitle = null
                        currentSrc = null
                        currentLevel = (currentLevel - 1).coerceAtLeast(0)
                    }
                }
            }
            parser.next()
        }
        items
    }.getOrDefault(emptyList())

    private fun parseNavXhtmlToc(bytes: ByteArray, opfEntry: String): List<BookTocItem> = runCatching {
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(bytes.toString(Charsets.UTF_8)))
        }
        val items = mutableListOf<BookTocItem>()
        var inNav = false
        var currentHref: String? = null

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "nav") {
                        inNav = true
                    } else if (inNav && name == "a") {
                        currentHref = parser.attribute("href")
                        val text = runCatching { parser.nextText() }.getOrNull()?.trim()
                        if (!text.isNullOrBlank()) {
                            val resolved = currentHref?.let { resolveZipEntry(opfEntry, it) }
                            items += BookTocItem(
                                title = text,
                                level = 0,
                                resourceHref = resolved ?: currentHref,
                            )
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.substringAfter(':').lowercase()
                    if (name == "nav") inNav = false
                }
            }
            parser.next()
        }
        items
    }.getOrDefault(emptyList())

    private fun extractEpubChapterText(uri: Uri, tocItem: BookTocItem): ChapterText? = runCatching {
        val targetHref = tocItem.resourceHref?.substringBefore('#') ?: return null
        val targetAnchor = tocItem.resourceHref.substringAfter('#', "")

        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && (entry.name.equals(targetHref, ignoreCase = true) || entry.name.endsWith(targetHref, ignoreCase = true))) {
                        val rawHtml = String(readLimited(zip, 2 * 1024 * 1024), Charsets.UTF_8)
                        val text = stripHtmlToText(rawHtml)
                        return ChapterText(
                            title = tocItem.title,
                            text = text.ifBlank { "No readable text content found in this chapter." },
                            sourceRef = entry.name.substringAfterLast('/'),
                        )
                    }
                }
                null
            }
        }
    }.getOrNull()

    private fun stripHtmlToText(html: String): String {
        return html
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<head[\\s\\S]*?</head>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("(?i)<(br|p|div|h[1-6]|li|tr|blockquote)[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun scanFolder(
        treeUri: Uri,
        onProgress: (ScanProgress) -> Unit = {},
    ): ScanResult {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return ScanResult(0, 1, "The selected folder is unavailable")
        val rootName = root.name ?: "Library folder"
        onProgress(
            ScanProgress(
                phase = "Discovering ebooks",
                currentFolder = rootName,
            ),
        )

        val discovered = mutableListOf<DocumentFile>()
        val pending = ArrayDeque<DocumentFile>()
        pending.add(root)
        var discoveryErrors = 0

        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val children = runCatching { current.listFiles() }.getOrElse {
                discoveryErrors += 1
                emptyArray()
            }
            children.forEach { document ->
                when {
                    document.isDirectory -> pending.add(document)
                    document.isFile && document.isSupportedEbook() -> discovered += document
                }
            }
            onProgress(
                ScanProgress(
                    phase = "Discovering ebooks",
                    current = discovered.size,
                    currentFolder = current.name ?: rootName,
                ),
            )
        }

        val token = UUID.randomUUID().toString()
        var indexed = 0
        var errors = discoveryErrors
        val total = discovered.size

        discovered.forEachIndexed { index, document ->
            val fileName = document.name ?: "ebook"
            val parentName = document.parentFile?.name ?: rootName
            onProgress(
                ScanProgress(
                    phase = "Indexing ebooks",
                    current = index,
                    total = total,
                    currentFile = fileName,
                    currentFolder = parentName,
                ),
            )
            runCatching {
                val book = readBook(document, treeUri.toString())
                database.upsertBook(book, token)
            }.onSuccess {
                indexed += 1
            }.onFailure {
                errors += 1
            }
            onProgress(
                ScanProgress(
                    phase = "Indexing ebooks",
                    current = index + 1,
                    total = total,
                    currentFile = fileName,
                    currentFolder = parentName,
                ),
            )
        }

        database.removeMissingFromFolder(treeUri.toString(), token)
        return ScanResult(indexed, errors)
    }

    fun importFiles(
        uris: List<Uri>,
        onProgress: (ScanProgress) -> Unit = {},
    ): ScanResult {
        val unique = uris.distinct()
        var indexed = 0
        var errors = 0
        unique.forEachIndexed { index, uri ->
            val document = DocumentFile.fromSingleUri(context, uri)
            val fileName = document?.name ?: queryDisplayName(uri) ?: "ebook"
            onProgress(
                ScanProgress(
                    phase = "Importing ebooks",
                    current = index,
                    total = unique.size,
                    currentFile = fileName,
                    currentFolder = "Selected files",
                ),
            )
            runCatching {
                val file = document ?: error("File is unavailable")
                require(file.isSupportedEbook()) { "Unsupported file type" }
                database.upsertBook(readBook(file, sourceFolder = null))
            }.onSuccess {
                indexed += 1
            }.onFailure {
                errors += 1
            }
            onProgress(
                ScanProgress(
                    phase = "Importing ebooks",
                    current = index + 1,
                    total = unique.size,
                    currentFile = fileName,
                    currentFolder = "Selected files",
                ),
            )
        }
        return ScanResult(indexed, errors)
    }

    private fun readBook(document: DocumentFile, sourceFolder: String?): Book {
        val uri = document.uri
        val displayName = document.name ?: queryDisplayName(uri) ?: "Untitled ebook"
        val size = document.length().coerceAtLeast(0)
        val modifiedAt = document.lastModified().coerceAtLeast(0)
        val folderName = document.parentFile?.name
        val existing = database.bookByUri(uri.toString())
        val needsOrganizationBackfill = existing != null &&
            !existing.tagsManual &&
            existing.tags.isEmpty() &&
            !existing.collectionsManual &&
            existing.collections.isEmpty()

        if (
            existing != null &&
            !needsOrganizationBackfill &&
            existing.sizeBytes == size &&
            existing.modifiedAt == modifiedAt &&
            existing.coverPath?.let { File(it).isFile } == true
        ) {
            return existing.copy(
                sourceFolder = sourceFolder,
                folderName = folderName ?: existing.folderName,
            )
        }

        val mimeType = mimeType(uri, displayName)
        val digest = sha256(uri)
        val metadata = when (mimeType) {
            PDF_MIME -> readPdfMetadata(uri)
            EPUB_MIME -> readEpubMetadata(uri)
            else -> EbookMetadata()
        }
        val coverPath = when (mimeType) {
            PDF_MIME -> extractPdfCover(uri, digest)
            EPUB_MIME -> extractEpubCover(uri, metadata.coverEntry, digest)
            else -> null
        }
        val fallback = filenameMetadata(displayName)
        val title = metadata.title?.takeIf { it.isNotBlank() } ?: fallback.title.orEmpty()
        val author = metadata.author?.takeIf { it.isNotBlank() } ?: fallback.author
        val metadataTags = normalizeTags(metadata.subjects)
        val mappedCollections = LibraryCollection.matchAll(
            metadataTags + listOfNotNull(title, author, folderName, displayName),
        ).map { it.id }

        return Book(
            uri = uri.toString(),
            displayName = displayName,
            title = title,
            author = author,
            mimeType = mimeType,
            sizeBytes = size,
            modifiedAt = modifiedAt,
            sha256 = digest,
            coverPath = coverPath,
            sourceFolder = sourceFolder,
            folderName = folderName,
            tags = if (existing?.tagsManual == true) existing.tags else metadataTags,
            tagsManual = existing?.tagsManual == true,
            collections = if (existing?.collectionsManual == true) {
                existing.collections
            } else {
                mappedCollections
            },
            collectionsManual = existing?.collectionsManual == true,
            readingStatus = existing?.readingStatus ?: ReadingStatus.UNREAD,
            addedAt = existing?.addedAt ?: System.currentTimeMillis(),
            lastOpenedAt = existing?.lastOpenedAt,
        )
    }

    private fun readPdfMetadata(uri: Uri): EbookMetadata = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { document ->
                val info = document.documentInformation
                val subjects = buildList {
                    info?.subject?.let { add(it) }
                    info?.keywords?.let { add(it) }
                }
                EbookMetadata(
                    title = info?.title,
                    author = info?.author,
                    subjects = subjects,
                )
            }
        } ?: EbookMetadata()
    }.getOrDefault(EbookMetadata())

    private fun readEpubMetadata(uri: Uri): EbookMetadata = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use zipUse@ { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.endsWith(".opf", ignoreCase = true)) {
                        return@zipUse parseOpf(
                            bytes = readLimited(zip, 2 * 1024 * 1024),
                            opfEntry = entry.name,
                        )
                    }
                }
                EbookMetadata()
            }
        } ?: EbookMetadata()
    }.getOrDefault(EbookMetadata())

    private fun parseOpf(bytes: ByteArray, opfEntry: String): EbookMetadata {
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(bytes.toString(Charsets.UTF_8)))
        }
        var title: String? = null
        var author: String? = null
        var coverId: String? = null
        val subjects = mutableListOf<String>()
        val images = mutableListOf<ManifestImage>()
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG) {
                when (parser.name.substringAfter(':').lowercase()) {
                    "title" -> if (title == null) title = runCatching { parser.nextText() }.getOrNull()
                    "creator" -> if (author == null) author = runCatching { parser.nextText() }.getOrNull()
                    "subject" -> {
                        runCatching { parser.nextText() }.getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { subjects += it }
                    }
                    "meta" -> {
                        if (parser.attribute("name").equals("cover", ignoreCase = true)) {
                            coverId = parser.attribute("content")
                        }
                    }
                    "item" -> {
                        val mediaType = parser.attribute("media-type").orEmpty()
                        if (mediaType.startsWith("image/")) {
                            images += ManifestImage(
                                id = parser.attribute("id").orEmpty(),
                                href = parser.attribute("href").orEmpty(),
                                properties = parser.attribute("properties").orEmpty(),
                            )
                        }
                    }
                }
            }
            parser.next()
        }
        val coverImage = images.firstOrNull {
            "cover-image" in it.properties.split(Regex("\\s+"))
        } ?: images.firstOrNull {
            coverId != null && it.id == coverId
        } ?: images.firstOrNull {
            "cover" in it.id.lowercase() || "cover" in it.href.lowercase()
        } ?: images.firstOrNull()
        return EbookMetadata(
            title = title?.trim(),
            author = author?.trim(),
            subjects = subjects,
            coverEntry = coverImage?.href
                ?.takeIf { it.isNotBlank() }
                ?.let { resolveZipEntry(opfEntry, it) },
        )
    }

    private fun XmlPullParser.attribute(name: String): String? {
        for (index in 0 until attributeCount) {
            if (getAttributeName(index).substringAfter(':').equals(name, ignoreCase = true)) {
                return getAttributeValue(index)
            }
        }
        return null
    }

    private fun resolveZipEntry(opfEntry: String, href: String): String {
        val base = opfEntry.substringBeforeLast('/', "")
        val combined = listOf(base, href.substringBefore('#'))
            .filter { it.isNotBlank() }
            .joinToString("/")
        val parts = ArrayDeque<String>()
        combined.split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.add(Uri.decode(part))
            }
        }
        return parts.joinToString("/")
    }

    private fun extractPdfCover(uri: Uri, digest: String): String? = runCatching {
        val destination = coverFile(digest)
        if (destination.isFile) return@runCatching destination.absolutePath
        resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (renderer.pageCount > 0) {
                    renderer.openPage(0).use { page ->
                        val width = COVER_WIDTH
                        val height = (width * page.height.toFloat() / page.width)
                            .toInt()
                            .coerceIn(COVER_WIDTH, COVER_MAX_HEIGHT)
                        val bitmap = createBitmap(width, height)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        saveCover(bitmap, destination)
                        bitmap.recycle()
                    }
                }
            }
        }
        destination.takeIf { it.isFile }?.absolutePath
    }.getOrNull()

    private fun extractEpubCover(
        uri: Uri,
        coverEntry: String?,
        digest: String,
    ): String? = runCatching {
        if (coverEntry == null) return@runCatching null
        val destination = coverFile(digest)
        if (destination.isFile) return@runCatching destination.absolutePath
        resolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && Uri.decode(entry.name) == coverEntry) {
                        val bytes = readLimited(zip, 10 * 1024 * 1024)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { decoded ->
                            val thumbnail = scaleCover(decoded)
                            saveCover(thumbnail, destination)
                            if (thumbnail !== decoded) thumbnail.recycle()
                            decoded.recycle()
                        }
                        break
                    }
                }
            }
        }
        destination.takeIf { it.isFile }?.absolutePath
    }.getOrNull()

    private fun coverFile(digest: String): File {
        val directory = File(context.filesDir, "covers").apply { mkdirs() }
        return File(directory, "$digest.jpg")
    }

    private fun scaleCover(source: Bitmap): Bitmap {
        val scale = minOf(
            1f,
            COVER_WIDTH.toFloat() / source.width.coerceAtLeast(1),
            COVER_MAX_HEIGHT.toFloat() / source.height.coerceAtLeast(1),
        )
        if (scale >= 1f) return source
        return source.scale(
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
        )
    }

    private fun saveCover(source: Bitmap, destination: File) {
        val flattened = createBitmap(
            source.width,
            source.height,
        )
        Canvas(flattened).apply {
            drawColor(Color.WHITE)
            drawBitmap(source, 0f, 0f, null)
        }
        FileOutputStream(destination).use { output ->
            check(flattened.compress(Bitmap.CompressFormat.JPEG, 84, output)) {
                "Unable to save cover"
            }
        }
        flattened.recycle()
    }

    private fun readLimited(zip: ZipInputStream, maximumBytes: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = zip.read(buffer)
            if (count <= 0) break
            total += count
            require(total <= maximumBytes) { "EPUB metadata is too large" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun sha256(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        } ?: error("Unable to read ebook")
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun queryDisplayName(uri: Uri): String? = resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }

    private fun DocumentFile.isSupportedEbook(): Boolean {
        val type = mimeType(uri, name.orEmpty())
        return type == PDF_MIME || type == EPUB_MIME
    }

    private fun mimeType(uri: Uri, name: String): String {
        val reported = resolver.getType(uri)?.lowercase()
        return when {
            reported == PDF_MIME || name.endsWith(".pdf", ignoreCase = true) -> PDF_MIME
            reported in EPUB_MIME_ALIASES || name.endsWith(".epub", ignoreCase = true) -> EPUB_MIME
            else -> reported ?: "application/octet-stream"
        }
    }

    private fun filenameMetadata(displayName: String): EbookMetadata {
        val stem = displayName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        val parts = stem.split(" - ", limit = 2)
        return if (parts.size == 2) {
            EbookMetadata(title = parts[0].trim(), author = parts[1].trim())
        } else {
            EbookMetadata(title = stem)
        }
    }

    data class ScanResult(
        val indexed: Int,
        val errors: Int,
        val message: String? = null,
    )

    private data class EbookMetadata(
        val title: String? = null,
        val author: String? = null,
        val subjects: List<String> = emptyList(),
        val coverEntry: String? = null,
    )

    private data class ManifestImage(
        val id: String,
        val href: String,
        val properties: String,
    )

    companion object {
        const val PDF_MIME = "application/pdf"
        const val EPUB_MIME = "application/epub+zip"
        private const val COVER_WIDTH = 360
        private const val COVER_MAX_HEIGHT = 540
        private val EPUB_MIME_ALIASES = setOf(
            EPUB_MIME,
            "application/x-epub+zip",
        )
    }
}
