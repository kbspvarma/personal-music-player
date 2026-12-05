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
private const val SHORTCUT_MIME = "application/vnd.google-apps.shortcut"
internal const val DRIVE_SCHEME = "tunesphere-drive"

class DriveHttpFailure(val status: Int, private val reason: String? = null) :
    IOException("Google Drive returned HTTP $status.") {
    val folderUnavailable get() = status == 404 || status == 410 ||
        (status == 403 && reason in setOf("forbidden", "insufficientFilePermissions", "appNotAuthorizedToFile"))
}

data class DriveScan(
    val tracks: List<Track>,
    val issues: List<String> = emptyList(),
    val catalogueComplete: Boolean = true,
    val foldersRead: Int = 0,
)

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

private data class DriveFolder(val id: String, val sharedDriveId: String?, val name: String)

class DriveMusicSource internal constructor(
    private val http: OkHttpClient,
    private val accessToken: (String) -> String,
    private val refreshToken: (String, String) -> String,
) {
    constructor(auth: DriveAuthorization, http: OkHttpClient) :
        this(http, auth::accessToken, auth::refresh)

    suspend fun scan(account: String, folders: Set<String>): DriveScan = withContext(Dispatchers.IO) {
        if (folders.isEmpty()) return@withContext DriveScan(emptyList())
        var token = accessToken(account)
        fun json(request: Request): JSONObject {
            return try {
                execute(request, token).use { JSONObject(it.body?.string().orEmpty()) }
            } catch (failure: DriveHttpFailure) {
                if (failure.status != 401) throw failure
                token = refreshToken(account, token)
                execute(request, token).use { JSONObject(it.body?.string().orEmpty()) }
            }
        }

        val pending = ArrayDeque<DriveFolder>()
        val issues = linkedSetOf<String>()
        var complete = true
        var foldersRead = 0
        fun unavailable(name: String) {
            complete = false
            issues += "Folder $name · Open it in Drive and check access for the selected account."
        }

        for (folder in folders) {
            coroutineContext.ensureActive()
            val url = DRIVE_FILES.toHttpUrl().newBuilder()
                .addPathSegment(folder)
                .addQueryParameter("fields", "name,mimeType,trashed,driveId")
                .addQueryParameter("supportsAllDrives", "true")
                .build()
            val details = try {
                json(Request.Builder().url(url).build())
            } catch (failure: DriveHttpFailure) {
                if (!failure.folderUnavailable) throw failure
                unavailable(folder)
                continue
            }
            val name = details.optString("name", folder)
            if (details.optString("mimeType") != FOLDER_MIME || details.optBoolean("trashed")) {
                complete = false
                issues += "Folder $name · The link must point to a folder that is available in Drive."
                continue
            }
            pending.addLast(DriveFolder(folder, details.optString("driveId").ifEmpty { null }, name))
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
                    .addQueryParameter("fields", "nextPageToken,incompleteSearch,files(id,name,mimeType,size,capabilities(canDownload),shortcutDetails(targetMimeType))")
                    .apply {
                        folder.sharedDriveId?.let { driveId ->
                            addQueryParameter("corpora", "drive")
                            addQueryParameter("driveId", driveId)
                        }
                        if (page.isNotEmpty()) addQueryParameter("pageToken", page)
                    }
                    .build()
                val result = try {
                    json(Request.Builder().url(url).build())
                } catch (failure: DriveHttpFailure) {
                    if (!failure.folderUnavailable) throw failure
                    unavailable(folder.name)
                    break
                }
                if (page.isEmpty()) foldersRead++
                if (result.optBoolean("incompleteSearch")) {
                    complete = false
                    issues += "Folder ${folder.name} · Drive returned incomplete results. Refresh to try again."
                }
                val files = result.optJSONArray("files")
                for (index in 0 until (files?.length() ?: 0)) {
                    val file = files?.getJSONObject(index) ?: continue
                    val id = file.getString("id")
                    val name = file.getString("name")
                    val mime = file.getString("mimeType")
                    when {
                        mime == FOLDER_MIME -> pending.addLast(DriveFolder(id, folder.sharedDriveId, name))
                        mime == SHORTCUT_MIME && isAudio(file.optJSONObject("shortcutDetails")
                            ?.optString("targetMimeType").orEmpty(), name) ->
                            issues += "$name · Add the original audio file’s folder instead of its shortcut."
                        isAudio(mime, name) -> {
                            if (file.optJSONObject("capabilities")?.optBoolean("canDownload", true) == false) {
                                issues += "$name · Drive permissions block downloading this audio file."
                                continue
                            }
                            val uri = driveTrackUri(account, id).toString()
                            tracks[id] = Track(uri, name, uri, driveAccount = account, driveFileId = id,
                                size = file.optString("size").toLongOrNull())
                        }
                    }
                }
                page = result.optString("nextPageToken")
            } while (page.isNotEmpty())
        }
        DriveScan(tracks.values.toList(), issues.toList(), complete, foldersRead)
    }

    fun openDownload(account: String, id: String): Response {
        val request = Request.Builder().url(driveMediaUrl(id)).build()
        val token = accessToken(account)
        return try {
            execute(request, token)
        } catch (failure: DriveHttpFailure) {
            if (failure.status != 401) throw failure
            execute(request, refreshToken(account, token))
        }
    }

    private fun execute(request: Request, token: String): Response {
        val authorized = request.newBuilder().header("Authorization", "Bearer $token").build()
        val response = http.newCall(authorized).execute()
        if (response.isSuccessful) return response
        val reason = response.use {
            if (it.code != 403) null
            else runCatching {
                JSONObject(it.peekBody(4_096).string()).optJSONObject("error")?.optJSONArray("errors")
                    ?.optJSONObject(0)?.optString("reason")
            }.getOrNull()
        }
        throw DriveHttpFailure(response.code, reason)
    }
}
