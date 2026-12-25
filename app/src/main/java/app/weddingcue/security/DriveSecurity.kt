package app.weddingcue.security

import java.net.URI

object DriveSecurity {
    private val fileIdPattern = Regex("^[A-Za-z0-9_\\-]{1,200}$")

    fun fileId(value: String): String? = value.takeIf { fileIdPattern.matches(it) }

    fun pageToken(value: String): String? =
        value.takeIf { token ->
            token.isNotEmpty() &&
                token.length <= 4096 &&
                token.none { it.isISOControl() || it.isWhitespace() }
        }

    fun allowed(url: String): Boolean {
        val host = httpsHost(url) ?: return false
        return host == "www.googleapis.com" ||
            host.endsWith(".googleapis.com") ||
            host.endsWith(".googleusercontent.com")
    }

    fun keepsAuthorization(url: String): Boolean = httpsHost(url) == "www.googleapis.com"

    fun resolveRedirect(current: String, location: String?): String? {
        if (location.isNullOrBlank()) return null
        val next = try {
            URI(current).resolve(location).toString()
        } catch (_: Exception) {
            return null
        }
        return next.takeIf { allowed(it) }
    }

    private fun httpsHost(url: String): String? {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (!uri.rawUserInfo.isNullOrEmpty()) return null
        return uri.host?.lowercase()
    }
}
