package com.personalmusic.player.drive

import android.net.Uri
import com.personalmusic.player.library.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

private const val DRIVE_FILES = "https://www.googleapis.com/drive/v3/files"
private const val FOLDER_MIME = "application/vnd.google-apps.folder"
internal const val DRIVE_SCHEME = "tunesphere-drive"

class DriveHttpFailure(val status: Int) : IOException("Google Drive returned HTTP $status.")

internal fun driveMediaUrl(fileId: String) = DRIVE_FILES.toHttpUrl().newBuilder()
    .addPathSegment(fileId)
    .addQueryParameter("alt", "media")
    .addQueryParameter("supportsAllDrives", "true")
    .build()

internal fun accountKey(account: String): String = MessageDigest.getInstance("SHA-256")
    .digest(account.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal fun driveTrackUri(account: String, fileId: String): Uri = Uri.Builder()
    .scheme(DRIVE_SCHEME)
    .authority("file")
    .appendPath(accountKey(account))
    .appendPath(fileId)
    .build()

private data class DriveFolder(val id: String, val sharedDriveId: String?)

class DriveMusicSource(
    private val auth: DriveAuthorization,
    private val http: OkHttpClient,
) {
    suspend fun tracks(account: String, folders: Set<String>): List<Track> = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext emptyList()
        var token = auth.accessToken(account)
        fun json(request: Request): JSONObject {
            return try {
                execute(request, token).use { JSONObject(it.body?.string().orEmpty()) }
            } catch (failure: DriveHttpFailure) {
                if (failure.status != 401) throw failure
                token = auth.refresh(account, token)
                execute(request, token).use { JSONObject(it.body?.string().orEmpty()) }
            }
        }

        val pending = folders.mapTo(ArrayDeque()) { folder ->
            coroutineContext.ensureActive()
            val url = DRIVE_FILES.toHttpUrl().newBuilder()
                .addPathSegment(folder)
                .addQueryParameter("fields", "mimeType,trashed,driveId")
                .addQueryParameter("supportsAllDrives", "true")
                .build()
            val details = json(Request.Builder().url(url).build())
            if (details.optString("mimeType") != FOLDER_MIME || details.optBoolean("trashed")) {
                throw IOException("A selected Drive ID does not refer to an available folder.")
            }
            DriveFolder(folder, details.optString("driveId").ifEmpty { null })
        }
        val visited = mutableSetOf<String>()
        val tracks = LinkedHashMap<String, Track>()
        while (pending.isNotEmpty()) {
            val folder = pending.removeFirst()
            if (!visited.add(folder.id)) continue
            var page = ""
            do {
                coroutineContext.ensureActive()
                val url = DRIVE_FILES.toHttpUrl().newBuilder()
                    .addQueryParameter("q", "trashed = false and '${folder.id}' in parents")
                    .addQueryParameter("supportsAllDrives", "true")
                    .addQueryParameter("includeItemsFromAllDrives", "true")
                    .addQueryParameter("pageSize", "1000")
                    .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,capabilities(canDownload))")
                    .apply {
                        folder.sharedDriveId?.let { driveId ->
                            addQueryParameter("corpora", "drive")
                            addQueryParameter("driveId", driveId)
                        }
                        if (page.isNotEmpty()) addQueryParameter("pageToken", page)
                    }
                    .build()
                val result = json(Request.Builder().url(url).build())
                val files = result.getJSONArray("files")
                for (index in 0 until files.length()) {
                    val file = files.getJSONObject(index)
                    val id = file.getString("id")
                    val name = file.getString("name")
                    val mime = file.getString("mimeType")
                    if (mime == FOLDER_MIME) {
                        pending.addLast(DriveFolder(id, folder.sharedDriveId))
                    } else if (isAudio(mime, name) && file.optJSONObject("capabilities")?.optBoolean("canDownload") != false) {
                        val uri = driveTrackUri(account, id).toString()
                        tracks[id] = Track(uri, name, uri, driveAccount = account, driveFileId = id,
                            size = file.optString("size").toLongOrNull())
                    }
                }
                page = result.optString("nextPageToken")
            } while (page.isNotEmpty())
        }
        tracks.values.toList()
    }

    fun openDownload(account: String, id: String): Response {
        val request = Request.Builder().url(driveMediaUrl(id)).build()
        val token = auth.accessToken(account)
        return try {
            execute(request, token)
        } catch (failure: DriveHttpFailure) {
            if (failure.status != 401) throw failure
            execute(request, auth.refresh(account, token))
        }
    }

    private fun execute(request: Request, token: String): Response {
        val authorized = request.newBuilder().header("Authorization", "Bearer $token").build()
        val response = http.newCall(authorized).execute()
        if (response.isSuccessful) return response
        val failure = DriveHttpFailure(response.code)
        response.close()
        throw failure
    }
}
