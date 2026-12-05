package com.personalmusic.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personalmusic.player.drive.DriveHttpFailure
import com.personalmusic.player.drive.DriveMusicSource
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveImportDeviceTest {
    @Test
    fun importsReadableSongsAndReportsBothAnUnavailableFolderAndBlockedAudio() = runBlocking {
        val source = source { path ->
            when (path) {
                "missing" -> 404 to "{}"
                "music" -> 200 to """{"name":"Music","mimeType":"application/vnd.google-apps.folder"}"""
                "files" -> 200 to """{"files":[
                    {"id":"allowed","name":"First.mp3","mimeType":"audio/mpeg","size":"1234","capabilities":{"canDownload":true}},
                    {"id":"blocked","name":"Blocked.mp3","mimeType":"audio/mpeg","capabilities":{"canDownload":false}},
                    {"id":"cover","name":"cover.png","mimeType":"image/png"}
                ]}"""
                else -> error("Unexpected Drive request to $path")
            }
        }

        val result = source.scan("test@example.invalid", linkedSetOf("missing", "music"))
        assertEquals(1, result.foldersRead)
        assertEquals(listOf("First.mp3"), result.tracks.map { it.title })
        assertFalse(result.catalogueComplete)
        assertEquals(2, result.issues.size)
        assertTrue(result.issues.any { it.contains("missing") })
        assertTrue(result.issues.any { it.contains("Blocked.mp3") })
    }

    @Test
    fun globalRateLimitFailsTheScanInsteadOfReportingAnInaccessibleFolder() = runBlocking {
        val source = source {
            403 to """{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}"""
        }
        try {
            source.scan("test@example.invalid", setOf("music"))
            fail("A global Drive API error must fail the scan")
        } catch (failure: DriveHttpFailure) {
            assertEquals(403, failure.status)
            assertFalse(failure.folderUnavailable)
        }
    }

    private fun source(respond: (String) -> Pair<Int, String>): DriveMusicSource {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (status, body) = respond(request.url.pathSegments.last())
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("Drive test response")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        return DriveMusicSource(http, { "test-access-token" }, { _, _ -> error("Unexpected token refresh") })
    }
}
