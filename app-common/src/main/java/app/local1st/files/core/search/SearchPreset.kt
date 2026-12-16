package app.local1st.files.core.search

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.util.FilePreset
import app.local1st.files.core.util.FilePresets

/** A ready-made search: installed apps, or files of one broad type. */
enum class SearchPreset(val filePreset: FilePreset?) {
    APPLICATIONS(null),
    VIDEO(FilePreset.VIDEO),
    AUDIO(FilePreset.AUDIO),
    IMAGES(FilePreset.IMAGES),
    DOCUMENTS(FilePreset.DOCUMENTS);

    /** File presets match files only; apps are listed through the App Manager source. */
    fun matches(entry: XEntry): Boolean {
        val preset = filePreset ?: return false
        return !entry.isDir && FilePresets.matches(preset, entry.name, entry.mime)
    }
}

/**
 * Folder holding an app's APK when both sit inside a mounted volume; null for paths the
 * file pane cannot reach, such as `/data/app/...`. Keeps the app row's folder action honest.
 */
fun apkFolderWithinRoots(localPath: String?, volumeRoots: List<String>): String? {
    val parent = localPath?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() } ?: return null
    return parent.takeIf {
        volumeRoots.any { root ->
            val trimmed = root.trimEnd('/')
            parent == trimmed || parent.startsWith("$trimmed/")
        }
    }
}
