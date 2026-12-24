package dev.gakomi.extractor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.gakomi.extractor.data.*
import dev.gakomi.extractor.export.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class TaskStatus(val name: String, val item: Int, val count: Int, val progress: Progress)
data class Share(val uri: Uri, val mime: String)
data class Notice(val title: String, val body: String)

data class UiState(
    val apps: List<InstalledApp> = emptyList(),
    val loading: Boolean = true,
    val query: String = "",
    val system: Boolean = false,
    val selection: Set<String> = emptySet(),
    val detail: InstalledApp? = null,
    val task: TaskStatus? = null,
    val notice: Notice? = null,
    val share: Share? = null
)

class ExtractorViewModel(application: Application, private val saved: SavedStateHandle) :
    AndroidViewModel(application) {
    private val repository = AppRepository(application.packageManager)
    private val storage = Storage(application)
    private val extractor = Extractor()
    private val mutable = MutableStateFlow(UiState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var pending = emptyList<InstalledApp>()

    init {
        if (saved.get<Boolean>("working") == true) {
            report("Export interrupted", "Check the destination for incomplete files before retrying.")
            saved["working"] = false
        }
        refresh()
    }

    fun refresh() {
        mutable.update { it.copy(loading = true, selection = emptySet()) }
        viewModelScope.launch {
            try {
                val apps = withContext(Dispatchers.IO) { repository.scan() }
                mutable.update { it.copy(apps = apps, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(loading = false) }
                report("Cannot list apps", e.explain())
            }
        }
    }

    fun search(query: String) = mutable.update { it.copy(query = query) }
    fun toggleSystem() = mutable.update { it.copy(system = !it.system, selection = emptySet()) }
    fun detail(app: InstalledApp?) = mutable.update { it.copy(detail = app) }
    fun select(id: String) = mutable.update {
        it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id)
    }
    fun clear() = mutable.update { it.copy(selection = emptySet()) }
    fun dismiss() = mutable.update { it.copy(notice = null, share = null) }
    fun report(title: String, body: String) = mutable.update { it.copy(notice = Notice(title, body)) }
    fun prepare(app: InstalledApp?) {
        val current = state.value
        pending = if (app != null) listOf(app) else current.apps.filter { it.id in current.selection }
        detail(null)
    }
    fun picked(uri: Uri?, folder: Boolean) {
        val apps = pending
        pending = emptyList()
        if (uri == null) return
        if (apps.isEmpty()) {
            report("Selection expired", "Android restarted the app. Remove any empty document and select the apps again.")
            return
        }
        export(apps, uri, folder)
    }
    fun share(app: InstalledApp) {
        detail(null)
        export(listOf(app), null, false)
    }
    fun cancel() = job?.cancel()

    private fun export(apps: List<InstalledApp>, uri: Uri?, folder: Boolean) {
        if (job?.isActive == true) return
        saved["working"] = true
        var completed = 0
        job = viewModelScope.launch {
            try {
                val results = withContext(Dispatchers.IO) {
                    runBatch(apps) { index, app ->
                        val context = currentCoroutineContext()
                        fun update(progress: Progress) {
                            context.ensureActive()
                            mutable.update { it.copy(task = TaskStatus(app.name, index + 1, apps.size, progress)) }
                        }
                        update(Progress("Preparing", 0f))
                        val current = repository.current(app.id)
                        check(current.updated == app.updated && current.code == app.code &&
                            current.components == app.components) { "App changed. Refresh and retry." }
                        val output = uri ?: storage.share(app)
                        val target = if (folder) storage.inFolder(output, app) else storage.document(output)
                        extractor.extract(current, target, ::update)
                        completed++
                        if (uri == null) mutable.update { it.copy(share = Share(output, app.mime)) }
                    }
                }
                val failures = results.filter { it.error != null }
                if (folder) {
                    clear()
                    report("Batch complete", "$completed of ${apps.size} exported and verified.\n" +
                        failures.joinToString("\n") { "${it.app.name}: ${it.error!!.explain()}" })
                } else if (failures.isNotEmpty()) {
                    report("Export failed", failures.first().error!!.explain() +
                        if (uri != null) "\nCheck the destination for an empty document." else "")
                } else if (uri != null) {
                    report("Export verified", "${apps.first().name} saved successfully. SHA-256 matches.")
                }
            } catch (e: CancellationException) {
                report("Export cancelled", "$completed verified. Check the destination for unfinished files.")
                throw e
            } finally {
                mutable.update { it.copy(task = null) }
                saved["working"] = false
            }
        }
    }
}
