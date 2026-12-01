package es.altamirano.foto.ui

import android.app.Application
import android.os.Environment
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import es.altamirano.foto.data.Category
import es.altamirano.foto.data.Config
import es.altamirano.foto.data.ConfigStore
import es.altamirano.foto.data.Entry
import es.altamirano.foto.data.FileScanner
import es.altamirano.foto.data.Library
import es.altamirano.foto.data.MediaItem
import es.altamirano.foto.data.MediaRepository
import es.altamirano.foto.data.Settings
import es.altamirano.foto.data.Trash
import es.altamirano.foto.data.TrashedItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface Screen {
    data class Folders(val category: Category) : Screen
    data class Folder(val key: String) : Screen
    data class Viewer(val key: String, val index: Int) : Screen
    data object Settings : Screen
    data object Trash : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = MediaRepository(app)
    private val files = FileScanner(app)
    private val store = ConfigStore(app.filesDir)
    private val trash = Trash(java.io.File(app.filesDir, "papelera.json")) { files.roots() }
    private val _trashed = MutableStateFlow<List<TrashedItem>>(emptyList())
    /** Lo que hay en la papelera, lo último borrado primero. */
    val trashed: StateFlow<List<TrashedItem>> = _trashed

    /** Lo que da MediaStore y lo que encuentra el recorrido del almacenamiento (sin repetir). */
    private var storeItems: List<MediaItem>? = null
    private var fileItems: List<MediaItem> = emptyList()
    private var lastWalk = 0L
    private var walkJob: Job? = null
    var walking by mutableStateOf(false)
        private set
    private val media = MutableStateFlow<List<MediaItem>?>(null)
    private val _config = MutableStateFlow(store.load())
    val config: StateFlow<Config> = _config

    val library: StateFlow<Library?> = combine(media, _config) { m, c -> m?.let { Library.build(it, c) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val stack = mutableStateListOf<Screen>(Screen.Folders(Category.NORMAL))
    /** Posición a la que volver en la cuadrícula al salir del visor. */
    var lastViewed by mutableStateOf<Pair<String, Int>?>(null)
    /** Tamaño de las miniaturas de la cuadrícula (el visor las usa de marcador mientras carga). */
    var mediaThumbPx = THUMB_PX

    var hasPermission by mutableStateOf(Environment.isExternalStorageManager())
        private set

    // Bloqueo
    var appUnlocked by mutableStateOf(!_config.value.settings.lockApp)
    var hiddenUnlocked by mutableStateOf(false)
    private var backgroundAt = 0L

    private var scanJob: Job? = null

    private val gridStates = HashMap<String, LazyGridState>()
    /** El desplazamiento de cada cuadrícula se conserva al entrar y salir. */
    fun gridState(key: String) = gridStates.getOrPut(key) { LazyGridState() }

    init {
        if (hasPermission) startScanning()
    }

    fun checkPermission() {
        val had = hasPermission
        hasPermission = Environment.isExternalStorageManager()
        if (hasPermission && !had) startScanning()
    }

    @OptIn(FlowPreview::class)
    private fun startScanning() {
        if (scanJob != null) return
        viewModelScope.launch {
            // Lo que lleva más de 30 días en la papelera se borra de verdad al abrir la app.
            _trashed.value = withContext(Dispatchers.IO) { runCatching { trash.purgeExpired(); trash.list() }.getOrDefault(emptyList()) }
        }
        scanJob = viewModelScope.launch {
            rescanStore()
            walkFiles()
            repo.changes().debounce(800).collect { rescanStore() }
        }
    }

    /** MediaStore es rápido: se vuelve a leer con cada cambio. El recorrido de archivos, sólo a ratos. */
    private suspend fun rescanStore() {
        storeItems = withContext(Dispatchers.IO) { repo.scan() }
        publish()
    }

    private suspend fun publish() {
        val store = storeItems ?: return
        val extra = fileItems
        media.value = if (extra.isEmpty()) store else withContext(Dispatchers.Default) {
            val known = store.mapTo(HashSet(store.size * 2)) { it.path }
            store + extra.filter { it.path !in known }
        }
    }

    fun rescan(walk: Boolean = true) = viewModelScope.launch {
        rescanStore()
        if (walk) walkFiles()
    }

    private fun walkFiles() {
        val s = config.value.settings
        if (!s.scanFiles) { if (fileItems.isNotEmpty()) { fileItems = emptyList(); viewModelScope.launch { publish() } }; return }
        if (walkJob?.isActive == true) return
        walkJob = viewModelScope.launch {
            walking = true
            val known = storeItems.orEmpty().mapTo(HashSet()) { it.path }
            val skip = config.value.categories.filter { it.value == Category.IGNORED && !it.key.startsWith(Entry.GROUP_PREFIX) }.keys
            fileItems = withContext(Dispatchers.IO) { runCatching { files.scan(known, skip, s.dotFolders) }.getOrDefault(fileItems) }
            lastWalk = System.currentTimeMillis()
            walking = false
            publish()
        }
    }

    // ---- navegación
    val current get() = stack.last()
    fun push(s: Screen) { stack += s }
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        val s = stack.removeAt(stack.lastIndex)
        if (s is Screen.Folders && s.category == Category.HIDDEN) hiddenUnlocked = hiddenUnlocked && !config.value.settings.lockHidden
        return true
    }

    // ---- configuración
    private fun edit(f: (Config) -> Config) {
        _config.update(f)
        val c = _config.value
        viewModelScope.launch(Dispatchers.IO) { store.save(c) }
    }

    fun setSettings(f: (Settings) -> Settings) {
        val before = config.value.settings
        edit { it.copy(settings = f(it.settings)) }
        val after = config.value.settings
        if (before.scanFiles != after.scanFiles || before.dotFolders != after.dotFolders) walkFiles()
    }
    fun move(keys: Collection<String>, to: Category) = edit { it.move(keys, to) }
    fun reorder(c: Category, keys: List<String>) = edit { it.withOrder(c, keys) }
    fun merge(keys: List<String>, name: String) = edit { it.merge(keys, name, UUID.randomUUID().toString().take(8)) }
    fun split(key: String) = edit { it.split(key) }
    fun rename(key: String, name: String) = edit { it.rename(key, name) }
    fun setCover(key: String, path: String?) = edit { it.withCover(key, path) }

    // ---- borrar
    fun deleteItems(items: Collection<MediaItem>, done: (Int) -> Unit = {}) = viewModelScope.launch {
        val bin = trashOrNull()
        val ids = withContext(Dispatchers.IO) { repo.delete(items, bin) }
        forgetItems(ids)
        refreshTrash()
        done(ids.size)
    }

    fun deleteEntries(entries: Collection<Entry>, done: (Int) -> Unit = {}) = viewModelScope.launch {
        val bin = trashOrNull()
        val n = withContext(Dispatchers.IO) {
            repo.deleteFolders(entries.flatMap { it.folders }, entries.flatMap { it.items }, bin)
        }
        refreshTrash()
        forgetItems(entries.flatMap { it.items }.map { it.id }.toSet())
        edit { c -> c.forget(entries.filter { it.isGroup }.map { it.key }) }
        done(n)
    }

    // ---- mover
    /**
     * Mueve los archivos a la carpeta [dir]. Se colocan ya en su sitio nuevo en memoria (para que
     * no desaparezcan mientras el sistema se entera) y después se vuelve a leer todo.
     */
    fun moveItems(items: Collection<MediaItem>, dir: String, done: (moved: Int, failed: Int) -> Unit = { _, _ -> }) = viewModelScope.launch {
        val moved = withContext(Dispatchers.IO) { repo.move(items, java.io.File(dir)) }
        fun relocate(l: List<MediaItem>) = l.map { m ->
            val to = moved[m.id] ?: return@map m
            m.copy(path = to, name = to.substringAfterLast('/'), folder = to.substringBeforeLast('/'),
                id = if (m.indexed) m.id else FileScanner.idFor(to))
        }
        storeItems = storeItems?.let(::relocate)
        fileItems = relocate(fileItems)
        media.update { it?.let(::relocate) }
        done(moved.size, items.size - moved.size)
        if (moved.isNotEmpty()) { rescanStore(); lastWalk = 0; walkFiles() }
    }

    /** Raíz del almacenamiento interno, donde se crean las carpetas nuevas (`Pictures/<nombre>`). */
    val picturesDir: String get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).path

    // ---- papelera
    /** ¿Lo que se borra va a la papelera? (Ajustes). */
    val usesTrash get() = config.value.settings.useTrash
    private fun trashOrNull() = trash.takeIf { usesTrash }

    private suspend fun refreshTrash() {
        _trashed.value = withContext(Dispatchers.IO) { runCatching { trash.list() }.getOrDefault(_trashed.value) }
    }

    fun restoreTrashed(items: Collection<TrashedItem>, done: (Int) -> Unit = {}) = viewModelScope.launch {
        val paths = withContext(Dispatchers.IO) { items.mapNotNull { trash.restore(it) }.also { repo.announce(it) } }
        refreshTrash()
        done(paths.size)
        if (paths.isNotEmpty()) { rescanStore(); walkFiles() }
    }

    fun purgeTrashed(items: Collection<TrashedItem>, done: (Int) -> Unit = {}) = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) { trash.purge(items) }
        refreshTrash()
        done(n)
    }

    private fun forgetItems(ids: Set<Long>) {
        storeItems = storeItems?.filterNot { it.id in ids }
        fileItems = fileItems.filterNot { it.id in ids }
        media.update { m -> m?.filterNot { it.id in ids } }
    }

    // ---- ciclo de vida para el bloqueo
    fun onBackground() { backgroundAt = System.currentTimeMillis() }
    fun onForeground() {
        val s = config.value.settings
        val away = System.currentTimeMillis() - backgroundAt
        if (backgroundAt > 0 && away > LOCK_GRACE_MS) {
            if (s.lockApp) appUnlocked = false
            if (s.lockHidden) {
                hiddenUnlocked = false
                // Si estaba dentro de lo oculto, se vuelve a la lista normal.
                val i = stack.indexOfFirst { it is Screen.Folders && it.category == Category.HIDDEN }
                if (i >= 0) while (stack.size > i) stack.removeAt(stack.lastIndex)
            }
        }
        backgroundAt = 0
        // Al volver a la app, si hace rato del último recorrido, se repite (lo nuevo de otras apps).
        if (hasPermission && lastWalk > 0 && System.currentTimeMillis() - lastWalk > WALK_EVERY_MS) walkFiles()
    }

    companion object { const val LOCK_GRACE_MS = 15_000L
        const val WALK_EVERY_MS = 120_000L }
}
