package com.projectathena.app.data

/**
 * Extractive summaries built only from text already inside an ebook.
 * The result is a short selection of the book's own sentences, so each
 * summary can point back at the chapter or pages it was read from.
 */
object BookSummarizer {
    enum class Profile(val maxSentences: Int, val maxWords: Int) {
        OVERVIEW(4, 150),
        CHAPTER(3, 80),
    }

    private val boilerplate = Regex(
        "(?i)\\b(copyright|all rights reserved|isbn|printed in|library of congress|" +
            "table of contents|www\\.|https?://|no part of this|reproduced or transmitted|" +
            "no extractable text|no readable text)\\b",
    )
    private val frontMatterTitle = Regex(
        "(?i)^(cover|covers|title page|title|copyright|contents|table of contents|toc|" +
            "dedication|epigraph|also by|praise( for)?|front matter|half[- ]title)$",
    )
    private val stopWords = setOf(
        "that", "this", "with", "from", "have", "were", "been", "they", "their",
        "about", "into", "your", "when", "what", "which", "would", "could",
        "there", "these", "those", "than", "then", "them", "some", "such",
    )

    fun isReadableBookText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 80) return false
        if (trimmed.startsWith("No extractable text")) return false
        if (trimmed.startsWith("No readable text")) return false
        return true
    }

    fun isFrontMatter(title: String): Boolean = frontMatterTitle.matches(title.trim())

    fun preferredOpeningItem(items: List<BookTocItem>): BookTocItem? {
        if (items.isEmpty()) return null
        return items.firstOrNull { item ->
            item.level <= 1 && !isFrontMatter(item.title)
        } ?: items.first()
    }

    fun chaptersToSummarize(items: List<BookTocItem>, limit: Int = 8): List<BookTocItem> {
        val content = items.filter { !isFrontMatter(it.title) }
        val topLevel = content.filter { it.level == 0 }
        val chosen = if (topLevel.size >= 3) topLevel else content
        return chosen.take(limit)
    }

    /** Last page to read, inclusive. Stops before the next bookmark. */
    fun chapterPageEnd(startPage: Int, followingPages: List<Int>, maxPages: Int = 4): Int {
        val next = followingPages.firstOrNull { it > startPage }
        val untilNext = if (next != null) next - 1 else startPage + maxPages - 1
        return untilNext.coerceAtMost(startPage + maxPages - 1).coerceAtLeast(startPage)
    }

    fun summarize(text: String, profile: Profile): String? {
        if (!isReadableBookText(text)) return null
        val sentences = sentences(text).filter { isUsefulSentence(it) }
        if (sentences.isEmpty()) return null

        val chosen = mutableListOf<String>()
        val chosenWords = mutableListOf<Set<String>>()
        var words = 0
        for (sentence in sentences) {
            if (chosen.size >= profile.maxSentences) break
            val content = contentWords(sentence)
            if (chosenWords.any { tooSimilar(content, it) }) continue
            val sentenceWords = wordCount(sentence)
            if (words > 0 && words + sentenceWords > profile.maxWords) continue
            chosen += sentence
            chosenWords += content
            words += sentenceWords
        }
        if (chosen.isEmpty()) return null
        return chosen.joinToString(" ")
    }

    private fun sentences(text: String): List<String> {
        val normalized = text
            .replace("\r\n", "\n")
            .replace(Regex("(?<!\\n)\\n(?!\\n)"), " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n+ *"), "\n")
            .trim()
        if (normalized.isBlank()) return emptyList()
        return normalized
            .split(Regex("\\n+|(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun isUsefulSentence(sentence: String): Boolean {
        val words = wordCount(sentence)
        if (words < 8 || words > 55) return false
        if (boilerplate.containsMatchIn(sentence)) return false
        val letters = sentence.count { it.isLetter() }
        if (letters < sentence.length * 0.55) return false
        return true
    }

    private fun wordCount(sentence: String): Int =
        sentence.split(Regex("\\s+")).count { it.isNotBlank() }

    private fun contentWords(sentence: String): Set<String> =
        sentence.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length > 3 && it !in stopWords }
            .toSet()

    private fun tooSimilar(candidate: Set<String>, chosen: Set<String>): Boolean {
        if (candidate.isEmpty() || chosen.isEmpty()) return false
        val overlap = candidate.intersect(chosen).size.toDouble()
        val smaller = minOf(candidate.size, chosen.size)
        return overlap / smaller >= 0.72
    }
}
