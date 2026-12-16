package app.local1st.files.core.util

/** Ready-made file type filters for the search screen's presets. */
enum class FilePreset { VIDEO, AUDIO, IMAGES, DOCUMENTS }

/**
 * Extension lists for files whose MIME is missing or generic. Media presets reuse
 * [FileTypes.categoryOf], which already knows the extensions MimeTypeMap misses.
 */
object FilePresets {

    private val documentExtensions = setOf(
        "pdf", "txt", "md", "doc", "docx", "docm", "dotx", "xls", "xlsx", "xlsm", "xltx",
        "ppt", "pptx", "pptm", "potx", "odt", "ods", "odp", "rtf", "csv", "tsv",
    )

    private val documentMimes = setOf(
        "application/pdf",
        "application/msword",
        "application/vnd.ms-excel",
        "application/vnd.ms-powerpoint",
        "application/rtf",
        "text/rtf",
        "text/csv",
        "text/markdown",
        "application/vnd.oasis.opendocument.text",
        "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation",
    )

    private const val OPENXML_PREFIX = "application/vnd.openxmlformats-officedocument."

    fun matches(preset: FilePreset, name: String, mime: String?): Boolean {
        if (name.isEmpty()) return false
        val category = FileTypes.categoryOf(name, mime)
        return when (preset) {
            FilePreset.VIDEO -> category == FileCategory.VIDEO
            FilePreset.AUDIO -> category == FileCategory.AUDIO
            FilePreset.IMAGES -> category == FileCategory.IMAGE
            FilePreset.DOCUMENTS ->
                category == FileCategory.PDF ||
                    name.substringAfterLast('.', "").lowercase() in documentExtensions ||
                    mime in documentMimes ||
                    mime?.startsWith(OPENXML_PREFIX) == true
        }
    }
}
