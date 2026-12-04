package com.rupeshbhurke.househunter.core.backup

import androidx.annotation.StringRes
import com.rupeshbhurke.househunter.R

/** Why a backup or restore stopped; each has the message shown to the user. */
enum class BackupError(@StringRes val messageRes: Int) {
    NOT_REGISTERED(R.string.backup_error_not_registered),
    CONSENT_DENIED(R.string.backup_error_consent),
    AUTH_FAILED(R.string.backup_error_auth),
    NETWORK(R.string.backup_error_network),
    NO_BACKUP(R.string.backup_error_no_backup),
    TOO_NEW(R.string.backup_error_too_new),
    DAMAGED(R.string.backup_error_damaged),
    NEEDS_SIGN_IN(R.string.backup_error_needs_sign_in),
}

/**
 * What a backup has to change on Drive so it mirrors the phone: media files to upload, and
 * remote media to delete because the phone no longer has them (or because a path was uploaded twice).
 * Photos and videos never change once taken, so a file already on Drive is never sent again.
 */
data class BackupPlan(val upload: List<String>, val delete: List<DriveFile>) {
    companion object {
        const val DATABASE_PATH = "database"

        fun make(local: Set<String>, remote: List<DriveFile>): BackupPlan {
            val remoteMedia = remote.filter { it.path != DATABASE_PATH }
            val kept = mutableSetOf<String>()
            val delete = remoteMedia.filter { file ->
                val path = file.path
                path == null || path !in local || !kept.add(path)
            }
            return BackupPlan(upload = (local - kept).sorted(), delete = delete)
        }

        /** The newest database snapshot, which is the one a restore uses. */
        fun latestDatabase(remote: List<DriveFile>): DriveFile? =
            remote.filter { it.path == DATABASE_PATH }.maxByOrNull { it.createdTime }

        /**
         * Paths come back from Drive, so they are checked before being used as file names: only
         * "media/<flat id>/<plain file name>" is accepted, which keeps a tampered entry from
         * writing anywhere else in the app's storage.
         */
        fun isSafeMediaPath(path: String?): Boolean =
            path != null && Regex("media/\\d+/[A-Za-z0-9._-]+").matches(path) && ".." !in path
    }
}
