package app.local1st.files.ui.search

import app.local1st.files.core.fs.XId
import app.local1st.files.ui.main.AppScreen
import app.local1st.files.ui.main.MainViewModel

/**
 * Closes search and reveals [appId] under the App Manager category that lists it. App ids
 * have no category in their parent chain (`apps://<pkg>` sits below `apps://@user`, not below
 * `apps://`), so the category is expanded explicitly instead of relying on `revealPath`.
 */
fun MainViewModel.revealSearchApp(appId: String, categoryId: String) {
    val current = screenBackStack.last()
    if (current.screen is AppScreen.Search) navigateBack(current.id)
    activeCtrl.revealAppsEntry(categoryId, appId)
}

/** Closes search and opens the folder holding an app's APK in the active pane. */
fun MainViewModel.revealSearchFolder(folderPath: String) {
    val current = screenBackStack.last()
    if (current.screen is AppScreen.Search) navigateBack(current.id)
    activeCtrl.revealDirectory(XId.file(folderPath), animate = false)
}
