package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.AppRepository
import com.example.data.RecentFileEntity
import com.example.data.SettingEntity
import com.example.core.format.Detection
import com.example.core.format.DocxPreviewPolicy
import com.example.core.format.FileKind
import com.example.core.format.FormatDetector
import com.example.core.format.FormatRegistry
import com.example.core.format.Support
import com.example.core.io.AtomicFileWriter
import com.example.core.io.BatchFileOperations
import com.example.core.io.EditCopyStorage
import com.example.core.io.TextEncoding
import com.example.core.io.TextLoadException
import com.example.core.io.TextLoader
import com.example.core.model3d.Mesh
import com.example.core.model3d.MeshParser
import com.example.core.security.PathGuard
import com.example.core.text.EpubReader
import com.example.core.text.OdfTextExtractor
import com.example.core.text.RtfExtractor
import com.example.services.FileManager
import com.example.utils.DocxPreviewDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.io.InputStream

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val fileManager = FileManager()
    private val repository: AppRepository

    val fileManagerSession: com.example.ui.filemanager.FileManagerWorkspaceSession by lazy {
        com.example.ui.filemanager.FileManagerWorkspaceSession(application)
    }

    // Indexing for super-fast search (built once per session and updated incrementally)
    private val storageSearchIndex = com.example.core.search.StorageSearchIndex()
    private var initialIndexJob: kotlinx.coroutines.Job? = null
    
    private val _isIndexing = MutableStateFlow(false)
    val isIndexing: StateFlow<Boolean> = _isIndexing.asStateFlow()

    data class ArchiveExtractProgressState(
        val archiveName: String,
        val processedEntries: Int = 0,
        val totalEntries: Int = 0,
        val bytesExtracted: Long = 0L,
        val totalBytes: Long = 0L,
        val currentEntry: String = ""
    )

    private val _archiveExtractProgress = MutableStateFlow<ArchiveExtractProgressState?>(null)
    val archiveExtractProgress: StateFlow<ArchiveExtractProgressState?> = _archiveExtractProgress.asStateFlow()

    private val _pendingApkInstallFile = MutableStateFlow<File?>(null)
    val pendingApkInstallFile: StateFlow<File?> = _pendingApkInstallFile.asStateFlow()

    fun consumePendingApkInstall() {
        _pendingApkInstallFile.value = null
    }

    private val _searchTermsHistory = MutableStateFlow<List<String>>(emptyList())
    val searchTermsHistory: StateFlow<List<String>> = _searchTermsHistory.asStateFlow()

    private val _favoritePaths = MutableStateFlow<Set<String>>(emptySet())
    val favoritePaths: StateFlow<Set<String>> = _favoritePaths.asStateFlow()

    private fun loadFavorites() {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val set = prefs.getStringSet("favorite_file_paths", emptySet()) ?: emptySet()
        _favoritePaths.value = set
    }

    fun toggleFavorite(path: String) {
        val current = _favoritePaths.value.toMutableSet()
        if (current.contains(path)) {
            current.remove(path)
        } else {
            current.add(path)
        }
        _favoritePaths.value = current
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putStringSet("favorite_file_paths", current).apply()
    }

    fun isFavorite(path: String): Boolean {
        return _favoritePaths.value.contains(path)
    }

    private fun loadFileManagerMaximized(): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_FILE_MANAGER_MAXIMIZED, false)
    }

    private val _isFileManagerMaximized = MutableStateFlow(loadFileManagerMaximized())
    val isFileManagerMaximized: StateFlow<Boolean> = _isFileManagerMaximized.asStateFlow()

    fun setFileManagerMaximized(maximized: Boolean) {
        _isFileManagerMaximized.value = maximized
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_FILE_MANAGER_MAXIMIZED, maximized).apply()
    }

    private fun loadFileManagerRouteStack(): List<com.example.ui.filemanager.FileManagerRoute> {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FILE_MANAGER_ROUTE_STACK, null)
        return com.example.ui.filemanager.FileManagerRouteStackSerializer.fromJson(raw)
    }

    private val _fileManagerRouteStack = MutableStateFlow<List<com.example.ui.filemanager.FileManagerRoute>>(
        loadFileManagerRouteStack()
    )
    val fileManagerRouteStack: StateFlow<List<com.example.ui.filemanager.FileManagerRoute>> =
        _fileManagerRouteStack.asStateFlow()

    fun updateFileManagerRouteStack(stack: List<com.example.ui.filemanager.FileManagerRoute>) {
        val normalized = stack.ifEmpty {
            listOf(com.example.ui.filemanager.FileManagerRoute.Dashboard)
        }
        _fileManagerRouteStack.value = normalized
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit()
            .putString(
                KEY_FILE_MANAGER_ROUTE_STACK,
                com.example.ui.filemanager.FileManagerRouteStackSerializer.toJson(normalized)
            )
            .apply()
    }

    private fun loadHomeDrawerTab(): Int {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        return prefs.getInt(KEY_HOME_DRAWER_TAB, 0).coerceIn(0, 1)
    }

    private fun loadHomeDrawerOpen(): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_HOME_DRAWER_OPEN, false)
    }

    private val _homeDrawerTab = MutableStateFlow(loadHomeDrawerTab())
    val homeDrawerTab: StateFlow<Int> = _homeDrawerTab.asStateFlow()

    private val _isHomeDrawerOpen = MutableStateFlow(loadHomeDrawerOpen())
    val isHomeDrawerOpen: StateFlow<Boolean> = _isHomeDrawerOpen.asStateFlow()

    fun setHomeDrawerTab(tab: Int) {
        val clamped = tab.coerceIn(0, 1)
        _homeDrawerTab.value = clamped
        getApplication<Application>()
            .getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HOME_DRAWER_TAB, clamped)
            .apply()
    }

    fun setHomeDrawerOpen(isOpen: Boolean) {
        _isHomeDrawerOpen.value = isOpen
        getApplication<Application>()
            .getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HOME_DRAWER_OPEN, isOpen)
            .apply()
    }

    private fun loadFileManagerViewerOpen(): Boolean {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val wasOpen = prefs.getBoolean(KEY_FILE_MANAGER_VIEWER_OPEN, false)
        if (!wasOpen) return false
        val path = prefs.getString(KEY_FILE_MANAGER_VIEWER_PATH, null)
        if (!path.isNullOrBlank() && File(path).exists()) {
            return true
        }
        prefs.edit()
            .remove(KEY_FILE_MANAGER_VIEWER_OPEN)
            .remove(KEY_FILE_MANAGER_VIEWER_PATH)
            .apply()
        return false
    }

    private val _fileManagerViewerOpen = MutableStateFlow(loadFileManagerViewerOpen())
    val fileManagerViewerOpen: StateFlow<Boolean> = _fileManagerViewerOpen.asStateFlow()

    fun openFileInFileManager(fileEntity: RecentFileEntity, archivePassword: String = "") {
        _fileManagerViewerOpen.value = true
        getApplication<Application>()
            .getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FILE_MANAGER_VIEWER_OPEN, true)
            .putString(KEY_FILE_MANAGER_VIEWER_PATH, fileEntity.path)
            .apply()
        openFileInternal(fileEntity, archivePassword, emitNavigation = false)
    }

    fun closeFileManagerViewer() {
        openFileJob?.cancel()
        _loadingFilePath.value = null
        _isEditMode.value = false
        _fileManagerViewerOpen.value = false
        getApplication<Application>()
            .getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_FILE_MANAGER_VIEWER_OPEN)
            .remove(KEY_FILE_MANAGER_VIEWER_PATH)
            .apply()
    }

    private val _pendingReopenArchiveModal = MutableStateFlow(false)
    val pendingReopenArchiveModal: StateFlow<Boolean> = _pendingReopenArchiveModal.asStateFlow()

    fun requestFileManagerArchiveModal() {
        closeFileManagerViewer()
        setHomeDrawerTab(1)
        setFileManagerMaximized(true)
        fileManagerSession.repository.operationRepository.resumeActiveArchiveJobIfNeeded()
        _pendingReopenArchiveModal.value = true
    }

    fun consumePendingReopenArchiveModal() {
        _pendingReopenArchiveModal.value = false
    }

    fun openFileManagerFolderFromNotification(folderPath: String) {
        val dir = File(folderPath)
        if (!dir.exists() || !dir.isDirectory) return
        closeFileManagerViewer()
        setHomeDrawerTab(1)
        setFileManagerMaximized(true)
        val top = _fileManagerRouteStack.value.lastOrNull()
        if (top !is com.example.ui.filemanager.FileManagerRoute.FolderBrowser || top.path != dir.absolutePath) {
            val targetRoute = com.example.ui.filemanager.FileManagerRoute.FolderBrowser(
                path = dir.absolutePath,
                title = dir.name.ifBlank { "Folder" }
            )
            updateFileManagerRouteStack(
                listOf(
                    com.example.ui.filemanager.FileManagerRoute.Dashboard,
                    targetRoute
                )
            )
        }
        fileManagerSession.refreshTick++
    }

    fun restoreFileManagerViewerIfNeeded() {
        if (!_fileManagerViewerOpen.value) return
        if (_currentFileState.value !is FileContentState.Idle) return
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val savedPath = prefs.getString(KEY_FILE_MANAGER_VIEWER_PATH, null)
        val file = savedPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (file == null || !file.exists()) {
            closeFileManagerViewer()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.getRecentFileByPath(file.absolutePath)
            val entity = existing ?: RecentFileEntity(
                path = file.absolutePath,
                name = file.name,
                size = file.length(),
                extension = file.extension.lowercase(),
                lastOpened = System.currentTimeMillis(),
                isSample = false
            )
            openFileInternal(entity, emitNavigation = false)
        }
    }

    fun saveLastAppRoute(route: String) {
        if (route == "splash") return
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_APP_ROUTE, route).apply()
    }

    fun getLastRestorableAppRoute(): String {
        if (_fileManagerViewerOpen.value) return "home"
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_LAST_APP_ROUTE, "home") ?: "home"
        return when (saved) {
            "preview", "editor" -> {
                val path = prefs.getString("last_previewed_file_path", null)
                if (!path.isNullOrBlank() && File(path).exists()) saved else "home"
            }
            "all_files", "search", "settings", "home" -> saved
            else -> "home"
        }
    }

    fun restoreLastPreviewedFileIfNeeded() {
        val current = _currentFileState.value
        if (current !is FileContentState.Idle) return
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val lastPath = prefs.getString("last_previewed_file_path", null) ?: return
        val file = File(lastPath)
        if (!file.exists()) return
        viewModelScope.launch(Dispatchers.IO) {
            val existing = repository.getRecentFileByPath(file.absolutePath)
            val entity = existing ?: RecentFileEntity(
                path = file.absolutePath,
                name = file.name,
                size = file.length(),
                extension = file.extension.lowercase(),
                lastOpened = System.currentTimeMillis(),
                isSample = false
            )
            openFile(entity)
        }
    }

    private fun loadSearchTermsHistory() {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val historyStr = prefs.getString("search_terms_history", "") ?: ""
        if (historyStr.isEmpty()) return
        _searchTermsHistory.value = parseSearchTermsHistory(historyStr)
    }

    /** Reads the JSON-array format (v1.3.0+), falling back to the legacy "|*|"-joined format. */
    private fun parseSearchTermsHistory(raw: String): List<String> {
        return try {
            val json = org.json.JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val term = json.optString(index)
                    if (term.isNotEmpty()) add(term)
                }
            }
        } catch (_: org.json.JSONException) {
            raw.split("|*|").filter { it.isNotEmpty() }
        }
    }

    private fun persistSearchTermsHistory(current: List<String>) {
        val prefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val json = org.json.JSONArray()
        current.forEach { json.put(it) }
        prefs.edit().putString("search_terms_history", json.toString()).apply()
    }

    fun clearSearchTermsHistory() {
        _searchTermsHistory.value = emptyList()
        persistSearchTermsHistory(emptyList())
    }

    fun addSearchTermToHistory(term: String) {
        if (term.trim().isEmpty()) return
        val current = _searchTermsHistory.value.toMutableList()
        current.remove(term.trim()) // Remove if exists to bring to front
        current.add(0, term.trim()) // Add to front
        if (current.size > 15) {
            current.removeAt(current.size - 1)
        }
        _searchTermsHistory.value = current
        persistSearchTermsHistory(current)
    }

    fun removeSearchTermFromHistory(term: String) {
        val current = _searchTermsHistory.value.toMutableList()
        current.remove(term)
        _searchTermsHistory.value = current
        persistSearchTermsHistory(current)
    }

    init {
        val database = AppDatabase.getDatabase(application)
        repository = AppRepository(database.recentFileDao(), database.settingDao())
        
        loadSearchTermsHistory()
        loadFavorites()

        
        // Initialize settings, clean up sample files, and build search index from stored cache and background scanner
        viewModelScope.launch(Dispatchers.IO) {
            // Fix Settings DB initialization to inspect real Dao row
            val dbSettings = database.settingDao().getSettingsDirect()
            if (dbSettings == null) {
                repository.updateSettings(SettingEntity())
            }

            // Delete previously created sample files and history older than 7 days
            repository.deleteSampleFiles()
            repository.purgeExpiredHistory()

            // Legacy per-open copies are no longer made; reclaim any left behind by older versions.
            File(application.cacheDir, "file_cache").deleteRecursively()

            // 1. Immediately load previously saved index from device files cache if any
            try {
                val cacheFile = File(getApplication<Application>().cacheDir, "device_files_cache.txt")
                if (cacheFile.exists()) {
                    val lines = cacheFile.readLines()
                    storageSearchIndex.seedFromCache(lines)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun ensureStorageIndexBuiltOnce() {
        if (storageSearchIndex.hasCompletedInitialBuild && !storageSearchIndex.isEmpty()) return
        if (initialIndexJob?.isActive == true) return
        initialIndexJob = viewModelScope.launch(Dispatchers.IO) {
            scanAndPopulateStorageIndex()
        }
    }

    fun buildStorageIndex() {
        if (initialIndexJob?.isActive == true) return
        initialIndexJob = viewModelScope.launch(Dispatchers.IO) {
            scanAndPopulateStorageIndex()
        }
    }

    private suspend fun scanAndPopulateStorageIndex() {
        if (_isIndexing.value) return
        val showProgress = storageSearchIndex.isEmpty()
        if (showProgress) {
            _isIndexing.value = true
        }
        try {
            val rootDir = File("/storage/emulated/0")
            val appFilesDir = getApplication<Application>().filesDir
            val externalFilesDir = getApplication<Application>().getExternalFilesDir(null)
            val freshList = mutableListOf<String>()

            val dirsToScan = mutableListOf<File>()
            if (rootDir.exists()) {
                dirsToScan.add(rootDir)
                val defaultDirs = listOf("Download", "Documents", "DCIM", "Pictures", "Music")
                for (dirName in defaultDirs) {
                    val sub = File(rootDir, dirName)
                    if (sub.exists() && sub.isDirectory) {
                        dirsToScan.add(sub)
                    }
                }
            }
            if (appFilesDir.exists()) {
                dirsToScan.add(appFilesDir)
            }
            if (externalFilesDir != null && externalFilesDir.exists()) {
                dirsToScan.add(externalFilesDir)
            }

            for (dir in dirsToScan.distinctBy { it.absolutePath }) {
                if (dir.exists()) {
                    dir.walkTopDown()
                        .maxDepth(INDEX_MAX_DEPTH)
                        .onEnter { d ->
                            val name = d.name
                            !name.startsWith(".") &&
                                !name.equals("Android", ignoreCase = true) &&
                                !name.contains("cache", ignoreCase = true) &&
                                !name.contains("tmp", ignoreCase = true) &&
                                !name.contains("com.", ignoreCase = true)
                        }
                        .filter { it.isFile }
                        .take(INDEX_MAX_FILES)
                        .forEach {
                            if (freshList.size < INDEX_MAX_FILES) {
                                freshList.add(it.absolutePath)
                            }
                        }
                }
            }

            val uniqueList = freshList.distinct()
            storageSearchIndex.replaceAll(uniqueList, markInitialBuilt = true)

            // Persist the updated flat files cache
            try {
                val cacheFile = File(getApplication<Application>().cacheDir, "device_files_cache.txt")
                cacheFile.writeText(uniqueList.joinToString("\n"))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } catch (e: Exception) {
            storageSearchIndex.markInitialBuildCompleted()
            e.printStackTrace()
        } finally {
            _isIndexing.value = false
        }
    }

    // Call this whenever files are modified, saved, or imported, to dynamically update search results!
    private fun indexFile(filePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (storageSearchIndex.addOrUpdate(filePath)) {
                try {
                    val cacheFile = File(getApplication<Application>().cacheDir, "device_files_cache.txt")
                    cacheFile.appendText(filePath + "\n")
                } catch (e: java.io.IOException) {
                    e.printStackTrace()
                }
            }
        }
    }

    // Settings State
    val settingsState: StateFlow<SettingEntity> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingEntity()
    )

    // Recent files state combined with search query
    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized = _isInitialized.asStateFlow()

    val recentFilesState: StateFlow<List<RecentFileEntity>> = repository.allRecentFiles
        .combine(_searchQuery) { files, query ->
            _isInitialized.value = true
            if (query.isEmpty()) {
                files
            } else {
                files.filter { it.name.contains(query, ignoreCase = true) }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Current open file states
    sealed class FileContentState {
        object Idle : FileContentState()
        data class Loading(val file: RecentFileEntity? = null) : FileContentState()

        /**
         * [truncated] and [readOnlyReason] are flags, never text inside [content]: the editor refuses to
         * save a truncated or converted view, so it can never overwrite the original with a fragment.
         */
        data class TextSuccess(
            val content: String,
            val file: RecentFileEntity,
            val truncated: Boolean = false,
            val totalBytes: Long = 0,
            val charsetName: String = "UTF-8",
            val hadBom: Boolean = false,
            val readOnlyReason: String? = null
        ) : FileContentState() {
            val editable: Boolean get() = !truncated && readOnlyReason == null
        }

        data class CsvSuccess(
            val rows: List<List<String>>,
            val file: RecentFileEntity,
            val truncated: Boolean = false,
            val readOnlyReason: String? = null,
            val table: FileManager.TableData? = null
        ) : FileContentState() {
            val editable: Boolean get() = !truncated && readOnlyReason == null && table != null
        }

        data class ZipSuccess(val root: FileManager.ZipNode, val file: RecentFileEntity, val password: String = "") : FileContentState()
        data class ArchivePasswordRequired(val file: RecentFileEntity) : FileContentState()
        data class ImageSuccess(val file: RecentFileEntity) : FileContentState()
        data class SvgSuccess(val file: RecentFileEntity) : FileContentState()
        data class PdfSuccess(val file: RecentFileEntity) : FileContentState()
        data class DocxSuccess(val file: RecentFileEntity) : FileContentState()
        data class DocxPreviewLimitExceeded(val file: RecentFileEntity, val maxBytes: Long) : FileContentState()
        data class PptxSuccess(val file: RecentFileEntity) : FileContentState()
        data class MediaSuccess(val file: RecentFileEntity, val isAudio: Boolean) : FileContentState()
        data class SqliteSuccess(val file: RecentFileEntity) : FileContentState()
        data class FontSuccess(val file: RecentFileEntity) : FileContentState()
        data class Model3dSuccess(val mesh: Mesh, val file: RecentFileEntity, val label: String) : FileContentState()
        data class HtmlSuccess(val html: String, val file: RecentFileEntity, val title: String) : FileContentState()
        data class BinarySuccess(
            val hexRows: List<String>,
            val asciiRows: List<String>,
            val file: RecentFileEntity,
            val label: String? = null,
            val note: String? = null
        ) : FileContentState()
        data class Error(val message: String) : FileContentState()

        /** The file this state is showing, whichever viewer it belongs to. */
        val fileOrNull: RecentFileEntity?
            get() = when (this) {
                is Loading -> file
                is TextSuccess -> file
                is CsvSuccess -> file
                is ZipSuccess -> file
                is ArchivePasswordRequired -> file
                is ImageSuccess -> file
                is SvgSuccess -> file
                is PdfSuccess -> file
                is DocxSuccess -> file
                is DocxPreviewLimitExceeded -> file
                is PptxSuccess -> file
                is MediaSuccess -> file
                is SqliteSuccess -> file
                is FontSuccess -> file
                is Model3dSuccess -> file
                is HtmlSuccess -> file
                is BinarySuccess -> file
                else -> null
            }
    }

    private val _currentFileState = MutableStateFlow<FileContentState>(FileContentState.Idle)
    val currentFileState: StateFlow<FileContentState> = _currentFileState.asStateFlow()

    /**
     * Inline edit mode for MD/TXT preview: the preview screen stays in place and morphs into an
     * editor instead of pushing a separate editor route. The draft text itself is intentionally
     * kept as transient Compose state inside [com.example.ui.screens.FilePreviewScreen] (same
     * pattern as EditorScreen) so no TextFieldValue ever leaks into the ViewModel.
     */
    private val _isEditMode = MutableStateFlow(false)
    val isEditMode: StateFlow<Boolean> = _isEditMode.asStateFlow()

    /** Enters inline edit mode for the currently open text file. Returns false when not allowed. */
    fun enterEditMode(): Boolean {
        val current = _currentFileState.value as? FileContentState.TextSuccess ?: return false
        if (!current.editable) return false
        _isEditMode.value = true
        return true
    }

    /** Leaves inline edit mode and drops any unconfirmed draft (call only after user confirmation). */
    fun exitEditMode() {
        _isEditMode.value = false
    }

    private val _expandedZipPaths = MutableStateFlow<Set<String>>(emptySet())
    val expandedZipPaths: StateFlow<Set<String>> = _expandedZipPaths.asStateFlow()

    fun toggleZipPathExpanded(path: String) {
        val current = _expandedZipPaths.value.toMutableSet()
        if (current.contains(path)) {
            current.remove(path)
        } else {
            current.add(path)
        }
        _expandedZipPaths.value = current
    }

    fun expandZipPath(path: String) {
        val current = _expandedZipPaths.value.toMutableSet()
        current.add(path)
        _expandedZipPaths.value = current
    }

    private val _loadingFilePath = MutableStateFlow<String?>(null)
    val loadingFilePath: StateFlow<String?> = _loadingFilePath.asStateFlow()
    private var openFileJob: kotlinx.coroutines.Job? = null

    // Navigation trigger event (prevents race conditions)
    sealed class NavigationEvent {
        data class NavigateToPreview(val fileState: FileContentState) : NavigationEvent()
        data class ShowError(val message: String) : NavigationEvent()
    }

    private val _navigationEvent = Channel<NavigationEvent>(Channel.BUFFERED)
    val navigationEvent = _navigationEvent.receiveAsFlow()

    // File operation events (e.g. notifications)
    private val _fileEvent = MutableStateFlow<String?>(null)
    val fileEvent = _fileEvent.asStateFlow()

    fun clearFileEvent() {
        _fileEvent.value = null
    }

    fun showNotification(message: String) {
        _fileEvent.value = message
    }

    fun resetFileState() {
        _currentFileState.value = FileContentState.Idle
    }

    private fun isBinaryFile(file: File): Boolean {
        if (!file.exists()) return false
        try {
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(1024)
                val bytesRead = fis.read(buffer)
                if (bytesRead <= 0) return false
                for (i in 0 until bytesRead) {
                    if (buffer[i] == 0.toByte()) {
                        return true
                    }
                }
            }
        } catch (e: Exception) {
            // default to text if unreadable/error
        }
        return false
    }

    private fun generateHexDump(file: File): Pair<List<String>, List<String>> {
        val hexLines = mutableListOf<String>()
        val asciiLines = mutableListOf<String>()
        val maxBytesToDump = 4096 // Limit dump size for high UI performance and quick display
        try {
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(16)
                var offset = 0
                while (offset < maxBytesToDump) {
                    val bytesRead = fis.read(buffer)
                    if (bytesRead <= 0) break
                    
                    val hexBuilder = StringBuilder()
                    val asciiBuilder = StringBuilder()
                    
                    // AddOffset address
                    hexBuilder.append(String.format("%08X: ", offset))
                    
                    for (i in 0 until 16) {
                        if (i < bytesRead) {
                            val b = buffer[i].toInt() and 0xFF
                            hexBuilder.append(String.format("%02X ", b))
                            val c = b.toChar()
                            if (c in ' '..'~') {
                                asciiBuilder.append(c)
                            } else {
                                asciiBuilder.append('.')
                            }
                        } else {
                            hexBuilder.append("   ")
                        }
                        if (i == 7) {
                            hexBuilder.append(" ")
                        }
                    }
                    hexLines.add(hexBuilder.toString())
                    asciiLines.add(asciiBuilder.toString())
                    offset += bytesRead
                }
            }
        } catch (e: Exception) {
            hexLines.add("Error generating hex dump")
            asciiLines.add("")
        }
        return Pair(hexLines, asciiLines)
    }

    fun openFile(fileEntity: RecentFileEntity, archivePassword: String = "") {
        openFileInternal(fileEntity, archivePassword, emitNavigation = !_fileManagerViewerOpen.value)
    }

    private fun openFileInternal(
        fileEntity: RecentFileEntity,
        archivePassword: String = "",
        emitNavigation: Boolean
    ) {
        openFileJob?.cancel()
        _isEditMode.value = false
        val loading = FileContentState.Loading(fileEntity)
        _currentFileState.value = loading
        _loadingFilePath.value = fileEntity.path

        // Emit from the caller before scheduling persistence/detection so opening the
        // destination never waits for recent-file database work.
        if (emitNavigation && !_fileManagerViewerOpen.value) {
            viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                _navigationEvent.send(NavigationEvent.NavigateToPreview(loading))
            }
        }

        openFileJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                // Update last opened timestamp in database and retrieve stable DB ID
                val existing = repository.getRecentFileByPath(fileEntity.path)
                val updatedEntity = if (existing != null) {
                    fileEntity.copy(id = existing.id, lastOpened = System.currentTimeMillis())
                } else {
                    fileEntity.copy(lastOpened = System.currentTimeMillis())
                }
                val savedId = repository.insertRecentFile(updatedEntity)
                val finalEntity = updatedEntity.copy(id = if (existing != null) existing.id else savedId.toInt())

                // Add this path to search index dynamically if missing
                indexFile(fileEntity.path)

                val prefs = getApplication<android.app.Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                val editor = prefs.edit().putString("last_previewed_file_path", fileEntity.path)
                if (_fileManagerViewerOpen.value) {
                    editor.putString(KEY_FILE_MANAGER_VIEWER_PATH, fileEntity.path)
                }
                editor.apply()

                val file = File(fileEntity.path)
                if (!file.exists()) {
                    _currentFileState.value = FileContentState.Error("File not found on disk. It might have been deleted.")
                    if (emitNavigation && !_fileManagerViewerOpen.value) {
                        _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                    }
                    return@launch
                }

                // Preserve MIME from a content:// import when available. DOCX extension/MIME
                // routing is handled by FormatDetector so damaged packages reach the DOCX
                // validator/recovery UI rather than being misclassified as editable text.
                val sourceMime = fileEntity.sourceUri?.let { source ->
                    runCatching {
                        getApplication<android.app.Application>().contentResolver.getType(android.net.Uri.parse(source))
                    }.getOrNull()
                }
                val detection = FormatDetector.detect(file, file.name, sourceMime)
                val nextState = buildContentState(file, finalEntity, detection, archivePassword, settingsState.value.defaultEncoding)
                _currentFileState.value = nextState
                if (_fileManagerViewerOpen.value &&
                    settingsState.value.defaultToEditOnOpen &&
                    nextState is FileContentState.TextSuccess &&
                    nextState.editable
                ) {
                    enterEditMode()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                _currentFileState.value = FileContentState.Error("This file is too large to open in memory on this device.")
                if (emitNavigation && !_fileManagerViewerOpen.value) {
                    _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                }
            } catch (e: Exception) {
                _currentFileState.value = FileContentState.Error("Failed to open file: ${e.message}")
                if (emitNavigation && !_fileManagerViewerOpen.value) {
                    _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                }
            } finally {
                if (_loadingFilePath.value == fileEntity.path) {
                    _loadingFilePath.value = null
                }
                if (emitNavigation &&
                    !_fileManagerViewerOpen.value &&
                    _currentFileState.value !is FileContentState.Idle &&
                    _currentFileState.value !is FileContentState.Loading
                ) {
                    _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                }
            }
        }
    }

    private fun buildContentState(
        file: File,
        entity: RecentFileEntity,
        detection: Detection,
        password: String,
        encoding: String
    ): FileContentState {
        val spec = detection.spec
        val ext = FormatRegistry.extensionOf(file.name).ifEmpty { entity.extension.lowercase() }
        return when (spec.kind) {
            FileKind.DOCX -> routeWordDocument(file, entity)
            FileKind.PPTX -> FileContentState.PptxSuccess(entity)
            FileKind.PDF -> FileContentState.PdfSuccess(entity)
            FileKind.DELIMITED -> {
                val table = fileManager.loadDelimited(file.absolutePath, ext, encoding)
                FileContentState.CsvSuccess(table.rows, entity, table.truncated, null, table)
            }
            FileKind.SPREADSHEET -> {
                val x = fileManager.loadExcel(file.absolutePath)
                val reason = if (x.sheetCount > 1) {
                    "Excel workbooks are view-only. Showing sheet \"${x.sheetName}\" (1 of ${x.sheetCount})."
                } else {
                    "Excel workbooks are view-only to protect formulas and formatting."
                }
                FileContentState.CsvSuccess(x.rows, entity, x.truncated, reason, null)
            }
            FileKind.ARCHIVE, FileKind.COMPRESSED_STREAM ->
                if (spec.support == Support.IDENTIFY) identifyOnly(file, entity, detection, "${spec.displayName} files can't be opened yet.")
                else openArchive(file, entity, password)
            FileKind.IMAGE -> FileContentState.ImageSuccess(entity)
            FileKind.SVG -> FileContentState.SvgSuccess(entity)
            FileKind.AUDIO -> FileContentState.MediaSuccess(entity, isAudio = true)
            FileKind.VIDEO -> FileContentState.MediaSuccess(entity, isAudio = false)
            FileKind.SQLITE -> FileContentState.SqliteSuccess(entity)
            FileKind.FONT ->
                if (spec.support == Support.FULL) FileContentState.FontSuccess(entity)
                else identifyOnly(file, entity, detection, "${spec.displayName} can't be previewed yet.")
            FileKind.MODEL_3D -> when (spec.id) {
                "stl" -> FileContentState.Model3dSuccess(MeshParser.parseStl(file), entity, "STL")
                "obj" -> FileContentState.Model3dSuccess(MeshParser.parseObj(file), entity, "OBJ")
                else -> identifyOnly(file, entity, detection, "${spec.displayName} models can't be viewed yet.")
            }
            FileKind.RTF -> {
                if (ext == "doc") {
                    routeWordDocument(file, entity)
                } else {
                    val raw = TextLoader.load(file, "ISO-8859-1", 20_000_000)
                    FileContentState.TextSuccess(
                        RtfExtractor.extract(raw.text), entity,
                        readOnlyReason = "Rich Text is shown as plain text (read-only)."
                    )
                }
            }
            FileKind.ODF -> {
                if (ext in com.example.core.format.PptxPreviewPolicy.ODF_PRESENTATION_EXTENSIONS) {
                    FileContentState.PptxSuccess(entity)
                } else {
                    FileContentState.TextSuccess(
                        OdfTextExtractor.extract(file), entity,
                        readOnlyReason = "Text extracted from an OpenDocument file (read-only)."
                    )
                }
            }
            FileKind.EPUB -> FileContentState.HtmlSuccess(EpubReader.toHtml(file), entity, entity.name)
            FileKind.LEGACY_OFFICE -> {
                when (ext) {
                    "xls" -> {
                        val parsed = runCatching { com.example.core.format.Biff8XlsParser.parse(file) }.getOrNull()
                        if (parsed != null && parsed.primarySheetRows.isNotEmpty()) {
                            val sheetLabel = parsed.sheetNames.firstOrNull()?.let { "Sheet: $it • " }.orEmpty()
                            FileContentState.CsvSuccess(
                                rows = parsed.primarySheetRows,
                                file = entity,
                                truncated = false,
                                readOnlyReason = "${sheetLabel}Legacy Excel (.xls) file is shown as read-only grid."
                            )
                        } else {
                            identifyOnly(file, entity, detection, "Legacy Excel (.xls) binary file could not be parsed.")
                        }
                    }
                    "doc" -> routeWordDocument(file, entity)
                    "ppt" -> FileContentState.PptxSuccess(entity)
                    else -> identifyOnly(
                        file, entity, detection,
                        "Legacy binary Office format. Convert it to .docx / .xlsx / .pptx to open it here."
                    )
                }
            }
            FileKind.BINARY -> identifyOnly(
                file, entity, detection,
                if (detection.mismatch) "The extension says one thing, but the content is binary data." else null
            )
            FileKind.TEXT, FileKind.MARKDOWN, FileKind.HTML -> loadTextState(file, entity, encoding)
        }
    }

    private fun routeWordDocument(file: File, entity: RecentFileEntity): FileContentState {
        val bytes = file.length()
        return when (val route = DocxPreviewPolicy.route(bytes)) {
            DocxPreviewPolicy.Route.FormattedPreview -> {
                DocxPreviewDiagnostics.log(
                    "file_route",
                    "route" to "formatted_preview",
                    "extension" to entity.extension.lowercase(),
                    "sizeBytes" to bytes
                )
                FileContentState.DocxSuccess(entity)
            }
            is DocxPreviewPolicy.Route.LimitExceeded -> {
                DocxPreviewDiagnostics.log(
                    "file_route",
                    "route" to "limit_exceeded",
                    "extension" to entity.extension.lowercase(),
                    "sizeBytes" to bytes,
                    "maxBytes" to route.maxBytes
                )
                FileContentState.DocxPreviewLimitExceeded(entity, route.maxBytes)
            }
        }
    }

    private fun loadTextState(file: File, entity: RecentFileEntity, encoding: String): FileContentState {
        return try {
            val r = TextLoader.load(file, encoding, TEXT_PREVIEW_MAX_CHARS)
            FileContentState.TextSuccess(r.text, entity, r.truncated, r.totalBytes, r.charset.name(), r.hadBom)
        } catch (e: TextLoadException) {
            FileContentState.Error(e.message ?: "Could not read file")
        }
    }

    private fun openArchive(file: File, entity: RecentFileEntity, password: String): FileContentState {
        if (password.isEmpty() && fileManager.isArchiveEncrypted(file.absolutePath)) {
            return FileContentState.ArchivePasswordRequired(entity)
        }
        return try {
            val root = fileManager.parseZipStructure(file.absolutePath, password.ifEmpty { null })
            FileContentState.ZipSuccess(root, entity, password)
        } catch (e: UnsupportedOperationException) {
            FileContentState.Error(e.message ?: "This archive type is not supported yet")
        }
    }



    private fun identifyOnly(file: File, entity: RecentFileEntity, detection: Detection, note: String?): FileContentState {
        val (hex, ascii) = generateHexDump(file)
        return FileContentState.BinarySuccess(hex, ascii, entity, detection.spec.displayName, note)
    }

    fun openZipEntry(parentZipEntity: RecentFileEntity, node: FileManager.ZipNode, password: String = "") {
        if (!node.isDirectory && com.example.core.archive.ArchiveActionHelper.isApkEntryName(node.name)) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    if (node.unsafe) {
                        _fileEvent.value = "This APK entry has an unsafe path and was not extracted."
                        return@launch
                    }
                    val context = getApplication<Application>()
                    val localFile = com.example.core.archive.ArchiveActionHelper.resolveApkStagingFile(
                        cacheDir = context.cacheDir,
                        archiveId = parentZipEntity.id,
                        entryPath = node.path,
                        entryName = node.name
                    )
                    val pwdParam = password.ifEmpty { null }
                    val extracted = fileManager.extractZipEntry(parentZipEntity.path, node.path, localFile, pwdParam)
                    if (extracted && localFile.exists()) {
                        _pendingApkInstallFile.value = localFile
                    } else {
                        _fileEvent.value = "Could not extract APK: ${node.name}"
                    }
                } catch (e: Exception) {
                    _fileEvent.value = "Failed to open APK entry: ${e.message}"
                }
            }
            return
        }

        _currentFileState.value = FileContentState.Loading(parentZipEntity)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val tempZipExtractsDir = File(context.cacheDir, "zip_extracts")
                if (!tempZipExtractsDir.exists()) {
                    tempZipExtractsDir.mkdirs()
                }
                
                if (node.unsafe) {
                    _currentFileState.value = FileContentState.Error("This entry has an unsafe path and was not extracted.")
                    if (!_fileManagerViewerOpen.value) {
                        _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                    }
                    return@launch
                }
                val uniqueSubName = "${parentZipEntity.id}_${PathGuard.cacheKey(node.path)}_${PathGuard.sanitizeFileName(node.name, "entry")}"
                val ext = node.name.substringAfterLast('.', "").lowercase()
                val localFile = File(tempZipExtractsDir, uniqueSubName)
                
                val pwdParam = if (password.isNotEmpty()) password else null
                val extracted = fileManager.extractZipEntry(parentZipEntity.path, node.path, localFile, pwdParam)
                if (extracted && localFile.exists()) {
                    val zipEntryEntity = RecentFileEntity(
                        path = localFile.absolutePath,
                        name = "${parentZipEntity.name} > ${node.name}",
                        size = localFile.length(),
                        extension = ext,
                        lastOpened = System.currentTimeMillis(),
                        isSample = false,
                        parentZipPath = parentZipEntity.path,
                        zipEntryPath = node.path
                    )
                    
                    val insertedId = repository.insertRecentFile(zipEntryEntity)
                    val savedEntity = zipEntryEntity.copy(id = insertedId.toInt())
                    
                    openFile(savedEntity)
                } else {
                    _currentFileState.value = FileContentState.Error("Could not extract entry: ${node.name}")
                    if (!_fileManagerViewerOpen.value) {
                        _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                    }
                }
            } catch (e: Exception) {
                _currentFileState.value = FileContentState.Error("Failed to open ZIP entry: ${e.message}")
                if (!_fileManagerViewerOpen.value) {
                    _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                }
            }
        }
    }

    fun extractSingleZipEntry(parentZipEntity: RecentFileEntity, node: FileManager.ZipNode, password: String = "") {
        if (node.isDirectory) return
        if (node.unsafe) {
            _fileEvent.value = "This entry has an unsafe path and cannot be extracted."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                )
                val destParent = com.example.core.archive.ArchiveActionHelper.resolveArchiveExtractParentDir(
                    archiveFile = File(parentZipEntity.path),
                    downloadsDir = downloadsDir,
                    appCacheDir = context.cacheDir,
                    appFilesDir = context.filesDir
                )
                val destFile = com.example.core.archive.ArchiveActionHelper.resolveSingleEntryDestinationFile(
                    entryName = node.name,
                    destinationParentDir = destParent
                )
                val extracted = fileManager.extractZipEntry(
                    zipFilePath = parentZipEntity.path,
                    entryPath = node.path,
                    destFile = destFile,
                    password = password.ifEmpty { null }
                )
                if (extracted && destFile.exists()) {
                    indexFile(destFile.absolutePath)
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        arrayOf(destFile.absolutePath),
                        null,
                        null
                    )
                    fileManagerSession.repository.invalidateDashboardCache()
                    fileManagerSession.mutationTick++
                    fileManagerSession.refreshTick++
                    _fileEvent.value = "Extracted ${destFile.name} to ${destParent.name}"
                } else {
                    _fileEvent.value = "Could not extract ${node.name}"
                }
            } catch (e: Exception) {
                _fileEvent.value = "Extraction failed: ${e.message}"
            }
        }
    }

    fun extractAllArchive(fileEntity: RecentFileEntity, password: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val archiveFile = File(fileEntity.path)
                if (!archiveFile.exists()) {
                    _fileEvent.value = "Archive not found on disk."
                    return@launch
                }
                if (!com.example.data.filemanager.ArchiveExtractor.isSupportedArchive(archiveFile)) {
                    _fileEvent.value = "Full extraction is not supported for this archive format."
                    return@launch
                }
                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS
                )
                val destParent = com.example.core.archive.ArchiveActionHelper.resolveArchiveExtractParentDir(
                    archiveFile = archiveFile,
                    downloadsDir = downloadsDir,
                    appCacheDir = context.cacheDir,
                    appFilesDir = context.filesDir
                )
                val destFolder = com.example.data.filemanager.ArchiveExtractor.resolveDestinationSubfolder(
                    archiveFile = archiveFile,
                    destinationParent = destParent
                )
                _archiveExtractProgress.value = ArchiveExtractProgressState(
                    archiveName = archiveFile.name
                )
                val result = com.example.data.filemanager.ArchiveExtractor.extractArchive(
                    archiveFile = archiveFile,
                    destinationFolder = destFolder,
                    password = password.ifEmpty { null },
                    onByteProgress = { bytesExtracted, totalEstimatedBytes, entriesDone, totalEntries, currentEntry ->
                        _archiveExtractProgress.value = ArchiveExtractProgressState(
                            archiveName = archiveFile.name,
                            processedEntries = entriesDone,
                            totalEntries = totalEntries,
                            bytesExtracted = bytesExtracted,
                            totalBytes = totalEstimatedBytes,
                            currentEntry = currentEntry
                        )
                    }
                )
                result.extractedFiles.forEach { extracted ->
                    indexFile(extracted.absolutePath)
                }
                if (result.extractedFiles.isNotEmpty()) {
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        result.extractedFiles.map { it.absolutePath }.toTypedArray(),
                        null,
                        null
                    )
                }
                fileManagerSession.repository.invalidateDashboardCache()
                fileManagerSession.mutationTick++
                fileManagerSession.refreshTick++
                _fileEvent.value = "Extracted ${result.entriesExtracted} file(s) to ${result.destinationFolder.name}"
            } catch (e: Exception) {
                _fileEvent.value = e.message ?: "Archive extraction failed"
            } finally {
                _archiveExtractProgress.value = null
            }
        }
    }

    fun extractAllArchiveToTree(fileEntity: RecentFileEntity, password: String = "", treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val stagingDir = File(context.cacheDir, "zip_extract_stage_${System.currentTimeMillis()}")
            try {
                val archiveFile = File(fileEntity.path)
                if (!archiveFile.exists()) {
                    _fileEvent.value = "Archive not found on disk."
                    return@launch
                }
                if (!com.example.data.filemanager.ArchiveExtractor.isSupportedArchive(archiveFile)) {
                    _fileEvent.value = "Full extraction is not supported for this archive format."
                    return@launch
                }
                val rootTree = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri)
                if (rootTree == null || !rootTree.canWrite()) {
                    _fileEvent.value = "Selected folder is not writable."
                    return@launch
                }

                _archiveExtractProgress.value = ArchiveExtractProgressState(
                    archiveName = archiveFile.name
                )
                stagingDir.mkdirs()
                val stagedSubfolder = File(
                    stagingDir,
                    com.example.data.filemanager.ArchiveExtractor.baseNameWithoutArchiveExtension(archiveFile.name)
                )
                val result = com.example.data.filemanager.ArchiveExtractor.extractArchive(
                    archiveFile = archiveFile,
                    destinationFolder = stagedSubfolder,
                    password = password.ifEmpty { null },
                    onByteProgress = { bytesExtracted, totalEstimatedBytes, entriesDone, totalEntries, currentEntry ->
                        _archiveExtractProgress.value = ArchiveExtractProgressState(
                            archiveName = archiveFile.name,
                            processedEntries = entriesDone,
                            totalEntries = totalEntries,
                            bytesExtracted = bytesExtracted,
                            totalBytes = totalEstimatedBytes,
                            currentEntry = currentEntry
                        )
                    }
                )

                val baseFolderName = com.example.data.filemanager.ArchiveExtractor.baseNameWithoutArchiveExtension(archiveFile.name)
                    .ifBlank { "extracted" }
                var candidateName = baseFolderName
                var suffix = 1
                while (rootTree.findFile(candidateName) != null) {
                    candidateName = "${baseFolderName}_$suffix"
                    suffix++
                }
                val targetSafRoot = rootTree.createDirectory(candidateName)
                    ?: throw java.io.IOException("Could not create destination folder in selected directory")

                val totalFiles = result.extractedFiles.size.coerceAtLeast(1)
                var copiedCount = 0
                fun copyDirectoryToSaf(localDir: File, safParent: androidx.documentfile.provider.DocumentFile) {
                    val children = localDir.listFiles().orEmpty()
                    for (child in children) {
                        if (child.isDirectory) {
                            val subSaf = safParent.findFile(child.name) ?: safParent.createDirectory(child.name)
                            if (subSaf != null) {
                                copyDirectoryToSaf(child, subSaf)
                            }
                        } else if (child.isFile) {
                            copiedCount++
                            _archiveExtractProgress.value = ArchiveExtractProgressState(
                                archiveName = archiveFile.name,
                                processedEntries = copiedCount,
                                totalEntries = totalFiles,
                                bytesExtracted = copiedCount.toLong(),
                                totalBytes = totalFiles.toLong(),
                                currentEntry = child.name
                            )
                            val mime = android.webkit.MimeTypeMap.getSingleton()
                                .getMimeTypeFromExtension(child.extension.lowercase())
                                ?: "application/octet-stream"
                            val targetDoc = safParent.createFile(mime, child.name)
                                ?: throw java.io.IOException("Failed creating ${child.name}")
                            context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                                child.inputStream().use { input ->
                                    input.copyTo(out, bufferSize = 64 * 1024)
                                }
                            } ?: throw java.io.IOException("Failed writing ${child.name}")
                        }
                    }
                }
                copyDirectoryToSaf(result.destinationFolder, targetSafRoot)

                fileManagerSession.repository.invalidateDashboardCache()
                fileManagerSession.mutationTick++
                fileManagerSession.refreshTick++
                _fileEvent.value = "Extracted ${result.entriesExtracted} file(s) to $candidateName"
            } catch (e: Exception) {
                _fileEvent.value = e.message ?: "Archive extraction failed"
            } finally {
                runCatching { stagingDir.deleteRecursively() }
                _archiveExtractProgress.value = null
            }
        }
    }

    fun openParentZip(parentPath: String) {
        _currentFileState.value = FileContentState.Loading()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val parentEntity = repository.getRecentFileByPath(parentPath)
                if (parentEntity != null) {
                    openFile(parentEntity)
                } else {
                    val file = File(parentPath)
                    if (file.exists()) {
                        val recentFile = RecentFileEntity(
                            path = file.absolutePath,
                            name = file.name,
                            size = file.length(),
                            extension = file.name.substringAfterLast('.', "").lowercase(),
                            lastOpened = System.currentTimeMillis(),
                            isSample = false
                        )
                        val id = repository.insertRecentFile(recentFile)
                        openFile(recentFile.copy(id = id.toInt()))
                    } else {
                        _currentFileState.value = FileContentState.Error("Parent ZIP file not found on disk.")
                        if (!_fileManagerViewerOpen.value) {
                            _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                        }
                    }
                }
            } catch (e: Exception) {
                _currentFileState.value = FileContentState.Error("Failed to reopen parent ZIP: ${e.message}")
                if (!_fileManagerViewerOpen.value) {
                    _navigationEvent.send(NavigationEvent.NavigateToPreview(_currentFileState.value))
                }
            }
        }
    }

    /** Writes an edited file back into its parent archive (if any) and reports failure instead of hiding it. */
    private suspend fun syncBackToArchive(fileEntity: RecentFileEntity, diskFile: File) {
        val parentPath = fileEntity.parentZipPath ?: return
        val entryPath = fileEntity.zipEntryPath ?: return
        val updated = fileManager.updateZipEntry(parentPath, entryPath, diskFile)
        if (!updated) {
            _fileEvent.value = "Saved, but the change could not be written back into the archive."
            return
        }
        try {
            val parentEntity = repository.getRecentFileByPath(parentPath)
            parentEntity?.let {
                repository.insertRecentFile(it.copy(size = File(parentPath).length(), lastOpened = System.currentTimeMillis()))
            }
        } catch (e: Exception) {
            // Metadata refresh only; the archive itself was updated.
        }
    }

    private fun isInAppImportedCopy(path: String): Boolean =
        PathGuard.isInside(File(getApplication<Application>().filesDir, "imported"), File(path))

    fun saveSpreadsheetFile(fileEntity: RecentFileEntity, newRows: List<List<String>>) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val current = _currentFileState.value as? FileContentState.CsvSuccess
                val table = current?.table
                if (current == null || current.file.path != fileEntity.path || !current.editable || table == null) {
                    _fileEvent.value = "This sheet is read-only, so nothing was saved."
                    return@launch
                }
                fileManager.saveDelimited(fileEntity.path, newRows, table)

                val diskFile = File(fileEntity.path)
                val updatedEntity = fileEntity.copy(size = diskFile.length(), lastOpened = System.currentTimeMillis())
                syncBackToArchive(fileEntity, diskFile)
                repository.insertRecentFile(updatedEntity)
                withContext(Dispatchers.Main) {
                    _currentFileState.value = FileContentState.CsvSuccess(newRows, updatedEntity, false, null, table)
                }

                val writeBackError = if (fileEntity.sourceUri != null) {
                    tryWriteBackToSourceUri(fileEntity, diskFile)
                } else null

                if (fileEntity.sourceUri != null) {
                    if (writeBackError == null) {
                        _fileEvent.value = "Saved and synced back to source file."
                    } else {
                        _fileEvent.value = "Saved to in-app copy ($writeBackError)."
                    }
                } else if (isInAppImportedCopy(fileEntity.path)) {
                    _fileEvent.value = "Saved to the in-app copy. The original file was not changed."
                } else if (settingsState.value.notificationSaveComplete) {
                    _fileEvent.value = "Saved successfully!"
                }
            } catch (e: Exception) {
                _fileEvent.value = "Error saving file: ${e.message}"
            }
        }
    }

    private fun tryWriteBackToSourceUri(fileEntity: RecentFileEntity, diskFile: File): String? {
        val rawUri = fileEntity.sourceUri ?: return null
        return try {
            val uri = android.net.Uri.parse(rawUri)
            val context = getApplication<Application>()
            context.contentResolver.openOutputStream(uri, "wt")?.use { outStream ->
                diskFile.inputStream().use { inStream -> inStream.copyTo(outStream) }
            } ?: return "could not open source provider for writing"
            null
        } catch (e: Exception) {
            "could not sync to source: ${e.message ?: "permission denied"}"
        }
    }

    fun saveTextFile(
        fileEntity: RecentFileEntity,
        newContent: String,
        exitEditOnSave: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val current = (_currentFileState.value as? FileContentState.TextSuccess)
                    ?.takeIf { it.file.path == fileEntity.path }
                if (current != null && !current.editable) {
                    _fileEvent.value = "This view is read-only (truncated or converted), so nothing was saved."
                    return@launch
                }

                val explicit = TextEncoding.resolve(settingsState.value.defaultEncoding)
                val charset = explicit
                    ?: current?.charsetName?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
                    ?: Charsets.UTF_8
                val writeBom = current?.hadBom == true
                val diskFile = File(fileEntity.path)
                val ext = FormatRegistry.extensionOf(fileEntity.name).ifEmpty { fileEntity.extension.lowercase() }

                if (EditCopyStorage.isNonDestructiveCopyExtension(ext)) {
                    val appContext = getApplication<Application>()
                    val externalRoot = runCatching { android.os.Environment.getExternalStorageDirectory() }.getOrNull()
                    val preferredRoots = listOfNotNull(
                        externalRoot,
                        appContext.getExternalFilesDir(null),
                        appContext.filesDir
                    ).distinctBy { it.absolutePath }

                    val linkPrefs = appContext.getSharedPreferences("edit_copy_links", android.content.Context.MODE_PRIVATE)
                    val linkKeys = EditCopyStorage.sourceLinkKeys(diskFile, fileEntity.sourceUri)
                    val linkedCopyPath = linkKeys.firstNotNullOfOrNull { key -> linkPrefs.getString(key, null) }

                    val target = EditCopyStorage.resolveSaveDestination(
                        sourceFile = diskFile,
                        extension = ext,
                        preferredRoots = preferredRoots,
                        linkedCopyPath = linkedCopyPath
                    )
                    fileManager.saveText(target.file.absolutePath, newContent, charset, writeBom)

                    if (!EditCopyStorage.isInsideManagedFolder(diskFile, preferredRoots)) {
                        val copyCanonical = runCatching { target.file.canonicalPath }.getOrElse { target.file.absolutePath }
                        linkPrefs.edit().apply {
                            linkKeys.forEach { key -> putString(key, copyCanonical) }
                            putString("copy_origin:$copyCanonical", fileEntity.path)
                        }.apply()
                    }

                    val existingTarget = repository.getRecentFileByPath(target.file.absolutePath)
                    val copyEntity = RecentFileEntity(
                        id = existingTarget?.id ?: 0,
                        path = target.file.absolutePath,
                        name = target.file.name,
                        size = target.file.length(),
                        extension = target.file.extension.lowercase().ifEmpty { ext },
                        lastOpened = System.currentTimeMillis(),
                        isSample = false,
                        sourceUri = null,
                        parentZipPath = null,
                        zipEntryPath = null
                    )
                    val savedId = repository.insertRecentFile(copyEntity)
                    val savedEntity = copyEntity.copy(id = existingTarget?.id ?: savedId.toInt())
                    indexFile(target.file.absolutePath)

                    appContext.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                        .edit()
                        .putString("last_previewed_file_path", target.file.absolutePath)
                        .apply()

                    val currentState = _currentFileState.value
                    if (currentState is FileContentState.TextSuccess && currentState.file.path == fileEntity.path) {
                        _currentFileState.value = FileContentState.TextSuccess(
                            content = newContent,
                            file = savedEntity,
                            truncated = false,
                            totalBytes = target.file.length(),
                            charsetName = charset.name(),
                            hadBom = writeBom
                        )
                        if (exitEditOnSave) _isEditMode.value = false
                    }

                    _fileEvent.value = if (target.createdNewCopy) {
                        "Saved edited copy in File Claw/${target.folderName}/${target.file.name}. Original file unchanged."
                    } else {
                        "Updated copy in File Claw/${target.folderName}."
                    }
                    return@launch
                }

                // Safety backup before overwriting non-copy-managed text files
                if (diskFile.exists() && diskFile.length() > 0) {
                    try {
                        val backupDir = diskFile.parentFile ?: getApplication<Application>().cacheDir
                        val backupFile = File(backupDir, ".${diskFile.name}.bak")
                        diskFile.copyTo(backupFile, overwrite = true)
                    } catch (_: Exception) {}
                }

                fileManager.saveText(fileEntity.path, newContent, charset, writeBom)

                val updatedEntity = fileEntity.copy(size = diskFile.length(), lastOpened = System.currentTimeMillis())

                syncBackToArchive(fileEntity, diskFile)
                repository.insertRecentFile(updatedEntity)
                indexFile(fileEntity.path)

                val currentState = _currentFileState.value
                if (currentState is FileContentState.TextSuccess && currentState.file.path == fileEntity.path) {
                    _currentFileState.value = FileContentState.TextSuccess(
                        newContent, updatedEntity, false, diskFile.length(), charset.name(), writeBom
                    )
                    if (exitEditOnSave) _isEditMode.value = false
                }

                val writeBackError = if (fileEntity.sourceUri != null) {
                    tryWriteBackToSourceUri(fileEntity, diskFile)
                } else null

                if (fileEntity.sourceUri != null) {
                    if (writeBackError == null) {
                        _fileEvent.value = "Saved and synced back to source file."
                    } else {
                        _fileEvent.value = "Saved to in-app copy ($writeBackError)."
                    }
                } else if (isInAppImportedCopy(fileEntity.path)) {
                    _fileEvent.value = "Saved to the in-app copy. The original file was not changed."
                } else if (settingsState.value.notificationSaveComplete) {
                    _fileEvent.value = "Saved successfully!"
                }
            } catch (e: Exception) {
                _fileEvent.value = "Error saving file: ${e.message}"
            }
        }
    }

    /**
     * Atomically saves a copy of modified content under a new file name without touching the original.
     * Inserts the new copy into the recent files repository so it instantly updates in the UI.
     */
    fun exportCopy(
        originalEntity: RecentFileEntity,
        newFileName: String,
        content: String,
        onComplete: (File?) -> Unit = {}
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val originalFile = File(originalEntity.path)
                val parentDir = originalFile.parentFile?.takeIf { it.exists() && it.canWrite() }
                    ?: getApplication<Application>().getExternalFilesDir(null)
                    ?: getApplication<Application>().filesDir

                val trimmedName = newFileName.trim()
                val targetName = if (trimmedName.contains(".")) {
                    trimmedName
                } else {
                    "$trimmedName.${originalEntity.extension}"
                }

                val targetFile = File(parentDir, targetName)
                val bytes = content.toByteArray(Charsets.UTF_8)

                // Atomic crash-safe write
                AtomicFileWriter.writeBytes(targetFile, bytes)

                val newEntity = RecentFileEntity(
                    path = targetFile.absolutePath,
                    name = targetFile.name,
                    size = targetFile.length(),
                    extension = targetFile.extension.lowercase(),
                    lastOpened = System.currentTimeMillis(),
                    id = 0
                )

                repository.insertRecentFile(newEntity)
                indexFile(targetFile.absolutePath)

                withContext(Dispatchers.Main) {
                    _fileEvent.value = "Exported copy: ${targetFile.name}"
                    onComplete(targetFile)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _fileEvent.value = "Error exporting copy: ${e.message}"
                    onComplete(null)
                }
            }
        }
    }

    fun deleteRecentFile(fileEntity: RecentFileEntity) {
        val targetCanonical = runCatching { File(fileEntity.path).canonicalPath }.getOrElse { fileEntity.path }
        val activeFile = _currentFileState.value.fileOrNull
        val activeCanonical = activeFile?.let { active ->
            runCatching { File(active.path).canonicalPath }.getOrElse { active.path }
        }
        val matchesActive = activeFile != null && (
            (fileEntity.id > 0 && activeFile.id == fileEntity.id) ||
                activeFile.path == fileEntity.path ||
                activeCanonical == targetCanonical ||
                (!fileEntity.sourceUri.isNullOrBlank() && activeFile.sourceUri == fileEntity.sourceUri)
            )
        if (matchesActive) {
            openFileJob?.cancel()
            _isEditMode.value = false
            _loadingFilePath.value = null
            _currentFileState.value = FileContentState.Idle
        }

        val appPrefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val lastPath = appPrefs.getString("last_previewed_file_path", null)
        if (lastPath != null) {
            val lastCanonical = runCatching { File(lastPath).canonicalPath }.getOrElse { lastPath }
            if (lastPath == fileEntity.path || lastCanonical == targetCanonical) {
                appPrefs.edit().remove("last_previewed_file_path").apply()
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (fileEntity.id > 0) {
                repository.removeRecentFileById(fileEntity.id)
            }
            repository.removeRecentFileByPath(fileEntity.path)
            if (targetCanonical != fileEntity.path) {
                repository.removeRecentFileByPath(targetCanonical)
            }
            // Remove duplicate/alias entries stored via symlink paths (/sdcard vs /storage/emulated/0) or same sourceUri
            val aliasRows = repository.getAllRecentFilesDirect().filter { row ->
                val rowCanonical = runCatching { File(row.path).canonicalPath }.getOrElse { row.path }
                (fileEntity.id > 0 && row.id == fileEntity.id) ||
                    row.path == fileEntity.path ||
                    rowCanonical == targetCanonical ||
                    (!fileEntity.sourceUri.isNullOrBlank() && row.sourceUri == fileEntity.sourceUri)
            }
            aliasRows.forEach { row ->
                repository.removeRecentFileById(row.id)
                repository.removeRecentFileByPath(row.path)
            }
            _fileEvent.value = "Removed from history"
        }
    }

    fun deleteBatchFiles(
        files: List<File>,
        onResult: ((BatchFileOperations.BatchOperationResult) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = BatchFileOperations.deleteFiles(files)
            for (file in result.affectedFiles) {
                repository.removeRecentFileByPath(file.absolutePath)
                storageSearchIndex.remove(file.absolutePath)
            }
            val current = _currentFileState.value.fileOrNull
            if (current != null && result.affectedFiles.any { it.absolutePath == current.path }) {
                _currentFileState.value = FileContentState.Idle
            }
            if (result.isAllSuccessful) {
                _fileEvent.value = "Deleted ${result.successfulCount} item(s)"
            } else if (result.isPartialFailure) {
                _fileEvent.value = "Deleted ${result.successfulCount} item(s), ${result.failedCount} failed"
            } else if (result.failedCount > 0) {
                _fileEvent.value = "Delete failed: ${result.errors.firstOrNull() ?: "Unknown error"}"
            }
            withContext(Dispatchers.Main) {
                onResult?.invoke(result)
            }
        }
    }

    fun copyBatchFiles(
        files: List<File>,
        destinationDir: File,
        overwrite: Boolean = false,
        onResult: ((BatchFileOperations.BatchOperationResult) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = BatchFileOperations.copyFiles(files, destinationDir, overwrite)
            for (file in result.affectedFiles) {
                indexFile(file.absolutePath)
            }
            if (result.isAllSuccessful) {
                _fileEvent.value = "Copied ${result.successfulCount} item(s) to ${destinationDir.name}"
            } else if (result.isPartialFailure) {
                _fileEvent.value = "Copied ${result.successfulCount} item(s), ${result.failedCount} failed"
            } else if (result.failedCount > 0) {
                _fileEvent.value = "Copy failed: ${result.errors.firstOrNull() ?: "Unknown error"}"
            }
            withContext(Dispatchers.Main) {
                onResult?.invoke(result)
            }
        }
    }

    fun moveBatchFiles(
        files: List<File>,
        destinationDir: File,
        overwrite: Boolean = false,
        onResult: ((BatchFileOperations.BatchOperationResult) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = BatchFileOperations.moveFiles(files, destinationDir, overwrite)
            for (file in files) {
                repository.removeRecentFileByPath(file.absolutePath)
                storageSearchIndex.remove(file.absolutePath)
            }
            for (destFile in result.affectedFiles) {
                indexFile(destFile.absolutePath)
            }
            if (result.isAllSuccessful) {
                _fileEvent.value = "Moved ${result.successfulCount} item(s) to ${destinationDir.name}"
            } else if (result.isPartialFailure) {
                _fileEvent.value = "Moved ${result.successfulCount} item(s), ${result.failedCount} failed"
            } else if (result.failedCount > 0) {
                _fileEvent.value = "Move failed: ${result.errors.firstOrNull() ?: "Unknown error"}"
            }
            withContext(Dispatchers.Main) {
                onResult?.invoke(result)
            }
        }
    }

    fun deleteRecentFilesBatch(entities: List<RecentFileEntity>, deleteFromDisk: Boolean = false) {
        val targetCanonicals = entities.map { entity ->
            runCatching { File(entity.path).canonicalPath }.getOrElse { entity.path }
        }.toSet()
        val targetPaths = entities.map { it.path }.toSet()
        val targetIds = entities.mapNotNull { it.id.takeIf { id -> id > 0 } }.toSet()

        val activeFile = _currentFileState.value.fileOrNull
        val activeCanonical = activeFile?.let { active ->
            runCatching { File(active.path).canonicalPath }.getOrElse { active.path }
        }
        if (activeFile != null && (
                (activeFile.id > 0 && activeFile.id in targetIds) ||
                    activeFile.path in targetPaths ||
                    activeCanonical in targetCanonicals
                )
        ) {
            openFileJob?.cancel()
            _isEditMode.value = false
            _loadingFilePath.value = null
            _currentFileState.value = FileContentState.Idle
        }

        val appPrefs = getApplication<Application>().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        val lastPath = appPrefs.getString("last_previewed_file_path", null)
        if (lastPath != null) {
            val lastCanonical = runCatching { File(lastPath).canonicalPath }.getOrElse { lastPath }
            if (lastPath in targetPaths || lastCanonical in targetCanonicals) {
                appPrefs.edit().remove("last_previewed_file_path").apply()
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            for (entity in entities) {
                if (entity.id > 0) repository.removeRecentFileById(entity.id)
                repository.removeRecentFileByPath(entity.path)
                if (deleteFromDisk) {
                    val f = File(entity.path)
                    if (f.exists()) f.delete()
                    storageSearchIndex.remove(entity.path)
                }
            }
            val aliasRows = repository.getAllRecentFilesDirect().filter { row ->
                val rowCanonical = runCatching { File(row.path).canonicalPath }.getOrElse { row.path }
                row.path in targetPaths || rowCanonical in targetCanonicals || row.id in targetIds
            }
            aliasRows.forEach { row ->
                repository.removeRecentFileById(row.id)
                repository.removeRecentFileByPath(row.path)
            }
            _fileEvent.value = if (deleteFromDisk) {
                "Deleted ${entities.size} file(s) from device"
            } else {
                "Removed ${entities.size} file(s) from history"
            }
        }
    }

    fun clearRecentFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearHistory()
            _currentFileState.value = FileContentState.Idle
        }
    }

    fun closeCurrentFile() {
        _isEditMode.value = false
        _currentFileState.value = FileContentState.Idle
    }

    fun clearEditorCache() {
        // Since we write content directly to disk and do not keep complex draft caches other than database states,
        // clearing editor cache can reset the open state.
        _currentFileState.value = FileContentState.Idle
        // Comment out closing/clearing event to prevent Toast popup based on user request
        // _fileEvent.value = "Editor cache cleared"
    }

    fun updateSettings(newSettings: SettingEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateSettings(newSettings)
        }
    }

    fun importFileFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val context = getApplication<Application>()
                val contentResolver = context.contentResolver
                var fileName = "imported_file_${System.currentTimeMillis()}"
                var fileSize = 0L

                val cursor = contentResolver.query(uri, null, null, null, null)
                cursor?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIndex = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIndex != -1) fileName = c.getString(nameIndex)
                        if (sizeIndex != -1) fileSize = c.getLong(sizeIndex)
                    }
                }

                // Untrusted display name: reduce to one safe path segment.
                val safeName = PathGuard.sanitizeFileName(fileName, "imported_file_${System.currentTimeMillis()}")

                val importedDir = File(context.filesDir, "imported")
                if (!importedDir.exists()) {
                    importedDir.mkdirs()
                }

                // Same name and size as an earlier import: reuse it (keeps local edits, skips a big copy).
                var destFile = File(importedDir, safeName)
                val reuse = destFile.isFile && fileSize > 0 && destFile.length() == fileSize
                if (destFile.exists() && !reuse) destFile = PathGuard.uniqueFile(importedDir, safeName)
                if (!reuse) {
                    try {
                        contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(destFile).use { output -> input.copyTo(output) }
                        } ?: throw java.io.IOException("Could not open the selected file")
                    } catch (e: Exception) {
                        destFile.delete()
                        throw e
                    }
                }
                val sanitizedFileName = destFile.name

                if (fileSize == 0L) {
                    fileSize = destFile.length()
                }

                val extension = sanitizedFileName.substringAfterLast('.', "").lowercase()

                val existing = repository.getRecentFileByPath(destFile.absolutePath)
                val recent = RecentFileEntity(
                    id = existing?.id ?: 0,
                    path = destFile.absolutePath,
                    name = sanitizedFileName,
                    size = fileSize,
                    extension = extension,
                    lastOpened = System.currentTimeMillis(),
                    sourceUri = uri.toString()
                )

                val id = repository.insertRecentFile(recent)
                val finalRecent = recent.copy(id = if (existing != null) existing.id else id.toInt())
                
                // Index the newly imported file path
                indexFile(destFile.absolutePath)
                
                // Automatically trigger opening the imported file!
                openFile(finalRecent)
                // Comment out imported popup/toast based on user request
                // _fileEvent.value = "Imported: $sanitizedFileName"
            } catch (e: Exception) {
                _fileEvent.value = "Import failed: ${e.message}"
            }
        }
    }

    // Direct local device search states & methods
    private val _deviceSearchResults = MutableStateFlow<List<File>>(emptyList())
    val deviceSearchResults: StateFlow<List<File>> = _deviceSearchResults.asStateFlow()

    /** True when the query has more matches than the displayed cap ("showing first N"). */
    private val _deviceSearchTruncated = MutableStateFlow(false)
    val deviceSearchTruncated: StateFlow<Boolean> = _deviceSearchTruncated.asStateFlow()

    private val _isSearchingDevice = MutableStateFlow(false)
    val isSearchingDevice: StateFlow<Boolean> = _isSearchingDevice.asStateFlow()

    fun triggerStorageIndexRefresh() {
        ensureStorageIndexBuiltOnce()
    }

    private var searchJob: kotlinx.coroutines.Job? = null

    fun searchLocalFiles(query: String) {
        searchJob?.cancel()
        if (query.trim().isEmpty()) {
            _deviceSearchResults.value = emptyList()
            _deviceSearchTruncated.value = false
            _isSearchingDevice.value = false
            return
        }

        searchJob = viewModelScope.launch(Dispatchers.Default) {
            kotlinx.coroutines.delay(200L) // 200ms debounce without rebuilding storage index
            _isSearchingDevice.value = true
            try {
                val pattern = query.trim()
                if (!storageSearchIndex.hasCompletedInitialBuild && storageSearchIndex.isEmpty()) {
                    withContext(Dispatchers.IO) {
                        scanAndPopulateStorageIndex()
                    }
                }

                val (resultsList, isTruncated) = storageSearchIndex.search(
                    query = pattern,
                    limit = 150,
                    filterExists = true
                )
                _deviceSearchResults.value = resultsList
                _deviceSearchTruncated.value = isTruncated
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isSearchingDevice.value = false
            }
        }
    }

    fun importAndOpenFile(file: File) {
        _currentFileState.value = FileContentState.Loading(
            RecentFileEntity(
                path = file.absolutePath,
                name = file.name,
                size = file.length(),
                extension = file.extension.lowercase(),
                lastOpened = System.currentTimeMillis()
            )
        )
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val extension = file.name.substringAfterLast('.', "").lowercase()
                val existing = repository.getRecentFileByPath(file.absolutePath)
                val recentFile = RecentFileEntity(
                    id = existing?.id ?: 0,
                    path = file.absolutePath,
                    name = file.name,
                    size = file.length(),
                    extension = extension,
                    lastOpened = System.currentTimeMillis(),
                    isSample = false
                )
                val id = repository.insertRecentFile(recentFile)
                
                // Index this file dynamically
                indexFile(file.absolutePath)

                val savedEntity = recentFile.copy(id = if (existing != null) existing.id else id.toInt())
                openFile(savedEntity)
            } catch (e: Exception) {
                _currentFileState.value = FileContentState.Error("Failed to open local file: ${e.message}")
            }
        }
    }

    override fun onCleared() {
        fileManagerSession.close()
        super.onCleared()
    }

    private companion object {
        /** Preview window for text. Beyond this the view is flagged truncated and made read-only. */
        const val TEXT_PREVIEW_MAX_CHARS = 250_000

        /** Search index limits (the old values, depth 3 and 5,000 files, hid most of a real device). */
        const val INDEX_MAX_DEPTH = 8
        const val INDEX_MAX_FILES = 60_000



        const val KEY_FILE_MANAGER_MAXIMIZED = "file_manager_maximized"
        const val KEY_FILE_MANAGER_ROUTE_STACK = "file_manager_route_stack_v1"
        const val KEY_FILE_MANAGER_VIEWER_OPEN = "file_manager_viewer_open_v1"
        const val KEY_FILE_MANAGER_VIEWER_PATH = "file_manager_viewer_path_v1"
        const val KEY_HOME_DRAWER_TAB = "home_drawer_tab_v1"
        const val KEY_HOME_DRAWER_OPEN = "home_drawer_open_v1"
        const val KEY_LAST_APP_ROUTE = "last_app_route_v1"
    }
}
