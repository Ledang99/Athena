package com.projectathena.app.data

import java.text.Normalizer
import org.json.JSONArray
import org.json.JSONObject

data class Book(
    val id: Long = 0,
    val uri: String,
    val displayName: String,
    val title: String,
    val author: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val sha256: String,
    val coverPath: String?,
    val sourceFolder: String?,
    val folderName: String?,
    val tags: List<String> = emptyList(),
    val tagsManual: Boolean = false,
    val collections: List<String> = emptyList(),
    val collectionsManual: Boolean = false,
    val readingStatus: ReadingStatus = ReadingStatus.UNREAD,
    val addedAt: Long,
    val lastOpenedAt: Long?,
)

data class BookCategory(
    val id: String,
    val label: String,
)

data class BookTocItem(
    val title: String,
    val level: Int = 0,
    val pageNumber: Int? = null,
    val resourceHref: String? = null,
)

data class ChapterText(
    val title: String,
    val text: String,
    val sourceRef: String? = null,
)

data class SummarySources(
    val toc: List<BookTocItem> = emptyList(),
    val overview: ChapterText? = null,
    val chapters: List<Pair<BookTocItem, ChapterText>> = emptyList(),
)

enum class TextSummaryKind(val storage: String) {
    OVERVIEW("overview"),
    CHAPTER("chapter"),
    ;

    companion object {
        fun fromStorage(value: String): TextSummaryKind =
            entries.firstOrNull { it.storage == value } ?: CHAPTER
    }
}

enum class TextSummaryOrigin(val storage: String) {
    BOOK("book"),
    WRITTEN("written"),
    ;

    companion object {
        fun fromStorage(value: String): TextSummaryOrigin =
            entries.firstOrNull { it.storage == value } ?: BOOK
    }
}

data class BookTextSummary(
    val id: Long = 0,
    val bookId: Long,
    val kind: TextSummaryKind,
    val chapterKey: String,
    val chapterTitle: String? = null,
    val pageNumber: Int? = null,
    val sourceRef: String? = null,
    val text: String,
    val origin: TextSummaryOrigin = TextSummaryOrigin.BOOK,
    val updatedAt: Long = 0L,
)

fun BookTocItem.summaryKey(): String {
    val href = resourceHref?.substringBefore('#')?.lowercase().orEmpty()
    val page = pageNumber?.toString().orEmpty()
    return "${normalizeForMatch(title)}|$page|$href"
}

const val OVERVIEW_CHAPTER_KEY = ""

data class CapturedNote(
    val id: Long,
    val bookId: Long? = null,
    val text: String,
    val sourcePackage: String?,
    val collections: List<String> = emptyList(),
    val createdAt: Long,
)

data class BookSummaryImage(
    val id: Long = 0,
    val bookId: Long,
    val imagePath: String,
    val caption: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

data class CatalogStats(
    val total: Int = 0,
    val pdf: Int = 0,
    val epub: Int = 0,
)

enum class DuplicateKind {
    EXACT,
    LIKELY,
}

data class DuplicateGroup(
    val key: String,
    val kind: DuplicateKind,
    val title: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String?,
    val copies: List<Book>,
) {
    val copyCount: Int get() = copies.size
}

fun normalizeForMatch(value: String): String {
    val decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD)
    return decomposed
        .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}

fun Book.detailKey(): String? {
    val normalizedTitle = normalizeForMatch(title)
    if (normalizedTitle.isBlank()) return null
    return "$normalizedTitle|$mimeType|$sizeBytes"
}

fun buildDuplicateGroups(books: List<Book>): List<DuplicateGroup> {
    val exactGroups = books
        .groupBy { it.sha256 }
        .filterValues { it.size > 1 }
        .map { (hash, copies) ->
            val sample = copies.first()
            DuplicateGroup(
                key = "exact:$hash",
                kind = DuplicateKind.EXACT,
                title = sample.title,
                mimeType = sample.mimeType,
                sizeBytes = sample.sizeBytes,
                sha256 = hash,
                copies = copies.sortedBy { it.folderName.orEmpty() + it.displayName },
            )
        }

    val booksInExact = exactGroups.flatMap { group -> group.copies.map { it.id } }.toSet()
    val likelyGroups = books
        .filter { it.id !in booksInExact }
        .mapNotNull { book -> book.detailKey()?.let { key -> key to book } }
        .groupBy({ it.first }, { it.second })
        .filterValues { copies ->
            copies.size > 1 && copies.map { it.sha256 }.distinct().size > 1
        }
        .map { (detailKey, copies) ->
            val sample = copies.first()
            DuplicateGroup(
                key = "likely:$detailKey",
                kind = DuplicateKind.LIKELY,
                title = sample.title,
                mimeType = sample.mimeType,
                sizeBytes = sample.sizeBytes,
                sha256 = null,
                copies = copies.sortedBy { it.folderName.orEmpty() + it.displayName },
            )
        }

    return (exactGroups + likelyGroups).sortedWith(
        compareByDescending<DuplicateGroup> { it.copyCount }
            .thenBy { it.title.lowercase() },
    )
}

fun catalogStatsFromBooks(books: List<Book>): CatalogStats = CatalogStats(
    total = books.size,
    pdf = books.count { it.mimeType == "application/pdf" },
    epub = books.count {
        it.mimeType == "application/epub+zip" || it.mimeType == "application/x-epub+zip"
    },
)

fun sortBooks(books: List<Book>, sort: LibrarySort): List<Book> = when (sort) {
    LibrarySort.TITLE -> books.sortedWith(
        compareBy<Book>({ it.title.lowercase() }, { it.author.orEmpty().lowercase() }),
    )
    LibrarySort.RECENTLY_OPENED -> books.sortedWith(
        compareByDescending<Book> { it.lastOpenedAt ?: 0L }
            .thenBy { it.title.lowercase() },
    )
    LibrarySort.RECENTLY_ADDED -> books.sortedWith(
        compareByDescending<Book> { it.addedAt }
            .thenBy { it.title.lowercase() },
    )
    LibrarySort.STATUS -> books.sortedWith(
        compareBy<Book> { it.readingStatus.ordinal }
            .thenBy { it.title.lowercase() },
    )
}

data class BookBackupRecord(
    val uri: String,
    val sha256: String,
    val title: String,
    val author: String?,
    val tags: List<String> = emptyList(),
    val tagsManual: Boolean = false,
    val collections: List<String> = emptyList(),
    val collectionsManual: Boolean = false,
    val readingStatus: String = "unread",
    val addedAt: Long = 0L,
    val lastOpenedAt: Long? = null,
)

data class NoteBackupRecord(
    val text: String,
    val bookSha256: String? = null,
    val bookTitle: String? = null,
    val sourcePackage: String? = null,
    val collections: List<String> = emptyList(),
    val createdAt: Long = 0L,
)

data class SummaryImageBackupRecord(
    val bookSha256: String? = null,
    val bookTitle: String? = null,
    val relativePath: String,
    val caption: String? = null,
    val createdAt: Long = 0L,
)

data class TextSummaryBackupRecord(
    val bookSha256: String? = null,
    val bookTitle: String? = null,
    val kind: String = "chapter",
    val chapterKey: String = "",
    val chapterTitle: String? = null,
    val pageNumber: Int? = null,
    val sourceRef: String? = null,
    val text: String,
    val origin: String = "book",
    val updatedAt: Long = 0L,
)

data class AthenaBackupPayload(
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val appVersion: String = "0.15.0",
    val categories: List<BookCategory> = emptyList(),
    val libraryFolders: List<String> = emptyList(),
    val preferredViewerPackage: String? = null,
    val themeMode: String = "DAY",
    val viewMode: String = "TILES",
    val books: List<BookBackupRecord> = emptyList(),
    val notes: List<NoteBackupRecord> = emptyList(),
    val summaryImages: List<SummaryImageBackupRecord> = emptyList(),
    val textSummaries: List<TextSummaryBackupRecord> = emptyList(),
)

data class BackupOperationResult(
    val success: Boolean,
    val message: String,
    val notesCount: Int = 0,
    val imagesCount: Int = 0,
    val categoriesCount: Int = 0,
    val booksCount: Int = 0,
    val summariesCount: Int = 0,
)

fun AthenaBackupPayload.toJson(): JSONObject {
    val root = JSONObject()
    root.put("version", version)
    root.put("createdAt", createdAt)
    root.put("appVersion", appVersion)
    root.put("preferredViewerPackage", preferredViewerPackage ?: JSONObject.NULL)
    root.put("themeMode", themeMode)
    root.put("viewMode", viewMode)

    val catsArr = JSONArray()
    categories.forEach { cat ->
        val c = JSONObject()
        c.put("id", cat.id)
        c.put("label", cat.label)
        catsArr.put(c)
    }
    root.put("categories", catsArr)

    val foldersArr = JSONArray()
    libraryFolders.forEach { foldersArr.put(it) }
    root.put("libraryFolders", foldersArr)

    val booksArr = JSONArray()
    books.forEach { b ->
        val item = JSONObject()
        item.put("uri", b.uri)
        item.put("sha256", b.sha256)
        item.put("title", b.title)
        item.put("author", b.author ?: JSONObject.NULL)
        item.put("tags", JSONArray(b.tags))
        item.put("tagsManual", b.tagsManual)
        item.put("collections", JSONArray(b.collections))
        item.put("collectionsManual", b.collectionsManual)
        item.put("readingStatus", b.readingStatus)
        item.put("addedAt", b.addedAt)
        item.put("lastOpenedAt", b.lastOpenedAt ?: JSONObject.NULL)
        booksArr.put(item)
    }
    root.put("books", booksArr)

    val notesArr = JSONArray()
    notes.forEach { n ->
        val item = JSONObject()
        item.put("text", n.text)
        item.put("bookSha256", n.bookSha256 ?: JSONObject.NULL)
        item.put("bookTitle", n.bookTitle ?: JSONObject.NULL)
        item.put("sourcePackage", n.sourcePackage ?: JSONObject.NULL)
        item.put("collections", JSONArray(n.collections))
        item.put("createdAt", n.createdAt)
        notesArr.put(item)
    }
    root.put("notes", notesArr)

    val imgsArr = JSONArray()
    summaryImages.forEach { img ->
        val item = JSONObject()
        item.put("bookSha256", img.bookSha256 ?: JSONObject.NULL)
        item.put("bookTitle", img.bookTitle ?: JSONObject.NULL)
        item.put("relativePath", img.relativePath)
        item.put("caption", img.caption ?: JSONObject.NULL)
        item.put("createdAt", img.createdAt)
        imgsArr.put(item)
    }
    root.put("summaryImages", imgsArr)

    val textArr = JSONArray()
    textSummaries.forEach { summary ->
        val item = JSONObject()
        item.put("bookSha256", summary.bookSha256 ?: JSONObject.NULL)
        item.put("bookTitle", summary.bookTitle ?: JSONObject.NULL)
        item.put("kind", summary.kind)
        item.put("chapterKey", summary.chapterKey)
        item.put("chapterTitle", summary.chapterTitle ?: JSONObject.NULL)
        item.put("pageNumber", summary.pageNumber ?: JSONObject.NULL)
        item.put("sourceRef", summary.sourceRef ?: JSONObject.NULL)
        item.put("text", summary.text)
        item.put("origin", summary.origin)
        item.put("updatedAt", summary.updatedAt)
        textArr.put(item)
    }
    root.put("textSummaries", textArr)

    return root
}

fun parseBackupPayload(jsonStr: String): AthenaBackupPayload {
    val root = JSONObject(jsonStr)
    val catsList = mutableListOf<BookCategory>()
    root.optJSONArray("categories")?.let { arr ->
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            catsList += BookCategory(c.getString("id"), c.getString("label"))
        }
    }

    val foldersList = mutableListOf<String>()
    root.optJSONArray("libraryFolders")?.let { arr ->
        for (i in 0 until arr.length()) {
            foldersList += arr.getString(i)
        }
    }

    val booksList = mutableListOf<BookBackupRecord>()
    root.optJSONArray("books")?.let { arr ->
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val tags = mutableListOf<String>()
            item.optJSONArray("tags")?.let { tArr ->
                for (j in 0 until tArr.length()) tags += tArr.getString(j)
            }
            val collections = mutableListOf<String>()
            item.optJSONArray("collections")?.let { cArr ->
                for (j in 0 until cArr.length()) collections += cArr.getString(j)
            }
            booksList += BookBackupRecord(
                uri = item.getString("uri"),
                sha256 = item.getString("sha256"),
                title = item.getString("title"),
                author = if (item.isNull("author")) null else item.optString("author"),
                tags = tags,
                tagsManual = item.optBoolean("tagsManual", false),
                collections = collections,
                collectionsManual = item.optBoolean("collectionsManual", false),
                readingStatus = item.optString("readingStatus", "unread"),
                addedAt = item.optLong("addedAt", 0L),
                lastOpenedAt = if (item.isNull("lastOpenedAt")) null else item.optLong("lastOpenedAt"),
            )
        }
    }

    val notesList = mutableListOf<NoteBackupRecord>()
    root.optJSONArray("notes")?.let { arr ->
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val collections = mutableListOf<String>()
            item.optJSONArray("collections")?.let { cArr ->
                for (j in 0 until cArr.length()) collections += cArr.getString(j)
            }
            notesList += NoteBackupRecord(
                text = item.getString("text"),
                bookSha256 = if (item.isNull("bookSha256")) null else item.optString("bookSha256"),
                bookTitle = if (item.isNull("bookTitle")) null else item.optString("bookTitle"),
                sourcePackage = if (item.isNull("sourcePackage")) null else item.optString("sourcePackage"),
                collections = collections,
                createdAt = item.optLong("createdAt", 0L),
            )
        }
    }

    val imgsList = mutableListOf<SummaryImageBackupRecord>()
    root.optJSONArray("summaryImages")?.let { arr ->
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            imgsList += SummaryImageBackupRecord(
                bookSha256 = if (item.isNull("bookSha256")) null else item.optString("bookSha256"),
                bookTitle = if (item.isNull("bookTitle")) null else item.optString("bookTitle"),
                relativePath = item.getString("relativePath"),
                caption = if (item.isNull("caption")) null else item.optString("caption"),
                createdAt = item.optLong("createdAt", 0L),
            )
        }
    }

    val textSummaries = mutableListOf<TextSummaryBackupRecord>()
    root.optJSONArray("textSummaries")?.let { arr ->
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            textSummaries += TextSummaryBackupRecord(
                bookSha256 = if (item.isNull("bookSha256")) null else item.optString("bookSha256"),
                bookTitle = if (item.isNull("bookTitle")) null else item.optString("bookTitle"),
                kind = item.optString("kind", "chapter"),
                chapterKey = item.optString("chapterKey", ""),
                chapterTitle = if (item.isNull("chapterTitle")) null else item.optString("chapterTitle"),
                pageNumber = if (!item.has("pageNumber") || item.isNull("pageNumber")) {
                    null
                } else {
                    item.optInt("pageNumber")
                },
                sourceRef = if (item.isNull("sourceRef")) null else item.optString("sourceRef"),
                text = item.optString("text"),
                origin = item.optString("origin", "book"),
                updatedAt = item.optLong("updatedAt", 0L),
            )
        }
    }

    return AthenaBackupPayload(
        version = root.optInt("version", 1),
        createdAt = root.optLong("createdAt", System.currentTimeMillis()),
        appVersion = root.optString("appVersion", "0.15.0"),
        categories = catsList,
        libraryFolders = foldersList,
        preferredViewerPackage = if (root.isNull("preferredViewerPackage")) null else root.optString("preferredViewerPackage"),
        themeMode = root.optString("themeMode", "DAY"),
        viewMode = root.optString("viewMode", "TILES"),
        books = booksList,
        notes = notesList,
        summaryImages = imgsList,
        textSummaries = textSummaries,
    )
}
