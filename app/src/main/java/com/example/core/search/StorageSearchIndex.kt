package com.example.core.search

import java.io.File
import java.util.Locale

/**
 * Thread-safe, one-time-built in-memory filename index for [com.example.ui.screens.SearchScreen].
 * Supports incremental additions/removals without triggering full directory re-walks on keystrokes.
 */
class StorageSearchIndex {

    private data class IndexedEntry(
        val path: String,
        val name: String,
        val lowerName: String,
        val tokens: Set<String>
    )

    private val lock = Any()
    private val entriesByPath = LinkedHashMap<String, IndexedEntry>()
    private val tokenToPaths = HashMap<String, MutableSet<String>>()

    @Volatile
    var hasCompletedInitialBuild: Boolean = false
        private set

    fun size(): Int = synchronized(lock) { entriesByPath.size }

    fun isEmpty(): Boolean = synchronized(lock) { entriesByPath.isEmpty() }

    fun replaceAll(paths: Collection<String>, markInitialBuilt: Boolean = true) {
        synchronized(lock) {
            entriesByPath.clear()
            tokenToPaths.clear()
            for (path in paths) {
                addLocked(path)
            }
            if (markInitialBuilt) {
                hasCompletedInitialBuild = true
            }
        }
    }

    fun seedFromCache(paths: Collection<String>) {
        if (paths.isEmpty()) return
        synchronized(lock) {
            for (path in paths) {
                addLocked(path)
            }
            if (entriesByPath.isNotEmpty()) {
                hasCompletedInitialBuild = true
            }
        }
    }

    fun markInitialBuildCompleted() {
        hasCompletedInitialBuild = true
    }

    fun addOrUpdate(path: String): Boolean {
        if (path.isBlank()) return false
        return synchronized(lock) {
            addLocked(path)
        }
    }

    fun remove(path: String): Boolean {
        if (path.isBlank()) return false
        return synchronized(lock) {
            val existing = entriesByPath.remove(path) ?: return@synchronized false
            for (token in existing.tokens) {
                tokenToPaths[token]?.remove(path)
                if (tokenToPaths[token]?.isEmpty() == true) {
                    tokenToPaths.remove(token)
                }
            }
            true
        }
    }

    fun snapshotPaths(): List<String> = synchronized(lock) {
        entriesByPath.keys.toList()
    }

    /**
     * Queries matching paths from the in-memory index using word/segment filtering and [FileSearchRanker].
     * Never triggers directory scanning.
     */
    fun search(
        query: String,
        limit: Int = 150,
        filterExists: Boolean = true
    ): Pair<List<File>, Boolean> {
        val pattern = query.trim()
        if (pattern.isEmpty()) return emptyList<File>() to false

        val queryTokens = tokenizeForLookup(pattern)
        val snapshot = synchronized(lock) {
            if (entriesByPath.isEmpty()) {
                emptyList()
            } else {
                // Fast pre-filter using token buckets when possible, fallback to full entry check.
                val seedCandidates: Collection<IndexedEntry> = if (queryTokens.isNotEmpty()) {
                    val primaryToken = queryTokens.maxByOrNull { it.length }.orEmpty()
                    val exactMatches = tokenToPaths[primaryToken]
                    if (!exactMatches.isNullOrEmpty()) {
                        exactMatches.mapNotNull { entriesByPath[it] }
                    } else {
                        entriesByPath.values
                    }
                } else {
                    entriesByPath.values
                }
                val lowerPattern = pattern.lowercase(Locale.ROOT)
                val out = ArrayList<IndexedEntry>(minOf(seedCandidates.size, 400))
                for (entry in seedCandidates) {
                    val matchesAllTokens = queryTokens.all { qt ->
                        entry.lowerName.contains(qt)
                    }
                    if (entry.lowerName.contains(lowerPattern) || (queryTokens.size > 1 && matchesAllTokens)) {
                        out.add(entry)
                    }
                }
                // If token bucket pre-filter only held exact-word hits and missed substring hits inside longer words,
                // widen within memory so substring queries like "port" still match "report.pdf".
                if (out.size < 300 && seedCandidates !== entriesByPath.values) {
                    val seen = out.mapTo(HashSet(out.size)) { it.path }
                    for (entry in entriesByPath.values) {
                        if (entry.path in seen) continue
                        val matchesAllTokens = queryTokens.all { qt -> entry.lowerName.contains(qt) }
                        if (entry.lowerName.contains(lowerPattern) || (queryTokens.size > 1 && matchesAllTokens)) {
                            out.add(entry)
                            if (out.size >= 400) break
                        }
                    }
                }
                out
            }
        }

        if (snapshot.isEmpty()) return emptyList<File>() to false

        val rankedFiles = snapshot
            .asSequence()
            .mapNotNull { entry ->
                val directScore = FileSearchRanker.relevanceScore(pattern, entry.name)
                val score = when {
                    directScore > 0 -> directScore
                    queryTokens.size > 1 && queryTokens.all { qt -> entry.lowerName.contains(qt) } -> {
                        val tokenSum = queryTokens.sumOf { qt ->
                            FileSearchRanker.relevanceScore(qt, entry.name)
                        }
                        (100 + (tokenSum / queryTokens.size) / 4).coerceAtMost(199)
                    }
                    else -> 0
                }
                if (score > 0) entry to score else null
            }
            .sortedWith(
                compareByDescending<Pair<IndexedEntry, Int>> { it.second }
                    .thenBy { it.first.name.length }
                    .thenBy { it.first.lowerName }
            )
            .take(400)
            .map { File(it.first.path) }
            .toList()
        val filtered = if (filterExists) rankedFiles.filter { it.isFile } else rankedFiles
        val visible = filtered.take(limit)
        val truncated = FileSearchRanker.isTruncated(snapshot.size, limit) || filtered.size > limit
        return visible to truncated
    }

    private fun addLocked(path: String): Boolean {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')
        if (fileName.isBlank()) return false
        val already = entriesByPath[path]
        if (already != null) return false

        val lowerName = fileName.lowercase(Locale.ROOT)
        val tokens = tokenizeForLookup(lowerName).toSet()
        val entry = IndexedEntry(
            path = path,
            name = fileName,
            lowerName = lowerName,
            tokens = tokens
        )
        entriesByPath[path] = entry
        for (token in tokens) {
            tokenToPaths.getOrPut(token) { HashSet() }.add(path)
        }
        return true
    }

    companion object {
        fun tokenizeForLookup(input: String): List<String> {
            return input.lowercase(Locale.ROOT)
                .split(' ', '_', '-', '.', '/', '\\', '(', ')', '[', ']')
                .filter { it.isNotBlank() }
        }
    }
}
