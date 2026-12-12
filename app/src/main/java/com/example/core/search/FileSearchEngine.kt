package com.example.core.search

import android.provider.MediaStore
import com.example.core.filemanager.FileManagerRepository
import com.example.core.security.PathGuard
import com.example.data.filemanager.StorageVolumeInfo
import com.example.data.filemanager.TrashVaultPolicy
import com.example.ui.filemanager.SearchDateRange
import com.example.ui.filemanager.SearchFilters
import com.example.ui.filemanager.SearchLocationScope
import com.example.ui.filemanager.SearchSizeRange
import com.example.ui.filemanager.SearchSortOption
import com.example.ui.filemanager.SearchTypeFilter
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * Pure, unit-testable search engine helpers:
 * - Multi-token whitespace query tokenization & `.ext` extension matching
 * - MediaStore SQL `SELECTION` + `ESCAPE '\'` pushdown builder (zero `File.exists()` in cursor loops)
 * - In-memory `FolderSearchIndex` snapshot
 * - Multi-token candidate filtering, `FileSearchRanker` ranking, and incremental 100-item paging
 * - Human-readable breadcrumb path formatting
 */
object FileSearchEngine {

    const val PAGE_SIZE = 100
    const val MAX_CANDIDATES = 2_000
    private const val ONE_MB = 1024L * 1024L

    sealed interface QueryToken {
        val raw: String

        data class Extension(val extLower: String, override val raw: String) : QueryToken
        data class Text(val termLower: String, override val raw: String) : QueryToken
    }

    data class MediaStoreSqlQuery(
        val selection: String?,
        val selectionArgs: Array<String>?,
        val sortOrder: String
    )

    data class SearchCandidate(
        val file: File,
        val name: String,
        val parentName: String,
        val path: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val isDirectory: Boolean,
        val isHidden: Boolean
    ) {
        val extensionLower: String
            get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase(Locale.US)
    }

    data class SearchPageResult(
        val visibleFiles: List<File>,
        val totalMatchedCount: Int,
        val pageCountLoaded: Int,
        val hasMore: Boolean,
        val allRankedFiles: List<File>
    )

    data class IndexedFolder(
        val file: File,
        val name: String,
        val parentName: String,
        val path: String,
        val lastModifiedMs: Long,
        val isHidden: Boolean
    )

    fun tokenizeQuery(query: String): List<QueryToken> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return trimmed.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .map { part ->
                if (part.startsWith(".") && part.length >= 2) {
                    QueryToken.Extension(
                        extLower = part.removePrefix(".").lowercase(Locale.US),
                        raw = part
                    )
                } else {
                    QueryToken.Text(
                        termLower = part.lowercase(Locale.US),
                        raw = part
                    )
                }
            }
    }

    fun escapeSqlLike(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '%' -> sb.append("\\%")
                '_' -> sb.append("\\_")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun resolveDateBoundsMs(
        dateRange: SearchDateRange,
        customFromMs: Long? = null,
        customToMs: Long? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Long?, Long?> {
        val dayMs = 24L * 60L * 60L * 1000L
        return when (dateRange) {
            SearchDateRange.ANY -> null to null
            SearchDateRange.TODAY -> {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis to null
            }
            SearchDateRange.LAST_7_DAYS -> (nowMs - 7L * dayMs) to null
            SearchDateRange.LAST_30_DAYS -> (nowMs - 30L * dayMs) to null
            SearchDateRange.LAST_YEAR -> (nowMs - 365L * dayMs) to null
            SearchDateRange.CUSTOM -> {
                val normalizedTo = customToMs?.let { toVal ->
                    // Include full end day if midnight was selected
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = toVal
                        set(Calendar.HOUR_OF_DAY, 23)
                        set(Calendar.MINUTE, 59)
                        set(Calendar.SECOND, 59)
                        set(Calendar.MILLISECOND, 999)
                    }
                    cal.timeInMillis
                }
                customFromMs to normalizedTo
            }
        }
    }

    fun resolveSizeBoundsBytes(
        sizeRange: SearchSizeRange,
        customMinBytes: Long? = null,
        customMaxBytes: Long? = null
    ): Pair<Long?, Long?> {
        return when (sizeRange) {
            SearchSizeRange.ANY -> null to null
            SearchSizeRange.UNDER_1_MB -> null to (ONE_MB - 1L)
            SearchSizeRange.FROM_1_TO_10_MB -> ONE_MB to (10L * ONE_MB)
            SearchSizeRange.FROM_10_TO_100_MB -> (10L * ONE_MB + 1L) to (100L * ONE_MB)
            SearchSizeRange.OVER_100_MB -> (100L * ONE_MB + 1L) to null
            SearchSizeRange.CUSTOM -> customMinBytes to customMaxBytes
        }
    }

    fun buildMediaStoreQuerySpec(
        query: String,
        filters: SearchFilters,
        nowMs: Long = System.currentTimeMillis()
    ): MediaStoreSqlQuery {
        val clauses = ArrayList<String>(8)
        val args = ArrayList<String>(12)
        val tokens = tokenizeQuery(query)

        for (tok in tokens) {
            when (tok) {
                is QueryToken.Extension -> {
                    val esc = escapeSqlLike(tok.extLower)
                    clauses += "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
                    args += "%.$esc"
                }
                is QueryToken.Text -> {
                    val esc = escapeSqlLike(tok.termLower)
                    clauses += "(${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR ${MediaStore.Files.FileColumns.DATA} LIKE ? ESCAPE '\\')"
                    args += "%$esc%"
                    args += "%$esc%"
                }
            }
        }

        // Media type / extension pushdown
        when (filters.type) {
            SearchTypeFilter.IMAGES -> {
                clauses += "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?"
                args += MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString()
            }
            SearchTypeFilter.VIDEOS -> {
                clauses += "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?"
                args += MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
            }
            SearchTypeFilter.AUDIO -> {
                clauses += "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?"
                args += MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString()
            }
            SearchTypeFilter.APKS -> {
                val apkOrs = FileManagerRepository.APK_EXTENSIONS.joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
                }
                clauses += "($apkOrs)"
                FileManagerRepository.APK_EXTENSIONS.forEach { ext -> args += "%.${escapeSqlLike(ext)}" }
            }
            SearchTypeFilter.ARCHIVES -> {
                val archOrs = FileManagerRepository.ARCHIVE_EXTENSIONS.joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
                }
                clauses += "($archOrs)"
                FileManagerRepository.ARCHIVE_EXTENSIONS.forEach { ext -> args += "%.${escapeSqlLike(ext)}" }
            }
            SearchTypeFilter.DOCUMENTS -> {
                val docOrs = FileManagerRepository.DOCUMENT_EXTENSIONS.joinToString(" OR ") {
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'"
                }
                clauses += "($docOrs)"
                FileManagerRepository.DOCUMENT_EXTENSIONS.forEach { ext -> args += "%.${escapeSqlLike(ext)}" }
            }
            SearchTypeFilter.ALL, SearchTypeFilter.FOLDERS -> Unit
        }

        // Date pushdown (MediaStore DATE_MODIFIED is seconds)
        val (fromMs, toMs) = resolveDateBoundsMs(
            filters.dateRange,
            filters.customDateFromMs,
            filters.customDateToMs,
            nowMs
        )
        if (fromMs != null) {
            clauses += "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
            args += (fromMs / 1000L).coerceAtLeast(0L).toString()
        }
        if (toMs != null) {
            clauses += "${MediaStore.Files.FileColumns.DATE_MODIFIED} <= ?"
            args += (toMs / 1000L).coerceAtLeast(0L).toString()
        }

        // Size pushdown (bytes)
        val (minBytes, maxBytes) = resolveSizeBoundsBytes(
            filters.sizeRange,
            filters.customMinSizeBytes,
            filters.customMaxSizeBytes
        )
        if (minBytes != null) {
            clauses += "${MediaStore.Files.FileColumns.SIZE} >= ?"
            args += minBytes.coerceAtLeast(0L).toString()
        }
        if (maxBytes != null) {
            clauses += "${MediaStore.Files.FileColumns.SIZE} <= ?"
            args += maxBytes.coerceAtLeast(0L).toString()
        }

        // Location prefix pushdown
        val cleanLoc = filters.locationPath?.replace('\\', '/')?.trimEnd('/')
        if (!cleanLoc.isNullOrBlank() && filters.locationScope != SearchLocationScope.EVERYWHERE) {
            val escLoc = escapeSqlLike(cleanLoc)
            clauses += "${MediaStore.Files.FileColumns.DATA} LIKE ? ESCAPE '\\'"
            args += "$escLoc/%"
        }

        // Hidden filter pushdown
        if (!filters.includeHidden) {
            clauses += "${MediaStore.Files.FileColumns.DISPLAY_NAME} NOT LIKE '.%'"
            clauses += "${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/.%'"
        }

        // Always exclude Android/data and Android/obb at SQL level too
        clauses += "${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/Android/data/%'"
        clauses += "${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/Android/obb/%'"
        clauses += "${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/.FileClawTrash/%'"

        val selection = if (clauses.isEmpty()) null else clauses.joinToString(" AND ")
        val selectionArgs = if (args.isEmpty()) null else args.toTypedArray()
        return MediaStoreSqlQuery(
            selection = selection,
            selectionArgs = selectionArgs,
            sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )
    }

    fun matchesCandidate(
        candidate: SearchCandidate,
        tokens: List<QueryToken>,
        filters: SearchFilters,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!filters.includeHidden && candidate.isHidden) return false

        // Type check
        when (filters.type) {
            SearchTypeFilter.ALL -> Unit
            SearchTypeFilter.FOLDERS -> if (!candidate.isDirectory) return false
            SearchTypeFilter.IMAGES -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.IMAGE_EXTENSIONS) return false
            SearchTypeFilter.VIDEOS -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.VIDEO_EXTENSIONS) return false
            SearchTypeFilter.AUDIO -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.AUDIO_EXTENSIONS) return false
            SearchTypeFilter.DOCUMENTS -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.DOCUMENT_EXTENSIONS) return false
            SearchTypeFilter.APKS -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.APK_EXTENSIONS) return false
            SearchTypeFilter.ARCHIVES -> if (candidate.isDirectory || candidate.extensionLower !in FileManagerRepository.ARCHIVE_EXTENSIONS) return false
        }

        // Location check
        val locPath = filters.locationPath?.replace('\\', '/')?.trimEnd('/')
        if (!locPath.isNullOrBlank() && filters.locationScope != SearchLocationScope.EVERYWHERE) {
            val normPath = candidate.path.replace('\\', '/').trimEnd('/')
            val inside = normPath.equals(locPath, ignoreCase = true) ||
                normPath.startsWith("$locPath/", ignoreCase = true)
            if (!inside) return false
        }

        // Date check
        val (fromMs, toMs) = resolveDateBoundsMs(
            filters.dateRange,
            filters.customDateFromMs,
            filters.customDateToMs,
            nowMs
        )
        if (fromMs != null && candidate.lastModifiedMs > 0L && candidate.lastModifiedMs < fromMs) return false
        if (fromMs != null && candidate.lastModifiedMs <= 0L) return false
        if (toMs != null && candidate.lastModifiedMs > toMs) return false

        // Size check (directories only match ANY size unless user explicitly filtered size, in which case dirs don't have size)
        val (minBytes, maxBytes) = resolveSizeBoundsBytes(
            filters.sizeRange,
            filters.customMinSizeBytes,
            filters.customMaxSizeBytes
        )
        if (minBytes != null || maxBytes != null) {
            if (candidate.isDirectory) return false
            if (minBytes != null && candidate.sizeBytes < minBytes) return false
            if (maxBytes != null && candidate.sizeBytes > maxBytes) return false
        }

        // Token AND matching
        if (tokens.isNotEmpty()) {
            val nameLower = candidate.name.lowercase(Locale.US)
            val parentLower = candidate.parentName.lowercase(Locale.US)
            for (token in tokens) {
                val matched = when (token) {
                    is QueryToken.Extension ->
                        !candidate.isDirectory && candidate.extensionLower == token.extLower
                    is QueryToken.Text ->
                        nameLower.contains(token.termLower) || parentLower.contains(token.termLower)
                }
                if (!matched) return false
            }
        }

        return true
    }

    fun scoreCandidate(candidate: SearchCandidate, tokens: List<QueryToken>, fullQuery: String): Int {
        if (tokens.isEmpty()) return if (candidate.isDirectory) 10 else 0
        var total = 0
        val wholeScore = FileSearchRanker.relevanceScore(fullQuery, candidate.name)
        total += wholeScore
        for (tok in tokens) {
            total += when (tok) {
                is QueryToken.Extension -> if (!candidate.isDirectory && candidate.extensionLower == tok.extLower) 140 else 0
                is QueryToken.Text -> {
                    val s = FileSearchRanker.relevanceScore(tok.termLower, candidate.name)
                    when {
                        s > 0 -> s
                        candidate.parentName.contains(tok.termLower, ignoreCase = true) -> 55
                        else -> 0
                    }
                }
            }
        }
        if (candidate.isDirectory) total += 25
        return total
    }

    fun sortAndRankCandidates(
        candidates: List<SearchCandidate>,
        query: String,
        sort: SearchSortOption
    ): List<File> {
        val tokens = tokenizeQuery(query)
        val comparator: Comparator<SearchCandidate> = when (sort) {
            SearchSortOption.RELEVANCE -> {
                if (tokens.isEmpty()) {
                    compareByDescending<SearchCandidate> { it.lastModifiedMs }
                        .thenBy { it.name.lowercase(Locale.US) }
                } else {
                    compareByDescending<SearchCandidate> { scoreCandidate(it, tokens, query) }
                        .thenBy { it.name.length }
                        .thenByDescending { it.lastModifiedMs }
                        .thenBy { it.name.lowercase(Locale.US) }
                }
            }
            SearchSortOption.DATE_DESC ->
                compareByDescending<SearchCandidate> { it.lastModifiedMs }.thenBy { it.name.lowercase(Locale.US) }
            SearchSortOption.DATE_ASC ->
                compareBy<SearchCandidate> { if (it.lastModifiedMs <= 0L) Long.MAX_VALUE else it.lastModifiedMs }
                    .thenBy { it.name.lowercase(Locale.US) }
            SearchSortOption.SIZE_DESC ->
                compareByDescending<SearchCandidate> { if (it.isDirectory) -1L else it.sizeBytes }
                    .thenBy { it.name.lowercase(Locale.US) }
            SearchSortOption.SIZE_ASC ->
                compareBy<SearchCandidate> { if (it.isDirectory) Long.MAX_VALUE else it.sizeBytes }
                    .thenBy { it.name.lowercase(Locale.US) }
            SearchSortOption.NAME_ASC ->
                compareBy<SearchCandidate> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.US) }
            SearchSortOption.NAME_DESC ->
                compareBy<SearchCandidate> { !it.isDirectory }.thenByDescending { it.name.lowercase(Locale.US) }
        }
        return candidates.sortedWith(comparator).map { it.file }
    }

    /**
     * Finds all non-overlapping highlight ranges for multi-token queries in [name].
     */
    fun findTokenHighlightRanges(query: String, name: String): List<FileSearchRanker.HighlightRange> {
        val tokens = tokenizeQuery(query)
        if (tokens.isEmpty() || name.isEmpty()) return emptyList()
        val lowerName = name.lowercase(Locale.US)
        val rawRanges = ArrayList<FileSearchRanker.HighlightRange>()
        for (tok in tokens) {
            val needle = when (tok) {
                is QueryToken.Extension -> ".${tok.extLower}"
                is QueryToken.Text -> tok.termLower
            }
            if (needle.isEmpty()) continue
            var startAt = 0
            while (startAt < lowerName.length) {
                val idx = lowerName.indexOf(needle, startAt)
                if (idx < 0) break
                rawRanges += FileSearchRanker.HighlightRange(idx, idx + needle.length)
                startAt = idx + needle.length
            }
        }
        if (rawRanges.isEmpty()) return emptyList()
        val sorted = rawRanges.sortedWith(compareBy<FileSearchRanker.HighlightRange> { it.start }.thenByDescending { it.end })
        val merged = ArrayList<FileSearchRanker.HighlightRange>(sorted.size)
        var cur = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.start <= cur.end) {
                cur = FileSearchRanker.HighlightRange(cur.start, maxOf(cur.end, next.end))
            } else {
                merged += cur
                cur = next
            }
        }
        merged += cur
        return merged
    }

    /**
     * Converts `/storage/emulated/0/Download/Reports/budget.pdf` into
     * `"Internal storage > Download > Reports"` (truncating deep middles gracefully).
     */
    fun formatReadableBreadcrumb(
        file: File,
        internalRootPath: String = "/storage/emulated/0",
        volumes: List<StorageVolumeInfo> = emptyList()
    ): String {
        val parent = file.parentFile ?: return "Storage"
        val normParent = parent.absolutePath.replace('\\', '/').trimEnd('/')
        val normInternal = internalRootPath.replace('\\', '/').trimEnd('/')

        val matchingVolume = volumes.firstOrNull { vol ->
            val vRoot = vol.rootPath.replace('\\', '/').trimEnd('/')
            normParent.equals(vRoot, ignoreCase = true) || normParent.startsWith("$vRoot/", ignoreCase = true)
        }

        val (rootLabel, relPath) = when {
            normParent.equals(normInternal, ignoreCase = true) -> "Internal storage" to ""
            normParent.startsWith("$normInternal/", ignoreCase = true) ->
                "Internal storage" to normParent.substring(normInternal.length + 1)
            normParent == "/sdcard" -> "Internal storage" to ""
            normParent.startsWith("/sdcard/", ignoreCase = true) ->
                "Internal storage" to normParent.substring("/sdcard/".length)
            matchingVolume != null -> {
                val vRoot = matchingVolume.rootPath.replace('\\', '/').trimEnd('/')
                val rel = if (normParent.length > vRoot.length) normParent.substring(vRoot.length + 1) else ""
                matchingVolume.label to rel
            }
            else -> "" to normParent.trimStart('/')
        }

        val segments = relPath.split('/').filter { it.isNotBlank() }
        val allParts = buildList {
            if (rootLabel.isNotBlank()) add(rootLabel)
            addAll(segments)
        }
        if (allParts.isEmpty()) return parent.name.ifBlank { "Storage" }
        if (allParts.size <= 3) return allParts.joinToString(" › ")
        return "${allParts.first()} › … › ${allParts[allParts.size - 2]} › ${allParts.last()}"
    }

    fun slicePage(allRanked: List<File>, pagesLoaded: Int, pageSize: Int = PAGE_SIZE): SearchPageResult {
        val safePages = pagesLoaded.coerceAtLeast(1)
        val limit = (safePages * pageSize).coerceAtMost(allRanked.size)
        return SearchPageResult(
            visibleFiles = allRanked.take(limit),
            totalMatchedCount = allRanked.size,
            pageCountLoaded = safePages,
            hasMore = limit < allRanked.size,
            allRankedFiles = allRanked
        )
    }

    fun buildFolderIndexFromRoots(
        roots: List<File>,
        protectedRoots: List<File>,
        maxFolders: Int = 6_000,
        shouldContinue: () -> Boolean = { true }
    ): List<IndexedFolder> {
        val protectedNorms = protectedRoots.map { root ->
            runCatching { root.canonicalPath }.getOrElse { root.absolutePath }.replace('\\', '/').trimEnd('/').lowercase(Locale.US)
        }
        val out = ArrayList<IndexedFolder>(256)
        val seen = HashSet<String>(512)
        val queue = ArrayDeque<Pair<File, Int>>()
        for (r in roots) {
            if (r.exists() && r.isDirectory) {
                queue.addLast(r to 0)
            }
        }
        while (queue.isNotEmpty() && out.size < maxFolders && shouldContinue()) {
            val (dir, depth) = queue.removeFirst()
            if (depth > 8) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (!shouldContinue() || out.size >= maxFolders) break
                if (!child.isDirectory) continue
                val norm = child.absolutePath.replace('\\', '/').trimEnd('/')
                val lower = norm.lowercase(Locale.US)
                if (PathGuard.isRestrictedAndroidSubtree(child)) continue
                if (TrashVaultPolicy.isTrashPath(norm)) continue
                if (protectedNorms.any { prot -> lower == prot || lower.startsWith("$prot/") }) continue
                if (child.name.equals(".thumbnails", ignoreCase = true) ||
                    child.name.equals(".FileClawTrash", ignoreCase = true)
                ) continue

                val isHidden = child.name.startsWith(".") || norm.split('/').any { it.startsWith(".") }
                if (seen.add(lower)) {
                    out.add(
                        IndexedFolder(
                            file = child,
                            name = child.name,
                            parentName = child.parentFile?.name.orEmpty(),
                            path = norm,
                            lastModifiedMs = child.lastModified(),
                            isHidden = isHidden
                        )
                    )
                }
                if (depth < 7 && !isHidden) {
                    queue.addLast(child to (depth + 1))
                }
            }
        }
        return out
    }
}
