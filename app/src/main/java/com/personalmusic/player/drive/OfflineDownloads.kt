package com.personalmusic.player.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personalmusic.player.graph
import com.personalmusic.player.library.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class OfflineDownloads(context: Context) {
    private val directory = File(context.filesDir, "offline")
    private val work by lazy { WorkManager.getInstance(context) }
    val jobs get() = work.getWorkInfosByTagFlow(TAG)

    fun download(track: Track) {
        require(track.driveAccount != null && track.driveFileId != null)
        val request = OneTimeWorkRequestBuilder<DriveDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(TRACK to track.id))
            .addTag(TAG)
            .addTag(workName(track.id))
            .build()
        work.enqueueUniqueWork(workName(track.id), ExistingWorkPolicy.KEEP, request)
    }

    fun file(trackId: String): File = File(directory, key(trackId))

    fun remove(trackId: String): Boolean {
        val file = file(trackId)
        return !file.exists() || file.delete()
    }

    companion object {
        const val TAG = "drive-download"
        const val TRACK = "track"
        const val ERROR = "error"
        const val PERCENT = "percent"

        fun workName(id: String) = "offline-${key(id)}"

        private fun key(id: String) = MessageDigest.getInstance("SHA-256")
            .digest(id.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

class DriveDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString(OfflineDownloads.TRACK) ?: return@withContext Result.failure()
        val graph = applicationContext.graph
        val track = graph.library.dao.track(id) ?: return@withContext Result.failure()
        val account = track.driveAccount ?: return@withContext Result.failure()
        val fileId = track.driveFileId ?: return@withContext Result.failure()
        val destination = graph.downloads.file(id)
        if (destination.isFile) return@withContext Result.success()
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.part")
        try {
            graph.drive.openDownload(account, fileId).use { response ->
                val body = response.body ?: throw IOException("Drive sent an empty response.")
                val expected = body.contentLength().takeIf { it >= 0 } ?: track.size
                var written = 0L
                var lastPercent = -1
                body.byteStream().use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                            written += count
                            val percent = if (expected != null && expected > 0) {
                                (written.toDouble() / expected * 100).toInt().coerceIn(0, 99)
                            } else 0
                            if (percent != lastPercent) {
                                setProgress(workDataOf(OfflineDownloads.PERCENT to percent))
                                lastPercent = percent
                            }
                        }
                    }
                }
                if (written == 0L || (expected != null && expected != written)) {
                    throw IOException("Drive sent an incomplete audio file.")
                }
            }
            coroutineContext.ensureActive()
            if (!temporary.renameTo(destination)) throw IOException("Could not save the offline file.")
            Result.success()
        } catch (failure: DriveConsentRequired) {
            failed(failure.message)
        } catch (failure: DriveHttpFailure) {
            if ((failure.status == 429 || failure.status >= 500) && runAttemptCount < 3) {
                Result.retry()
            } else failed(failure.message)
        } catch (failure: IOException) {
            if (runAttemptCount < 3) Result.retry() else failed(failure.message)
        } finally {
            temporary.delete()
        }
    }

    private fun failed(message: String?) =
        Result.failure(workDataOf(OfflineDownloads.ERROR to (message ?: "Download failed.")))
}
