package com.personalmusic.player.drive

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.tasks.await
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.readonly"

class DriveConsentRequired : IOException("Authorize this Google account in Drive settings.")

class DriveAuthorization(context: Context) {
    private val client = Identity.getAuthorizationClient(context)

    private fun request(email: String) = AuthorizationRequest.builder()
        .setAccount(Account(email, "com.google"))
        .setOptOutOfIncludeGrantedScopes(true)
        .setRequestedScopes(listOf(Scope(DRIVE_SCOPE)))
        .build()

    suspend fun authorize(email: String): AuthorizationResult = client.authorize(request(email)).await()

    fun finish(data: Intent?) = requireToken(client.getAuthorizationResultFromIntent(data))

    fun accessToken(email: String): String = try {
        requireToken(Tasks.await(client.authorize(request(email)), 20, TimeUnit.SECONDS))
    } catch (failure: ExecutionException) {
        throw IOException("Google Drive authorization failed. Check Google Play services and the OAuth setup.", failure.cause)
    } catch (failure: TimeoutException) {
        throw IOException("Google Drive authorization timed out.", failure)
    } catch (failure: InterruptedException) {
        Thread.currentThread().interrupt()
        throw IOException("Google Drive authorization was interrupted.", failure)
    }

    fun refresh(email: String, rejectedToken: String): String {
        try {
            val request = ClearTokenRequest.builder().setToken(rejectedToken).build()
            Tasks.await(client.clearToken(request), 10, TimeUnit.SECONDS)
        } catch (failure: ExecutionException) {
            throw IOException("Google Drive could not refresh the connection.", failure.cause)
        } catch (failure: TimeoutException) {
            throw IOException("Google Drive could not refresh the connection.", failure)
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Google Drive authorization was interrupted.", failure)
        }
        return accessToken(email)
    }

    fun requireToken(result: AuthorizationResult): String {
        if (result.hasResolution() || DRIVE_SCOPE !in result.grantedScopes.orEmpty()) throw DriveConsentRequired()
        return result.accessToken?.takeIf { it.isNotBlank() } ?: throw DriveConsentRequired()
    }
}
