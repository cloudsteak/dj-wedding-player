package app.weddingcue.data

/** File names and MIME types the library, folder scan, and Drive list accept. */
object AudioFormats {
    fun isRecognized(name: String?, mime: String?): Boolean {
        val lowerName = name?.lowercase().orEmpty()
        val lowerMime = mime?.lowercase().orEmpty()
        if (lowerName.endsWith(".mp3") || lowerName.endsWith(".wav") ||
            lowerName.endsWith(".aif") || lowerName.endsWith(".aiff") || lowerName.endsWith(".aifc")
        ) {
            return true
        }
        return lowerMime == "audio/mpeg" ||
            lowerMime == "audio/mp3" ||
            lowerMime == "audio/wav" ||
            lowerMime == "audio/x-wav" ||
            lowerMime == "audio/wave" ||
            lowerMime == "audio/aiff" ||
            lowerMime == "audio/x-aiff" ||
            lowerMime == "audio/aifc" ||
            lowerMime == "audio/x-aifc"
    }

    fun isAiff(name: String?, mime: String?): Boolean {
        val lowerName = name?.lowercase().orEmpty()
        val lowerMime = mime?.lowercase().orEmpty()
        if (lowerName.endsWith(".aif") || lowerName.endsWith(".aiff") || lowerName.endsWith(".aifc")) {
            return true
        }
        return lowerMime == "audio/aiff" ||
            lowerMime == "audio/x-aiff" ||
            lowerMime == "audio/aifc" ||
            lowerMime == "audio/x-aifc"
    }

    /** Cache suffix for a Drive download. Unknown names stay .mp3, as before. */
    fun cacheExtension(name: String, mime: String? = null): String {
        val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }
        if (ext == "wav" || ext == "mp3" || ext == "aif" || ext == "aiff" || ext == "aifc") {
            return ext
        }
        val lowerMime = mime?.lowercase().orEmpty()
        return when (lowerMime) {
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            "audio/aifc", "audio/x-aifc" -> "aifc"
            else -> "mp3"
        }
    }
}
