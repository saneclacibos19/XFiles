package app.local1st.files.core.search

import app.local1st.files.core.fs.EntryKind
import app.local1st.files.core.fs.FsRegistry
import app.local1st.files.core.fs.LocalFileSystem
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XFileSystem
import app.local1st.files.core.fs.XId
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPresetFilterTest {

    /** Listed rows keyed by folder id; the engine only needs listForSearch. */
    private class TreeFs(private val children: Map<String, List<XEntry>>) :
        XFileSystem by LocalFileSystem() {
        override fun listForSearch(dir: XEntry, fromOwnListing: Boolean): List<XEntry> =
            children[dir.id].orEmpty()
    }

    private fun entry(path: String, isDir: Boolean = false) = XEntry(
        id = XId.file(path),
        name = path.substringAfterLast('/'),
        isDir = isDir,
        kind = if (isDir) EntryKind.DIR else EntryKind.FILE,
        localPath = path,
    )

    private fun tree(root: String, paths: List<String>): DefaultSearchEngine {
        val children = HashMap<String, MutableList<XEntry>>()
        children[XId.file(root)] = paths.mapTo(mutableListOf()) { entry("$root/$it") }
        return DefaultSearchEngine(
            FsRegistry().apply { register(TreeFs(children)) },
            volumeRoots = { listOf(root) },
        )
    }

    private suspend fun DefaultSearchEngine.names(
        scope: SearchScope,
        query: String,
        filter: ((XEntry) -> Boolean)?,
    ): List<String> = search(scope, query, toTheEnd = true, filter = filter)
        .filterIsInstance<SearchEvent.Hits>()
        .toList()
        .flatMap { it.hits }
        .map { it.entry.name }

    @Test
    fun emptyQueryWithPresetReturnsEveryMatchingFile() = runBlocking {
        val engine = tree(
            "/vol",
            listOf("clip.mp4", "song.mp3", "photo.jpg", "report.pdf", "fake.mp4/inner.txt"),
        )

        val video = engine.names(
            SearchScope.Subtree(entry("/vol", isDir = true)),
            query = "",
            filter = { SearchPreset.VIDEO.matches(it) },
        )

        assertEquals(listOf("clip.mp4"), video)
    }

    @Test
    fun queryAndPresetBothHaveToMatch() = runBlocking {
        val engine = tree("/vol", listOf("holiday.mp4", "holiday.mp3", "clip.mp4"))

        val audio = engine.names(
            SearchScope.Subtree(entry("/vol", isDir = true)),
            query = "holiday",
            filter = { SearchPreset.AUDIO.matches(it) },
        )
        assertEquals(listOf("holiday.mp3"), audio)

        val noMatch = engine.names(
            SearchScope.Subtree(entry("/vol", isDir = true)),
            query = "missing",
            filter = { SearchPreset.VIDEO.matches(it) },
        )
        assertTrue(noMatch.isEmpty())
    }

    @Test
    fun wildcardQueryStillWorksWithPreset() = runBlocking {
        val engine = tree("/vol", listOf("a.mp4", "b.mp4", "a.mp3"))

        val videos = engine.names(
            SearchScope.Subtree(entry("/vol", isDir = true)),
            query = "*.mp4",
            filter = { SearchPreset.VIDEO.matches(it) },
        )

        assertEquals(setOf("a.mp4", "b.mp4"), videos.toSet())
    }

    @Test
    fun allStorageWithFilterWalksInsteadOfAskingTheIndex() = runBlocking {
        val engine = tree("/phone", listOf("clip.mp4", "song.mp3"))
        var indexAsked = false
        val index = object : FileNameIndex {
            override fun coveredRoots(volumeRoots: List<String>) = volumeRoots.toSet()

            override fun matchingPaths(query: String, roots: List<String>, limit: Int): List<String> {
                indexAsked = true
                return listOf("/phone/song.mp3")
            }
        }
        val filtered = DefaultSearchEngine(
            FsRegistry().apply { register(TreeFs(mapOf(XId.file("/phone") to listOf(entry("/phone/clip.mp4"))))) },
            volumeRoots = { listOf("/phone") },
            index = index,
        )

        val hits = filtered.names(
            SearchScope.AllStorage,
            query = "",
            filter = { SearchPreset.VIDEO.matches(it) },
        )

        assertFalse("A filter must not trust the name-only index", indexAsked)
        assertEquals(listOf("clip.mp4"), hits)
    }

    @Test
    fun presetMatchesFilesOnly() {
        val folderNamedLikeVideo = XEntry(
            id = XId.file("/tmp/clip.mp4"),
            name = "clip.mp4",
            isDir = true,
            kind = EntryKind.DIR,
        )
        assertFalse(SearchPreset.VIDEO.matches(folderNamedLikeVideo))
        assertFalse(SearchPreset.APPLICATIONS.matches(entry("/tmp", isDir = true)))
        assertTrue(
            SearchPreset.AUDIO.matches(
                XEntry(id = XId.file("/tmp/song.mp3"), name = "song.mp3", isDir = false),
            ),
        )
    }

    @Test
    fun appSearchMatchesLabelOrPackageName() {
        val app = XEntry(
            id = "apps://com.example.video",
            name = "Video Player",
            isDir = false,
            kind = EntryKind.APP,
            badge = "1.2 · com.example.video",
            localPath = "/data/app/com.example.video/base.apk",
        )
        assertTrue(appMatchesQuery(app, ""))
        assertTrue(appMatchesQuery(app, "video"))
        assertTrue(appMatchesQuery(app, "example"))
        assertFalse(appMatchesQuery(app, "music"))
    }

    @Test
    fun apkFolderActionOnlyAppearsInsideMountedVolumes() {
        val roots = listOf("/storage/emulated/0", "/storage/AAAA-1111/")
        assertEquals(
            "/storage/emulated/0/Download",
            apkFolderWithinRoots("/storage/emulated/0/Download/app.apk", roots),
        )
        assertEquals(
            "/storage/AAAA-1111/Apps",
            apkFolderWithinRoots("/storage/AAAA-1111/Apps/app.apk", roots),
        )
        assertNull(apkFolderWithinRoots("/data/app/com.example/base.apk", roots))
        assertNull(apkFolderWithinRoots("/storage/emulated/0x/app.apk", roots))
        assertNull(apkFolderWithinRoots(null, roots))
    }
}
