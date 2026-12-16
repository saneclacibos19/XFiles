package app.local1st.files.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilePresetsTest {

    private fun assertMatches(preset: FilePreset, names: List<String>) {
        names.forEach { name ->
            assertTrue("Expected $preset to match $name", FilePresets.matches(preset, name, null))
        }
    }

    private fun assertNoMatch(preset: FilePreset, names: List<String>) {
        names.forEach { name ->
            assertFalse("Did not expect $preset to match $name", FilePresets.matches(preset, name, null))
        }
    }

    @Test
    fun videoPresetCoversCommonFormatsWithoutMime() {
        assertMatches(
            FilePreset.VIDEO,
            listOf("a.mp4", "a.mkv", "a.avi", "a.mov", "a.webm", "a.m4v", "a.3gp", "a.flv", "a.wmv"),
        )
        // .ts is ambiguous with TypeScript: only its video MIME marks it as a transport stream.
        assertTrue(FilePresets.matches(FilePreset.VIDEO, "clip.ts", "video/mp2t"))
        assertFalse(FilePresets.matches(FilePreset.VIDEO, "app.ts", null))
        assertFalse(FilePresets.matches(FilePreset.VIDEO, "app.ts", "text/plain"))
        assertFalse(FilePresets.matches(FilePreset.VIDEO, "clip.ts", "application/octet-stream"))
    }

    @Test
    fun audioPresetCoversCommonFormatsWithoutMime() {
        assertMatches(
            FilePreset.AUDIO,
            listOf("a.mp3", "a.flac", "a.wav", "a.aac", "a.ogg", "a.oga", "a.m4a", "a.opus", "a.wma"),
        )
    }

    @Test
    fun imagePresetCoversCommonFormatsWithoutMime() {
        assertMatches(
            FilePreset.IMAGES,
            listOf("a.jpg", "a.jpeg", "a.png", "a.gif", "a.webp", "a.bmp", "a.heic", "a.heif", "a.svg"),
        )
    }

    @Test
    fun documentPresetCoversCommonFormatsWithoutMime() {
        assertMatches(
            FilePreset.DOCUMENTS,
            listOf(
                "a.pdf", "a.txt", "a.md", "a.doc", "a.docx", "a.xls", "a.xlsx",
                "a.ppt", "a.pptx", "a.odt", "a.ods", "a.odp", "a.rtf", "a.csv",
            ),
        )
    }

    @Test
    fun unknownAndEmptyNamesDoNotMatch() {
        FilePreset.entries.forEach { preset ->
            assertNoMatch(preset, listOf("", "README", "a.unknown", "archive.zip"))
        }
        assertNoMatch(FilePreset.DOCUMENTS, listOf("a.json", "a.html"))
        assertNoMatch(FilePreset.VIDEO, listOf("a.txt", "a.pdf"))
        assertNoMatch(FilePreset.AUDIO, listOf("a.mp4", "a.png"))
        assertNoMatch(FilePreset.IMAGES, listOf("a.mp4", "a.pdf"))
    }

    @Test
    fun mimeFindsFormatsWithoutAKnownExtension() {
        assertTrue(FilePresets.matches(FilePreset.DOCUMENTS, "scan.bin", "application/pdf"))
        assertTrue(
            FilePresets.matches(
                FilePreset.DOCUMENTS,
                "report.bin",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ),
        )
        assertTrue(FilePresets.matches(FilePreset.VIDEO, "capture", "video/mp4"))
        assertTrue(FilePresets.matches(FilePreset.AUDIO, "voice", "audio/ogg"))
        assertTrue(FilePresets.matches(FilePreset.IMAGES, "photo", "image/heic"))
    }
}
