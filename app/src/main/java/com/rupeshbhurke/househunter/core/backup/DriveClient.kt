package com.rupeshbhurke.househunter.core.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A failed Drive request; [code] is the HTTP status. */
class DriveException(val code: Int, message: String) : IOException("Drive HTTP $code: $message")

/** A file in the backup folder. [path] is the app-private path it was backed up from. */
data class DriveFile(val id: String, val path: String?, val createdTime: String)

/**
 * The few Drive v3 REST calls a backup needs, over plain HttpURLConnection so no Google API
 * client library is pulled in. [token] gives a fresh access token when asked to refresh,
 * which happens once if Drive answers 401 (tokens last about an hour; a large backup can outlive one).
 */
class DriveClient(private val token: suspend (refresh: Boolean) -> String) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class FileJson(
        val id: String,
        val createdTime: String = "",
        val appProperties: Map<String, String> = emptyMap(),
    )

    @Serializable
    private data class FileList(val files: List<FileJson> = emptyList(), val nextPageToken: String? = null)

    /** The oldest "House Hunter Backup" folder this app made, or null if there is none. */
    suspend fun findFolder(): String? {
        val q = "name = '$FOLDER_NAME' and mimeType = '$FOLDER_MIME' and trashed = false"
        return query(q, orderBy = "createdTime").firstOrNull()?.id
    }

    suspend fun findOrCreateFolder(): String = findFolder() ?: call { token ->
        val body = buildJsonObject {
            put("name", FOLDER_NAME)
            put("mimeType", FOLDER_MIME)
        }.toString()
        val conn = open("$API/files?fields=id", "POST", token)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        conn.outputStream.use { it.write(body.toByteArray()) }
        json.decodeFromString<FileJson>(conn.readBody()).id
    }

    suspend fun list(folderId: String): List<DriveFile> =
        query("'$folderId' in parents and trashed = false", orderBy = null)
            .map { DriveFile(it.id, it.appProperties[PATH_KEY], it.createdTime) }

    /**
     * Uploads [file] into the folder, tagged with [path]. A resumable session is used so large
     * videos stream from disk instead of being held in memory. Returns the new file's id.
     */
    suspend fun upload(folderId: String, name: String, path: String, file: File, mime: String): String = call { token ->
        val metadata = buildJsonObject {
            put("name", name)
            putJsonArray("parents") { add(folderId) }
            putJsonObject("appProperties") { put(PATH_KEY, path) }
        }.toString()
        val start = open("$UPLOAD/files?uploadType=resumable&fields=id", "POST", token)
        start.doOutput = true
        start.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        start.setRequestProperty("X-Upload-Content-Type", mime)
        start.setRequestProperty("X-Upload-Content-Length", file.length().toString())
        start.outputStream.use { it.write(metadata.toByteArray()) }
        start.readBody()
        val session = start.getHeaderField("Location") ?: throw DriveException(start.responseCode, "no upload session")

        val put = open(session, "PUT", token)
        put.doOutput = true
        put.setFixedLengthStreamingMode(file.length())
        put.setRequestProperty("Content-Type", mime)
        put.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
        json.decodeFromString<FileJson>(put.readBody()).id
    }

    /** Downloads to a temporary name first, so a broken connection never leaves half a file at [dest]. */
    suspend fun download(fileId: String, dest: File) = call { token ->
        val conn = open("$API/files/$fileId?alt=media", "GET", token)
        conn.check()
        dest.parentFile?.mkdirs()
        val partial = File(dest.path + ".part")
        conn.inputStream.use { input -> partial.outputStream().use { input.copyTo(it) } }
        if (!partial.renameTo(dest)) throw IOException("Couldn't move ${partial.name} into place")
    }

    suspend fun delete(fileId: String) = call { token ->
        val conn = open("$API/files/$fileId", "DELETE", token)
        // Already gone is as good as deleted.
        if (conn.responseCode != 404) conn.check()
        conn.disconnect()
    }

    private suspend fun query(q: String, orderBy: String?): List<FileJson> {
        val all = mutableListOf<FileJson>()
        var page: String? = null
        do {
            val url = buildString {
                append("$API/files?pageSize=1000&spaces=drive")
                append("&fields=").append(enc("nextPageToken,files(id,createdTime,appProperties)"))
                append("&q=").append(enc(q))
                orderBy?.let { append("&orderBy=").append(enc(it)) }
                page?.let { append("&pageToken=").append(enc(it)) }
            }
            val list = call { token -> json.decodeFromString<FileList>(open(url, "GET", token).readBody()) }
            all += list.files
            page = list.nextPageToken
        } while (page != null)
        return all
    }

    private suspend fun <T> call(block: (String) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(token(false))
        } catch (e: DriveException) {
            if (e.code != 401) throw e
            block(token(true))
        }
    }

    private fun open(url: String, method: String, token: String) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 5 * 60_000
            setRequestProperty("Authorization", "Bearer $token")
        }

    private fun HttpURLConnection.check() {
        if (responseCode !in 200..299) {
            val body = errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            disconnect()
            throw DriveException(responseCode, body.take(300))
        }
    }

    private fun HttpURLConnection.readBody(): String {
        check()
        return inputStream.bufferedReader().use { it.readText() }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    companion object {
        const val FOLDER_NAME = "House Hunter Backup"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val PATH_KEY = "path"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    }
}
