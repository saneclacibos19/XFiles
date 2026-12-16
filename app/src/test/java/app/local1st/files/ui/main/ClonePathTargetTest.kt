package app.local1st.files.ui.main

import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClonePathTargetTest {

    @Test
    fun folderClonesAsItself() {
        val folder = XEntry(id = XId.file("/storage/emulated/0/DCIM"), name = "DCIM", isDir = true)
        assertEquals(folder.id, clonePathTargetId(folder))
    }

    @Test
    fun fileClonesAsItsParentFolder() {
        val file = XEntry(
            id = XId.file("/storage/emulated/0/DCIM/a.jpg"),
            name = "a.jpg",
            isDir = false,
        )
        assertEquals(XId.file("/storage/emulated/0/DCIM"), clonePathTargetId(file))
    }

    @Test
    fun rootFileHasNoParentAndClonesNowhere() {
        val root = XEntry(id = XId.file("/"), name = "/", isDir = false)
        assertNull(clonePathTargetId(root))
    }
}
