package com.rupeshbhurke.househunter.core.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

data class BackupStatus(
    val lastSuccessAt: Long?,
    val lastError: BackupError?,
    val autoBackup: Boolean,
)

/** The little state the backup screen shows: when the last backup worked, the last error, the daily switch. */
@Singleton
class BackupPrefs @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences("backup", Context.MODE_PRIVATE)

    val status: BackupStatus
        get() = BackupStatus(
            lastSuccessAt = prefs.getLong(LAST_SUCCESS, 0L).takeIf { it > 0 },
            lastError = prefs.getString(LAST_ERROR, null)?.let { name -> BackupError.entries.firstOrNull { it.name == name } },
            autoBackup = prefs.getBoolean(AUTO, false),
        )

    fun observe(): Flow<BackupStatus> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(status) }
        trySend(status)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun recordSuccess() = prefs.edit { putLong(LAST_SUCCESS, System.currentTimeMillis()).remove(LAST_ERROR) }

    fun recordError(error: BackupError) = prefs.edit { putString(LAST_ERROR, error.name) }

    fun setAutoBackup(on: Boolean) = prefs.edit { putBoolean(AUTO, on) }

    private companion object {
        const val LAST_SUCCESS = "last_success"
        const val LAST_ERROR = "last_error"
        const val AUTO = "auto_backup"
    }
}
