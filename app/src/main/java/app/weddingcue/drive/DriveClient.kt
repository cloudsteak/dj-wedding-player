package app.weddingcue.drive

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import app.weddingcue.BuildConfig
import app.weddingcue.R
import app.weddingcue.data.LibraryRepository
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DriveEntry(
    val id: String,
    val name: String,
    val folder: Boolean,
    val sizeBytes: Long,
    val downloaded: Boolean,
)

data class DownloadState(val progress: Float, val error: String?)

data class DriveUi(
    val email: String?,
    val online: Boolean,
    val loading: Boolean,
    val folderName: String,
    val canGoUp: Boolean,
    val entries: List<DriveEntry>,
    val downloads: Map<String, DownloadState>,
    val error: String?,
    val authIntent: Intent?,
)

class DriveClient(
    private val context: Context,
    private val library: LibraryRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stack = ArrayDeque<Pair<String, String>>()
    private var raw = emptyList<DriveEntry>()
    private val downloads = HashMap<String, DownloadState>()
    private val flow = MutableStateFlow(DriveUi(null, true, false, "", false, emptyList(), emptyMap(), null, null))
    val state: StateFlow<DriveUi> = flow
    var onLibraryChanged: (() -> Unit)? = null

    fun refreshAccount() {
        val email = GoogleSignIn.getLastSignedInAccount(context)?.email
        publish(email = email, online = online())
        if (email != null && online()) browse(reset = stack.isEmpty())
    }

    fun signInIntent(): Intent = GoogleSignIn.getClient(context, options()).signInIntent

    fun onSignInResult(data: Intent?) {
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
            publish(email = account.email, error = null)
            browse(reset = true)
        } catch (_: ApiException) {
            publish(error = context.getString(R.string.sign_in_failed))
        }
    }

    fun disconnect() {
        GoogleSignIn.getClient(context, options()).signOut()
        stack.clear()
        raw = emptyList()
        publish(email = null, entries = emptyList(), loading = false, error = null)
    }

    fun consumeAuthIntent() {
        publish(authIntent = null)
    }

    fun browse(reset: Boolean) {
        if (!online()) {
            publish(online = false, loading = false, error = context.getString(R.string.drive_need_network))
            return
        }
        if (GoogleSignIn.getLastSignedInAccount(context) == null) {
            publish(online = true, loading = false, entries = emptyList())
            return
        }
        if (reset) {
            stack.clear()
            stack.addLast("root" to context.getString(R.string.drive_root))
        }
        val current = stack.last()
        publish(online = true, loading = true, error = null, folderName = current.second, canGoUp = stack.size > 1)
        scope.launch {
            val result = runCatching { listFolder(current.first) }
            result.onSuccess { files ->
                raw = files
                publish(loading = false, entries = files, error = null, online = true)
            }.onFailure { error ->
                if (error is UserRecoverableAuthException) {
                    publish(loading = false, authIntent = error.intent, error = null)
                } else if (!online()) {
                    publish(loading = false, online = false, error = context.getString(R.string.drive_need_network))
                } else {
                    publish(loading = false, error = error.message ?: context.getString(R.string.unreadable))
                }
            }
        }
    }

    fun openFolder(id: String, name: String) {
        stack.addLast(id to name)
        browse(reset = false)
    }

    fun up() {
        if (stack.size > 1) stack.removeLast()
        browse(reset = false)
    }

    fun filter(query: String): List<DriveEntry> {
        if (query.isBlank()) return raw
        return raw.filter { it.name.contains(query, ignoreCase = true) }
    }

    fun download(entry: DriveEntry) {
        val running = downloads[entry.id]?.progress
        if (!entry.folder && running != null && running in 0f..0.99f) return
        if (!online()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_need_network))
            publish(downloads = downloads.toMap())
            return
        }
        if (entry.sizeBytes > 0 && entry.sizeBytes + 32L * 1024 * 1024 > library.freeBytes()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.no_space))
            publish(downloads = downloads.toMap())
            return
        }
        downloads[entry.id] = DownloadState(0f, null)
        publish(downloads = downloads.toMap())
        scope.launch {
            val result = runCatching { save(entry) }
            result.onSuccess {
                downloads.remove(entry.id)
                raw = raw.map { if (it.id == entry.id) it.copy(downloaded = true) else it }
                publish(entries = raw, downloads = downloads.toMap())
                onLibraryChanged?.invoke()
            }.onFailure { error ->
                val message = if (error is UserRecoverableAuthException) {
                    publish(authIntent = error.intent)
                    context.getString(R.string.retry)
                } else if (!online()) {
                    context.getString(R.string.drive_need_network)
                } else {
                    error.message ?: context.getString(R.string.unreadable)
                }
                downloads[entry.id] = DownloadState(0f, message)
                publish(downloads = downloads.toMap(), online = online())
            }
        }
    }

    private suspend fun save(entry: DriveEntry) = withContext(Dispatchers.IO) {
        val file = library.cacheFile(entry.id, entry.name)
        file.parentFile?.mkdirs()
        var token = token()
        var connection = open(mediaUrl(entry.id), token)
        if (connection.responseCode == 401) {
            GoogleAuthUtil.clearToken(context, token)
            token = token()
            connection.disconnect()
            connection = open(mediaUrl(entry.id), token)
        }
        if (connection.responseCode !in 200..299) {
            val detail = connection.errorStream?.bufferedReader()?.readText().orEmpty()
            connection.disconnect()
            error(detail.ifBlank { "HTTP ${connection.responseCode}" })
        }
        val total = if (entry.sizeBytes > 0) entry.sizeBytes else connection.contentLengthLong.coerceAtLeast(1L)
        connection.inputStream.use { input ->
            FileOutputStream(file).use { output ->
                val buffer = ByteArray(16 * 1024)
                var readSum = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    readSum += read
                    val progress = (readSum.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    downloads[entry.id] = DownloadState(progress, null)
                    withContext(Dispatchers.Main) { publish(downloads = downloads.toMap()) }
                }
            }
        }
        connection.disconnect()
        val track = library.ensureDriveTrack(entry.id, entry.name, file.length(), Uri.fromFile(file).toString(), true)
        val updated = track.copy(
            playUri = Uri.fromFile(file).toString(),
            downloaded = true,
            readable = true,
            sizeBytes = file.length(),
            title = entry.name.substringBeforeLast('.').ifBlank { entry.name },
            fileName = entry.name,
        )
        library.markDownloaded(updated)
    }

    private suspend fun listFolder(folderId: String): List<DriveEntry> = withContext(Dispatchers.IO) {
        val parent = if (folderId == "root") "root" else folderId
        val query = "'$parent' in parents and trashed = false and (" +
            "mimeType = 'application/vnd.google-apps.folder' or " +
            "mimeType = 'audio/mpeg' or mimeType = 'audio/wav' or mimeType = 'audio/x-wav')"
        val found = ArrayList<DriveEntry>()
        var page: String? = null
        var guard = 0
        while (guard++ < 8) {
            val url = buildString {
                append("https://www.googleapis.com/drive/v3/files?pageSize=100&orderBy=folder,name")
                append("&fields=nextPageToken,files(id,name,mimeType,size)")
                append("&q=")
                append(URLEncoder.encode(query, "UTF-8"))
                if (page != null) {
                    append("&pageToken=")
                    append(URLEncoder.encode(page, "UTF-8"))
                }
            }
            val body = getJson(url)
            val json = JSONObject(body)
            val files = json.optJSONArray("files")
            if (files != null) {
                for (index in 0 until files.length()) {
                    val file = files.getJSONObject(index)
                    val id = file.getString("id")
                    val name = file.optString("name")
                    val mime = file.optString("mimeType")
                    val folder = mime == "application/vnd.google-apps.folder"
                    if (!folder && !isAudioName(name, mime)) continue
                    val existing = library.track(LibraryRepository.driveId(id))
                    found += DriveEntry(
                        id = id,
                        name = name,
                        folder = folder,
                        sizeBytes = file.optLong("size", 0L),
                        downloaded = existing?.downloaded == true && library.uriExists(existing.playUri.orEmpty()),
                    )
                }
            }
            page = json.optString("nextPageToken").takeIf { it.isNotBlank() } ?: break
        }
        found
    }

    private fun getJson(url: String): String {
        var token = tokenBlocking()
        var connection = open(url, token)
        if (connection.responseCode == 401) {
            GoogleAuthUtil.clearToken(context, token)
            token = tokenBlocking()
            connection.disconnect()
            connection = open(url, token)
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.readText().orEmpty()
        connection.disconnect()
        if (code !in 200..299) error(body.ifBlank { "HTTP $code" })
        return body
    }

    private fun open(url: String, token: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        return connection
    }

    private fun tokenBlocking(): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)?.account ?: error("signed out")
        return GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_SCOPE")
    }

    private suspend fun token(): String = withContext(Dispatchers.IO) { tokenBlocking() }

    private fun mediaUrl(id: String) =
        "https://www.googleapis.com/drive/v3/files/${URLEncoder.encode(id, "UTF-8")}?alt=media"

    private fun online(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isAudioName(name: String, mime: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".mp3") || lower.endsWith(".wav") ||
            mime == "audio/mpeg" || mime == "audio/wav" || mime == "audio/x-wav"
    }

    private fun options(): GoogleSignInOptions {
        val builder = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DRIVE_SCOPE))
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
        if (clientId.isNotBlank()) builder.requestIdToken(clientId)
        return builder.build()
    }

    private fun publish(
        email: String? = flow.value.email,
        online: Boolean = flow.value.online,
        loading: Boolean = flow.value.loading,
        folderName: String = flow.value.folderName,
        canGoUp: Boolean = flow.value.canGoUp,
        entries: List<DriveEntry> = flow.value.entries,
        downloads: Map<String, DownloadState> = flow.value.downloads,
        error: String? = flow.value.error,
        authIntent: Intent? = flow.value.authIntent,
    ) {
        flow.value = DriveUi(email, online, loading, folderName, canGoUp, entries, downloads, error, authIntent)
    }

    companion object {
        private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    }
}
