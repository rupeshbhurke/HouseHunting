package com.rupeshbhurke.househunter.core.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AuthOutcome {
    data class Token(val value: String) : AuthOutcome

    /** The user has to pick an account or agree to Drive access; launch [intent] from an activity. */
    data class NeedsConsent(val intent: PendingIntent) : AuthOutcome

    data class Failed(val error: BackupError) : AuthOutcome
}

/**
 * Gets a Google Drive access token. Only the `drive.file` scope is asked for, so the app can see
 * the files it created and nothing else in the user's Drive.
 *
 * No client ID or secret is in the app: Google recognises it by package name and signing
 * certificate, which the user registers once in Google Cloud (see the README).
 */
@Singleton
class DriveAuth @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val client get() = Identity.getAuthorizationClient(context)

    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
        .build()

    /** Returns a token straight away once access was granted, so the daily backup can run unattended. */
    suspend fun authorize(): AuthOutcome = try {
        val result = client.authorize(request).await()
        val pending = result.pendingIntent
        val token = result.accessToken
        when {
            result.hasResolution() && pending != null -> AuthOutcome.NeedsConsent(pending)
            token != null -> AuthOutcome.Token(token)
            else -> AuthOutcome.Failed(BackupError.AUTH_FAILED)
        }
    } catch (e: ApiException) {
        AuthOutcome.Failed(errorFor(e))
    }

    /** Reads the result of the consent screen launched from [AuthOutcome.NeedsConsent]. */
    fun tokenFromConsent(data: Intent?): AuthOutcome = try {
        client.getAuthorizationResultFromIntent(data).accessToken
            ?.let(AuthOutcome::Token)
            ?: AuthOutcome.Failed(BackupError.AUTH_FAILED)
    } catch (e: ApiException) {
        AuthOutcome.Failed(errorFor(e))
    }

    private fun errorFor(e: ApiException) = when (e.statusCode) {
        // Google doesn't know this package + certificate pair: the Cloud setup step is missing.
        CommonStatusCodes.DEVELOPER_ERROR -> BackupError.NOT_REGISTERED
        CommonStatusCodes.NETWORK_ERROR -> BackupError.NETWORK
        CommonStatusCodes.CANCELED -> BackupError.CONSENT_DENIED
        else -> BackupError.AUTH_FAILED
    }

    private companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    }
}
