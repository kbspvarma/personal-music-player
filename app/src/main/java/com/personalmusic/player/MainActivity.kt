package com.personalmusic.player

import android.accounts.AccountManager
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.android.gms.common.AccountPicker
import com.personalmusic.player.playback.PlaybackService
import com.personalmusic.player.ui.DriveImportFeedback
import com.personalmusic.player.ui.LibraryViewModel
import com.personalmusic.player.ui.TuneSphereScreen

class MainActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[LibraryViewModel::class.java] }
    private var controller by mutableStateOf<MediaController?>(null)
    private var playbackFailed by mutableStateOf(false)
    private val connection by lazy {
        val session = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        MediaController.Builder(this, session).buildAsync()
    }

    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        model.finishAuthorization(it.data, it.resultCode == RESULT_OK)
    }

    private val accountPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let { email ->
                model.beginAuthorization(email) { request ->
                    consent.launch(IntentSenderRequest.Builder(request.intentSender).build())
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        connection.addListener({
            if (!isDestroyed) {
                controller = runCatching { connection.get() }.getOrNull()
                playbackFailed = controller == null
            }
        }, ContextCompat.getMainExecutor(this))
        setContent { TuneSphereScreen(model, controller, playbackFailed, ::pickAccount) }
    }

    private fun pickAccount() {
        val options = AccountPicker.AccountChooserOptions.Builder()
            .setAllowableAccountsTypes(listOf("com.google"))
            .setAlwaysShowAccountPicker(true)
            .build()
        runCatching { accountPicker.launch(AccountPicker.newChooseAccountIntent(options)) }
            .onFailure {
                model.driveImport.value = DriveImportFeedback("Could not open Google account selection.",
                    listOf("Make sure Google Play services is available on this device."))
            }
    }

    override fun onDestroy() {
        MediaController.releaseFuture(connection)
        super.onDestroy()
    }
}
