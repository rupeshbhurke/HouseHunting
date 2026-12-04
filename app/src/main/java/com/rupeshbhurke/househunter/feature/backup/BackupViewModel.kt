package com.rupeshbhurke.househunter.feature.backup

import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rupeshbhurke.househunter.core.backup.AuthOutcome
import com.rupeshbhurke.househunter.core.backup.BackupError
import com.rupeshbhurke.househunter.core.backup.BackupFailure
import com.rupeshbhurke.househunter.core.backup.BackupManager
import com.rupeshbhurke.househunter.core.backup.BackupPrefs
import com.rupeshbhurke.househunter.core.backup.BackupProgress
import com.rupeshbhurke.househunter.core.backup.BackupRun
import com.rupeshbhurke.househunter.core.backup.BackupScheduler
import com.rupeshbhurke.househunter.core.backup.BackupStatus
import com.rupeshbhurke.househunter.core.backup.DriveAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the user asked for, held while Google's consent screen is up. */
enum class BackupAction { BACKUP, RESTORE, AUTO_ON }

sealed interface RestoreState {
    data object Idle : RestoreState
    data class Running(val progress: BackupProgress?) : RestoreState

    /** The data was replaced; the app must restart to open it. */
    data object Done : RestoreState
}

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val auth: DriveAuth,
    private val manager: BackupManager,
    private val scheduler: BackupScheduler,
    prefs: BackupPrefs,
) : ViewModel() {
    val status: StateFlow<BackupStatus> = prefs.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), prefs.status)

    val backupRun: StateFlow<BackupRun> = scheduler.observeNow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupRun.Idle)

    private val _restore = MutableStateFlow<RestoreState>(RestoreState.Idle)
    val restore: StateFlow<RestoreState> = _restore

    private val _error = MutableStateFlow<BackupError?>(null)

    /** An error from the step the user just tried (sign-in or restore); backups report through [status]. */
    val error: StateFlow<BackupError?> = _error

    private val consents = Channel<PendingIntent>(Channel.BUFFERED)

    /** Google's account and consent screen, for the activity to launch. */
    val consentRequests: Flow<PendingIntent> = consents.receiveAsFlow()

    private var pending: BackupAction? = null

    /** Makes sure Drive access is granted before doing [action], asking the user only if needed. */
    fun request(action: BackupAction) {
        _error.value = null
        viewModelScope.launch {
            when (val outcome = auth.authorize()) {
                is AuthOutcome.Token -> run(action)
                is AuthOutcome.NeedsConsent -> {
                    pending = action
                    consents.send(outcome.intent)
                }
                is AuthOutcome.Failed -> _error.value = outcome.error
            }
        }
    }

    fun onConsentResult(data: Intent?) {
        val action = pending ?: return
        pending = null
        when (val outcome = auth.tokenFromConsent(data)) {
            is AuthOutcome.Token -> run(action)
            is AuthOutcome.Failed -> _error.value = outcome.error
            is AuthOutcome.NeedsConsent -> _error.value = BackupError.CONSENT_DENIED
        }
    }

    fun setAutoBackupOff() = scheduler.setAutoBackup(false)

    private fun run(action: BackupAction) {
        when (action) {
            BackupAction.BACKUP -> scheduler.backupNow()
            BackupAction.AUTO_ON -> scheduler.setAutoBackup(true)
            BackupAction.RESTORE -> restoreNow()
        }
    }

    private fun restoreNow() {
        if (_restore.value is RestoreState.Running) return
        _restore.value = RestoreState.Running(null)
        viewModelScope.launch {
            try {
                manager.restore { _restore.value = RestoreState.Running(it) }
                _restore.value = RestoreState.Done
            } catch (e: BackupFailure) {
                _error.value = e.error
                _restore.value = RestoreState.Idle
            }
        }
    }
}
