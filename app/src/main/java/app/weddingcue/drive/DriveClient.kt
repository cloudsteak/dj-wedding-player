package app.weddingcue.drive

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import app.weddingcue.BuildConfig
import app.weddingcue.R
import app.weddingcue.data.LibraryRepository
import app.weddingcue.security.BoundedRead
import app.weddingcue.security.DriveSecurity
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
    val pendingDownloads: Int,
)

class DriveClient(
    private val context: Context,
    private val library: LibraryRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stack = ArrayDeque<Pair<String, String>>()
    private var raw = emptyList<DriveEntry>()
    private val downloads = HashMap<String, DownloadState>()
    private val downloadQueue = ArrayDeque<DriveEntry>()
    private var activeDownloadId: String? = null
    private val flow = MutableStateFlow(DriveUi(null, true, false, "", false, emptyList(), emptyMap(), null, null, 0))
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
                    publish(loading = false, error = context.getString(R.string.unreadable))
                }
            }
        }
    }

    fun openFolder(id: String, name: String) {
        if (DriveSecurity.fileId(id) == null) return
        stack.addLast(id to name)
        browse(reset = false)
    }

    fun currentFolder(): Pair<String, String> {
        if (stack.isEmpty()) return "root" to context.getString(R.string.drive_root)
        return stack.last()
    }

    fun reveal(folderId: String, folderName: String) {
        if (DriveSecurity.fileId(folderId) == null) return
        if (stack.lastOrNull()?.first == folderId) {
            browse(reset = false)
            return
        }
        val rootName = context.getString(R.string.drive_root)
        stack.clear()
        stack.addLast("root" to rootName)
        if (folderId != "root") stack.addLast(folderId to folderName.ifBlank { folderId })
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
        if (entry.folder) return
        if (entry.id == activeDownloadId || downloadQueue.any { it.id == entry.id }) return
        if (!online()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_need_network))
            publish(downloads = downloads.toMap())
            return
        }
        downloads.remove(entry.id)
        downloadQueue.addLast(entry)
        publish(downloads = downloads.toMap())
        pumpDownloads()
    }

    private fun pumpDownloads() {
        if (activeDownloadId != null) return
        val entry = downloadQueue.removeFirstOrNull() ?: return
        if (!online()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_need_network))
            publish(downloads = downloads.toMap(), online = false)
            pumpDownloads()
            return
        }
        if (entry.sizeBytes > 0 && entry.sizeBytes + 32L * 1024 * 1024 > library.freeBytes()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.no_space))
            publish(downloads = downloads.toMap())
            pumpDownloads()
            return
        }
        activeDownloadId = entry.id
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
                    context.getString(R.string.unreadable)
                }
                downloads[entry.id] = DownloadState(0f, message)
                publish(downloads = downloads.toMap(), online = online())
            }
            activeDownloadId = null
            pumpDownloads()
        }
    }

    private suspend fun save(entry: DriveEntry) = withContext(Dispatchers.IO) {
        val file = library.cacheFile(entry.id, entry.name)
        file.parentFile?.mkdirs()
        try {
            var token = token()
            var connection = followGet(mediaUrl(entry.id), token)
            if (connection.responseCode == 401) {
                GoogleAuthUtil.clearToken(context, token)
                token = token()
                connection.disconnect()
                connection = followGet(mediaUrl(entry.id), token)
            }
            if (connection.responseCode !in 200..299) {
                connection.disconnect()
                file.delete()
                error("drive")
            }
            val declared = entry.sizeBytes.takeIf { it > 0 } ?: connection.contentLengthLong.coerceAtLeast(0L)
            val cap = if (declared > 0) declared + 1024 * 1024 else MAX_DOWNLOAD_BYTES
            val total = declared.coerceAtLeast(1L)
            connection.inputStream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var readSum = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        readSum += read
                        if (readSum > cap) {
                            output.close()
                            file.delete()
                            error("drive")
                        }
                        output.write(buffer, 0, read)
                        val progress = (readSum.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        downloads[entry.id] = DownloadState(progress, null)
                        withContext(Dispatchers.Main) { publish(downloads = downloads.toMap()) }
                    }
                }
            }
            connection.disconnect()
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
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
        val parent = DriveSecurity.fileId(folderId) ?: return@withContext emptyList()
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
                if (page != null && page.length <= 512) {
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
        var connection = followGet(url, token)
        if (connection.responseCode == 401) {
            GoogleAuthUtil.clearToken(context, token)
            token = tokenBlocking()
            connection.disconnect()
            connection = followGet(url, token)
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.let { BoundedRead.text(it) }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) error("drive")
        return body
    }

    private fun followGet(url: String, token: String): HttpURLConnection {
        var current = url
        var authorization: String? = token
        repeat(3) {
            if (!DriveSecurity.allowed(current)) error("drive")
            val connection = openGet(current, authorization)
            val code = connection.responseCode
            if (code !in 300..399) return connection
            val next = DriveSecurity.resolveRedirect(current, connection.getHeaderField("Location"))
            connection.disconnect()
            if (next == null) error("drive")
            current = next
            authorization = if (DriveSecurity.keepsAuthorization(current)) token else null
        }
        error("drive")
    }

    private fun openGet(url: String, token: String?): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        return connection
    }

    private fun tokenBlocking(): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)?.account ?: error("signed out")
        return GoogleAuthUtil.getToken(context, account, "oauth2:$SCOPE_READ $SCOPE_FILE $SCOPE_APPDATA")
    }

    private suspend fun token(): String = withContext(Dispatchers.IO) { tokenBlocking() }

    private fun mediaUrl(id: String): String {
        val safe = DriveSecurity.fileId(id) ?: error("drive")
        return "https://www.googleapis.com/drive/v3/files/${URLEncoder.encode(safe, "UTF-8")}?alt=media"
    }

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

    suspend fun saveBackup(account: Boolean, json: String) = withContext(Dispatchers.IO) {
        val existing = findBackupId(account)
        if (existing == null) createBackupFile(account, json) else replaceBackupFile(existing, json)
    }

    suspend fun loadBackup(account: Boolean): String? = withContext(Dispatchers.IO) {
        val id = findBackupId(account) ?: return@withContext null
        getJson(mediaUrl(id))
    }

    private fun findBackupId(account: Boolean): String? {
        val query = URLEncoder.encode("name = '$BACKUP_NAME' and trashed = false", "UTF-8")
        val space = if (account) "&spaces=appDataFolder" else ""
        val json = JSONObject(getJson("https://www.googleapis.com/drive/v3/files?q=$query$space&fields=files(id)"))
        val files = json.optJSONArray("files") ?: return null
        if (files.length() == 0) return null
        return files.getJSONObject(0).getString("id")
    }

    private fun createBackupFile(account: Boolean, body: String) {
        val parent = if (account) "appDataFolder" else "root"
        val metadata = JSONObject().put("name", BACKUP_NAME).put("parents", org.json.JSONArray().put(parent)).toString()
        val boundary = "weddingcue-backup-boundary"
        val payload = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json\r\n\r\n")
            append(body).append("\r\n")
            append("--").append(boundary).append("--")
        }
        sendBackup(
            url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
            method = "POST",
            contentType = "multipart/related; boundary=$boundary",
            payload = payload,
        )
    }

    private fun replaceBackupFile(id: String, body: String) {
        val safe = DriveSecurity.fileId(id) ?: error("drive")
        sendBackup(
            url = "https://www.googleapis.com/upload/drive/v3/files/${URLEncoder.encode(safe, "UTF-8")}?uploadType=media",
            method = "PATCH",
            contentType = "application/json",
            payload = body,
        )
    }

    private fun sendBackup(url: String, method: String, contentType: String, payload: String) {
        if (!DriveSecurity.allowed(url)) error("drive")
        var token = tokenBlocking()
        fun send(current: String): HttpURLConnection {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $current")
            connection.setRequestProperty("Content-Type", contentType)
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            return connection
        }
        var connection = send(token)
        if (connection.responseCode == 401) {
            GoogleAuthUtil.clearToken(context, token)
            connection.disconnect()
            token = tokenBlocking()
            connection = send(token)
        }
        val code = connection.responseCode
        connection.disconnect()
        if (code !in 200..299) error("drive")
    }

    private fun options(): GoogleSignInOptions {
        val builder = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_READ), Scope(SCOPE_FILE), Scope(SCOPE_APPDATA))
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
        pendingDownloads: Int = downloadQueue.size,
    ) {
        flow.value = DriveUi(email, online, loading, folderName, canGoUp, entries, downloads, error, authIntent, pendingDownloads)
    }

    companion object {
        private const val SCOPE_READ = "https://www.googleapis.com/auth/drive.readonly"
        private const val SCOPE_FILE = "https://www.googleapis.com/auth/drive.file"
        private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val BACKUP_NAME = "WeddingCue-backup.json"
        private const val MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024
    }
}
