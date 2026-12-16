package app.local1st.files.core.search

import app.local1st.files.core.fs.AppsFileSystem
import app.local1st.files.core.fs.EntryKind
import app.local1st.files.core.fs.XEntry
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Installed and system app category containers, as the App Manager lists them. */
private val appCategories = listOf(
    XEntry(id = AppsFileSystem.CAT_USER, name = "Installed", isDir = true, kind = EntryKind.APPS_ROOT),
    XEntry(id = AppsFileSystem.CAT_SYSTEM, name = "System", isDir = true, kind = EntryKind.APPS_ROOT),
)

internal fun appMatchesQuery(app: XEntry, query: String): Boolean {
    val q = query.trim()
    return q.isEmpty() ||
        app.name.contains(q, ignoreCase = true) ||
        app.path.contains(q, ignoreCase = true)
}

/**
 * Lists installed + system apps through [AppsFileSystem], never PackageManager directly.
 * Emits the same events as a file search so the screen's phase handling stays shared.
 */
internal fun appSearchFlow(fs: AppsFileSystem, query: String): Flow<SearchEvent> = flow {
    val hits = ArrayList<SearchHit>()
    var examined = 0
    var failures = 0
    var lastError: String? = null
    for (dir in appCategories) {
        val apps = try {
            fs.list(dir)
        } catch (e: IOException) {
            failures++
            lastError = e.message
            emptyList()
        } catch (e: RuntimeException) {
            failures++
            lastError = e.message
            emptyList()
        }
        examined += apps.size
        for (app in apps) {
            if (appMatchesQuery(app, query)) hits += SearchHit(app, parentId = dir.id)
        }
    }
    if (failures > 0 && hits.isEmpty()) {
        throw IOException(lastError ?: "Could not list apps")
    }
    if (hits.isNotEmpty()) emit(SearchEvent.Hits(hits))
    emit(SearchEvent.Finished(SearchOutcome.COMPLETE, examined))
}.flowOn(Dispatchers.IO)
