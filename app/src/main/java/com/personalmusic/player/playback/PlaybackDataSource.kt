package com.personalmusic.player.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.personalmusic.player.AppGraph
import com.personalmusic.player.drive.DRIVE_SCHEME
import com.personalmusic.player.drive.DriveConsentRequired
import com.personalmusic.player.drive.accountKey
import com.personalmusic.player.drive.driveMediaUrl
import java.io.IOException

@OptIn(UnstableApi::class)
class PlaybackDataSource(
    private val delegate: DataSource,
    private val graph: AppGraph,
) : DataSource by delegate {

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        if (uri.scheme != DRIVE_SCHEME) return delegate.open(dataSpec)

        val offline = graph.downloads.file(uri.toString())
        if (offline.isFile) return delegate.open(dataSpec.withUri(Uri.fromFile(offline)))

        val parts = uri.pathSegments
        if (uri.authority != "file" || parts.size != 2) throw IOException("Invalid Drive track.")
        val (trackAccountKey, fileId) = parts
        val account = graph.settings.values.value.account ?: throw DriveConsentRequired()
        if (accountKey(account) != trackAccountKey) throw DriveConsentRequired()

        val remote = dataSpec.withUri(Uri.parse(driveMediaUrl(fileId).toString()))
        fun openWith(token: String) = delegate.open(
            remote.withRequestHeaders(remote.httpRequestHeaders + ("Authorization" to "Bearer $token"))
        )
        val token = graph.authorization.accessToken(account)
        return try {
            openWith(token)
        } catch (failure: HttpDataSource.InvalidResponseCodeException) {
            if (failure.responseCode != 401) throw failure
            delegate.close()
            openWith(graph.authorization.refresh(account, token))
        }
    }
}
