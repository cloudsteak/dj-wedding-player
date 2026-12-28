package app.weddingcue.drive

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.ContextCompat
import app.weddingcue.BuildConfig
import app.weddingcue.R
import app.weddingcue.data.LibraryRepository
import app.weddingcue.data.SettingsRepository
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
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class DriveEntry(
    val id: String,
    val name: String,
    val folder: Boolean,
    val sizeBytes: Long,
    val downloaded: Boolean,
    val mimeType: String = "",
)

data class DownloadState(val progress: Float, val error: String?)

data class DownloadJob(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val progress: Float,
    val error: String?,
    val active: Boolean,
)

data class DriveUi(
    val email: String?,
    val online: Boolean,
    val loading: Boolean,
    val folderName: String,
    val canGoUp: Boolean,
    val entries: List<DriveEntry>,
    val downloads: Map<String, DownloadState>,
    val jobs: List<DownloadJob>,
    val error: String?,
    val authIntent: Intent?,
    val pendingDownloads: Int,
)

class DriveClient(
    private val context: Context,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stack = ArrayDeque<Pair<String, String>>()
    private var raw = emptyList<DriveEntry>()
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val downloads = HashMap<String, DownloadState>()
    private val catalog = HashMap<String, DriveEntry>()
    private val downloadQueue = ArrayDeque<DriveEntry>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private var activeDownloadId: String? = null
    private var activeEntry: DriveEntry? = null
    @Volatile private var pausedOutsideApp = false
    @Volatile private var activeConnection: HttpURLConnection? = null
    private val progressGate = ProgressGate(DriveByteCopy.PROGRESS_INTERVAL_MS)
    private val flow = MutableStateFlow(
        DriveUi(null, true, false, "", false, emptyList(), emptyMap(), emptyList(), null, null, 0),
    )
    val state: StateFlow<DriveUi> = flow
    var onLibraryChanged: (() -> Unit)? = null

    init {
        scope.launch {
            settings.state.collect {
                if (it.runInBackground) ensureDownloadService()
            }
        }
    }

    fun restoreDownloads() {
        scope.launch {
            val pending = loadPersistedQueue()
            if (pending.isEmpty()) return@launch
            for (entry in pending) {
                catalog[entry.id] = entry
                if (entry.id == activeDownloadId || downloadQueue.any { it.id == entry.id }) continue
                val track = library.track(LibraryRepository.driveId(entry.id))
                if (track?.downloaded == true && library.uriExists(track.playUri.orEmpty())) {
                    catalog.remove(entry.id)
                    downloads.remove(entry.id)
                    continue
                }
                val partial = partialBytes(entry)
                if (partial > 0L && entry.sizeBytes > 0L) {
                    downloads[entry.id] = DownloadState(
                        (partial.toFloat() / entry.sizeBytes.toFloat()).coerceIn(0f, 1f),
                        null,
                    )
                } else {
                    downloads.remove(entry.id)
                }
                downloadQueue.addLast(entry)
            }
            persistQueue()
            publish(downloads = downloads.toMap())
            ensureDownloadService()
            if (GoogleSignIn.getLastSignedInAccount(context) != null) pumpDownloads()
        }
    }

    fun onServiceStart() {
        if (downloadQueue.isEmpty() && activeDownloadId == null && loadPersistedQueue().isNotEmpty()) {
            restoreDownloads()
        } else {
            ensureDownloadService()
            pumpDownloads()
        }
    }

    fun retryDownload(id: String) {
        val entry = catalog[id] ?: return
        cancelledIds.remove(id)
        downloads.remove(id)
        if (id == activeDownloadId || downloadQueue.any { it.id == id }) {
            publish(downloads = downloads.toMap())
            return
        }
        download(entry)
    }

    fun cancelDownload(id: String) {
        cancelledIds.add(id)
        val queued = downloadQueue.filter { it.id == id }
        downloadQueue.removeAll { it.id == id }
        downloads.remove(id)
        if (id == activeDownloadId) {
            activeConnection?.disconnect()
        } else {
            val entry = queued.firstOrNull() ?: catalog[id]
            if (entry != null) deletePartial(entry)
            catalog.remove(id)
            cancelledIds.remove(id)
        }
        persistQueue()
        publish(downloads = downloads.toMap())
        if (activeDownloadId == null) pumpDownloads()
    }

    fun cancelAllDownloads() {
        val ids = LinkedHashSet<String>()
        activeDownloadId?.let(ids::add)
        downloadQueue.forEach { ids.add(it.id) }
        downloads.filter { it.value.error == null }.keys.forEach(ids::add)
        ids.forEach(::cancelDownload)
    }

    fun pauseOutsideApp() {
        pausedOutsideApp = true
        activeConnection?.disconnect()
    }

    fun resumeOutsideApp() {
        if (!pausedOutsideApp) return
        pausedOutsideApp = false
        pumpDownloads()
    }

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
        } catch (error: ApiException) {
            Log.w("DriveClient", "Google sign-in failed: ${error.statusCode}", error)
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
        cancelledIds.remove(entry.id)
        catalog[entry.id] = entry
        if (entry.id == activeDownloadId || downloadQueue.any { it.id == entry.id }) return
        if (!online()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_need_network))
            persistQueue()
            publish(downloads = downloads.toMap())
            return
        }
        downloads.remove(entry.id)
        downloadQueue.addLast(entry)
        persistQueue()
        publish(downloads = downloads.toMap())
        ensureDownloadService()
        pumpDownloads()
    }

    private fun pumpDownloads() {
        if (activeDownloadId != null) return
        if (pausedOutsideApp) return
        val entry = downloadQueue.removeFirstOrNull() ?: return
        catalog[entry.id] = entry
        if (!online()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_need_network))
            if (downloadQueue.none { it.id == entry.id }) downloadQueue.addFirst(entry)
            persistQueue()
            publish(downloads = downloads.toMap(), online = false)
            return
        }
        if (GoogleSignIn.getLastSignedInAccount(context) == null) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.drive_connect))
            if (downloadQueue.none { it.id == entry.id }) downloadQueue.addFirst(entry)
            persistQueue()
            publish(downloads = downloads.toMap())
            return
        }
        val already = partialBytes(entry)
        val remaining = if (entry.sizeBytes > 0) (entry.sizeBytes - already).coerceAtLeast(0L) else entry.sizeBytes
        if (remaining > 0 && remaining + 32L * 1024 * 1024 > library.freeBytes()) {
            downloads[entry.id] = DownloadState(0f, context.getString(R.string.no_space))
            persistQueue()
            publish(downloads = downloads.toMap())
            return
        }
        activeDownloadId = entry.id
        activeEntry = entry
        val startProgress = if (entry.sizeBytes > 0 && already > 0) {
            (already.toFloat() / entry.sizeBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        downloads[entry.id] = DownloadState(startProgress, null)
        persistQueue()
        publish(downloads = downloads.toMap())
        ensureDownloadService()
        scope.launch {
            val result = runCatching { save(entry) }
            result.onSuccess {
                cancelledIds.remove(entry.id)
                downloads.remove(entry.id)
                catalog.remove(entry.id)
                raw = raw.map { if (it.id == entry.id) it.copy(downloaded = true) else it }
                publish(entries = raw, downloads = downloads.toMap())
                onLibraryChanged?.invoke()
            }.onFailure { error ->
                if (cancelledIds.contains(entry.id) || error.message == "cancelled") {
                    deletePartial(entry)
                    downloads.remove(entry.id)
                    catalog.remove(entry.id)
                    cancelledIds.remove(entry.id)
                    publish(downloads = downloads.toMap())
                } else if (pausedOutsideApp || error.message == "paused") {
                    val partial = partialBytes(entry)
                    if (partial > 0L && entry.sizeBytes > 0L) {
                        downloads[entry.id] = DownloadState(
                            (partial.toFloat() / entry.sizeBytes.toFloat()).coerceIn(0f, 1f),
                            null,
                        )
                    } else {
                        downloads.remove(entry.id)
                    }
                    if (downloadQueue.none { it.id == entry.id }) downloadQueue.addFirst(entry)
                    publish(downloads = downloads.toMap())
                } else {
                    val message = if (error is UserRecoverableAuthException) {
                        publish(authIntent = error.intent)
                        context.getString(R.string.retry)
                    } else if (!online()) {
                        context.getString(R.string.drive_need_network)
                    } else {
                        context.getString(R.string.unreadable)
                    }
                    val partial = partialBytes(entry)
                    val progress = if (partial > 0L && entry.sizeBytes > 0L) {
                        (partial.toFloat() / entry.sizeBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    downloads[entry.id] = DownloadState(progress, message)
                    publish(downloads = downloads.toMap(), online = online())
                }
            }
            activeDownloadId = null
            activeEntry = null
            activeConnection = null
            persistQueue()
            publish(downloads = downloads.toMap())
            pumpDownloads()
        }
    }

    private fun ensureDownloadService() {
        if (!settings.snapshot().runInBackground) return
        if (activeDownloadId == null && downloadQueue.isEmpty()) return
        ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }

    private suspend fun save(entry: DriveEntry) = withContext(Dispatchers.IO) {
        val file = library.cacheFile(entry.id, entry.name, entry.mimeType)
        file.parentFile?.mkdirs()
        var keepPartial = false
        try {
            var existing = if (file.exists()) file.length() else 0L
            if (entry.sizeBytes > 0 && existing > entry.sizeBytes) {
                file.delete()
                existing = 0L
            }
            if (entry.sizeBytes > 0 && existing >= entry.sizeBytes && existing > 0L) {
                if (cancelledIds.contains(entry.id)) error("cancelled")
                finishDownload(entry, file)
                return@withContext
            }
            progressGate.allow(0L, force = true)
            var token = token()
            if (cancelledIds.contains(entry.id)) error("cancelled")
            var connection = followGet(mediaUrl(entry.id), token, existing.takeIf { it > 0L })
            activeConnection = connection
            if (connection.responseCode == 401) {
                GoogleAuthUtil.clearToken(context, token)
                token = token()
                connection.disconnect()
                connection = followGet(mediaUrl(entry.id), token, existing.takeIf { it > 0L })
                activeConnection = connection
            }
            if (cancelledIds.contains(entry.id)) {
                connection.disconnect()
                error("cancelled")
            }
            if (pausedOutsideApp) {
                keepPartial = true
                connection.disconnect()
                error("paused")
            }
            val code = connection.responseCode
            if (code == 416) {
                connection.disconnect()
                file.delete()
                existing = 0L
                connection = followGet(mediaUrl(entry.id), token, null)
                activeConnection = connection
            }
            if (connection.responseCode !in 200..299) {
                connection.disconnect()
                error("drive")
            }
            val append = connection.responseCode == 206 && existing > 0L
            if (!append && existing > 0L) {
                file.delete()
                existing = 0L
            }
            val declared = when {
                entry.sizeBytes > 0 -> entry.sizeBytes
                connection.responseCode == 206 -> existing + connection.contentLengthLong.coerceAtLeast(0L)
                else -> connection.contentLengthLong.coerceAtLeast(0L)
            }
            val cap = if (declared > 0) declared + 1024 * 1024 else MAX_DOWNLOAD_BYTES
            val total = declared.coerceAtLeast(1L)
            connection.inputStream.use { input ->
                DriveByteCopy.copyToFile(
                    input = input,
                    file = file,
                    append = append,
                    already = existing,
                    expectedTotal = if (declared > 0) declared else 0L,
                    maxBytes = cap,
                    stopReason = {
                        when {
                            cancelledIds.contains(entry.id) -> "cancelled"
                            pausedOutsideApp -> "paused"
                            else -> null
                        }
                    },
                    deleteOnStop = { reason -> reason != "paused" },
                    onProgress = { readSum ->
                        publishDownloadProgress(entry.id, readSum, total, readSum >= total)
                    },
                )
            }
            connection.disconnect()
            if (cancelledIds.contains(entry.id)) error("cancelled")
            finishDownload(entry, file)
        } catch (error: Throwable) {
            if (cancelledIds.contains(entry.id) || error.message == "cancelled") {
                file.delete()
            } else if (!keepPartial && error.message != "paused") {
                // A failed transfer must not stay in the cache. Pause keeps its partial.
                if (file.exists() && entry.sizeBytes > 0L && file.length() < entry.sizeBytes) {
                    file.delete()
                }
            }
            throw error
        } finally {
            activeConnection = null
        }
    }

    private fun publishDownloadProgress(id: String, readSum: Long, total: Long, force: Boolean) {
        if (!progressGate.allow(SystemClock.elapsedRealtime(), force)) return
        val progress = (readSum.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        scope.launch {
            if (activeDownloadId != id) return@launch
            downloads[id] = DownloadState(progress, null)
            publish(downloads = downloads.toMap())
        }
    }

    private fun deletePartial(entry: DriveEntry) {
        runCatching { library.cacheFile(entry.id, entry.name, entry.mimeType).delete() }
    }

    private suspend fun finishDownload(entry: DriveEntry, file: java.io.File) {
        val track = library.ensureDriveTrack(entry.id, entry.name, file.length(), Uri.fromFile(file).toString(), true)
        val tagged = if (app.weddingcue.data.AudioFormats.isAiff(entry.name, null) || looksLikeAiff(file)) {
            runCatching { file.inputStream().use { app.weddingcue.data.AiffTags.read(it) } }.getOrNull()
        } else {
            null
        }
        val fallbackTitle = entry.name.substringBeforeLast('.').ifBlank { entry.name }
        val updated = track.copy(
            playUri = Uri.fromFile(file).toString(),
            downloaded = true,
            readable = true,
            sizeBytes = file.length(),
            title = tagged?.title ?: fallbackTitle,
            artist = tagged?.artist ?: track.artist,
            durationMs = tagged?.durationMs?.takeIf { it > 0L } ?: track.durationMs,
            fileName = entry.name,
        )
        library.markDownloaded(updated)
    }

    private fun partialBytes(entry: DriveEntry): Long {
        val file = runCatching { library.cacheFile(entry.id, entry.name, entry.mimeType) }.getOrNull() ?: return 0L
        return if (file.exists()) file.length() else 0L
    }

    private fun jobList(): List<DownloadJob> {
        val out = ArrayList<DownloadJob>()
        val seen = HashSet<String>()
        fun add(entry: DriveEntry, active: Boolean) {
            if (cancelledIds.contains(entry.id)) return
            if (!seen.add(entry.id)) return
            val state = downloads[entry.id]
            val partial = if (state == null) partialBytes(entry) else 0L
            val progress = state?.progress
                ?: if (partial > 0L && entry.sizeBytes > 0L) {
                    (partial.toFloat() / entry.sizeBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
            out += DownloadJob(
                id = entry.id,
                name = entry.name,
                sizeBytes = entry.sizeBytes,
                progress = progress,
                error = state?.error,
                active = active,
            )
        }
        activeEntry?.let { add(it, true) }
        downloadQueue.forEach { add(it, false) }
        for ((id, state) in downloads) {
            if (state.error == null) continue
            catalog[id]?.let { add(it, false) }
        }
        return out
    }

    private fun persistQueue() {
        val items = ArrayList<DriveEntry>()
        val seen = HashSet<String>()
        fun add(entry: DriveEntry) {
            if (cancelledIds.contains(entry.id)) return
            if (!seen.add(entry.id)) return
            items.add(entry)
        }
        activeEntry?.let(::add)
        downloadQueue.forEach(::add)
        for ((id, state) in downloads) {
            if (state.error == null) continue
            catalog[id]?.let(::add)
        }
        val array = JSONArray()
        for (entry in items) {
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("sizeBytes", entry.sizeBytes)
                    .put("mimeType", entry.mimeType),
            )
        }
        prefs.edit().putString(KEY_QUEUE, array.toString()).apply()
    }

    private fun loadPersistedQueue(): List<DriveEntry> {
        val raw = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<DriveEntry>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val name = item.optString("name")
            if (DriveSecurity.fileId(id) == null || name.isBlank()) continue
            out += DriveEntry(
                id = id,
                name = name,
                folder = false,
                sizeBytes = item.optLong("sizeBytes", 0L),
                downloaded = false,
                mimeType = item.optString("mimeType"),
            )
        }
        return out
    }

    private suspend fun listFolder(folderId: String): List<DriveEntry> = withContext(Dispatchers.IO) {
        val parent = DriveSecurity.fileId(folderId) ?: return@withContext emptyList()
        val query = "'$parent' in parents and trashed = false and (" +
            "mimeType = 'application/vnd.google-apps.folder' or " +
            "mimeType = 'audio/mpeg' or mimeType = 'audio/wav' or mimeType = 'audio/x-wav' or " +
            "mimeType = 'audio/aiff' or mimeType = 'audio/x-aiff' or " +
            "mimeType = 'audio/aifc' or mimeType = 'audio/x-aifc' or " +
            "name contains '.aif' or name contains '.aifc')"
        val found = ArrayList<DriveEntry>()
        val seenIds = HashSet<String>()
        val seenPages = HashSet<String>()
        var page: String? = null
        var guard = 0
        while (guard++ < 50) {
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
                    if (!seenIds.add(id)) continue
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
                        mimeType = mime,
                    )
                }
            }
            val next = json.optString("nextPageToken").takeIf { it.isNotBlank() } ?: break
            val token = DriveSecurity.pageToken(next) ?: break
            if (!seenPages.add(token)) break
            page = token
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

    private fun followGet(url: String, token: String, rangeStart: Long? = null): HttpURLConnection {
        var current = url
        var authorization: String? = token
        repeat(3) {
            if (!DriveSecurity.allowed(current)) error("drive")
            val connection = openGet(current, authorization, rangeStart)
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

    private fun openGet(url: String, token: String?, rangeStart: Long? = null): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
        if (rangeStart != null && rangeStart > 0L) {
            connection.setRequestProperty("Range", "bytes=$rangeStart-")
        }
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
        return app.weddingcue.data.AudioFormats.isRecognized(name, mime)
    }

    private fun looksLikeAiff(file: java.io.File): Boolean {
        val head = ByteArray(12)
        val got = runCatching {
            file.inputStream().use { input ->
                var n = 0
                while (n < head.size) {
                    val read = input.read(head, n, head.size - n)
                    if (read < 0) break
                    n += read
                }
                n
            }
        }.getOrDefault(0)
        if (got < 12) return false
        if (String(head, 0, 4, Charsets.US_ASCII) != "FORM") return false
        val form = String(head, 8, 4, Charsets.US_ASCII)
        return form == "AIFF" || form == "AIFC"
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
        pendingDownloads: Int = -1,
    ) {
        val jobs = jobList()
        val pending = if (pendingDownloads >= 0) {
            pendingDownloads
        } else {
            jobs.count { it.error == null }
        }
        flow.value = DriveUi(
            email,
            online,
            loading,
            folderName,
            canGoUp,
            entries,
            downloads,
            jobs,
            error,
            authIntent,
            pending,
        )
    }

    companion object {
        private const val SCOPE_READ = "https://www.googleapis.com/auth/drive.readonly"
        private const val SCOPE_FILE = "https://www.googleapis.com/auth/drive.file"
        private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val BACKUP_NAME = "WeddingCue-backup.json"
        private const val MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024
        private const val PREFS = "weddingcue_downloads"
        private const val KEY_QUEUE = "queue"
    }
}
