package org.asyncstorage.shared_storage

import androidx.sqlite.SQLiteException
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

sealed class StorageException(message: String, cause: Throwable?) : Exception(message, cause) {

    /** Catch exception thrown by sqlite itself https://www.sqlite.org/rescode.html */
    class SqliteException(message: String, cause: Throwable?) : StorageException(message, cause)

    /**
     * Storage quota has been exhausted on the platform.
     * On Android/iOS this maps to SQLITE_FULL (code 13).
     * On web this maps to DOMException QuotaExceededError.
     */
    class QuotaExceededException(message: String, cause: Throwable?) : StorageException(message, cause)

    class OtherException(message: String, cause: Throwable?) : StorageException(message, cause)
}

internal suspend fun <T> catchStorageException(log: Logger, block: suspend () -> T): T {
    try {
        return block()
    } catch (e: CancellationException) {
        log.i { "operation cancelled" }
        throw e
    } catch (e: Throwable) {
        throw e.asStorageException(log)
    }
}

internal fun <T> Flow<T>.catchStorageException(log: Logger): Flow<T> = catch {
    throw it.asStorageException(log)
}

private fun Throwable.asStorageException(log: Logger): StorageException {
    if (this is SQLiteException) {
        // SQLITE_FULL = 13: database or disk is full
        if (isSqliteFull(this)) {
            return StorageException.QuotaExceededException(
                message ?: "Storage quota exceeded: database or disk is full",
                cause,
            ).also { log.w(throwable = this) { "Quota exceeded: ${this.message}" } }
        }

        return StorageException.SqliteException(
            message ?: "Unexcepted Sqlite exception: ${this::class.qualifiedName}",
            cause,
        ).also { log.w(throwable = this) { "Sqlite exception caught: ${this.message}" } }
    }

    return StorageException.OtherException(
        message ?: "Unknown storage exception: ${this::class.qualifiedName}",
        cause,
    ).also { log.w(throwable = this) { "Unknown storage exception caught: ${this.message}" } }
}

/**
 * Checks whether the SQLiteException represents a "database or disk is full" condition.
 * SQLITE_FULL has result code 13. Android's SQLiteException may carry it via
 * the underlying cause chain or via the message text.
 */
private fun isSqliteFull(e: SQLiteException): Boolean {
    val msg = e.message ?: return false
    // Match the well-known SQLite error message pattern
    if (msg.contains("database or disk is full", ignoreCase = true)) {
        return true
    }
    // SQLITE_FULL result code may appear in the message
    if (msg.contains("(code 13)") || msg.contains("SQLITE_FULL")) {
        return true
    }
    // Check the cause chain for android.database.sqlite.SQLiteFullException
    var cause: Throwable? = e.cause
    while (cause != null) {
        val causeName = cause::class.qualifiedName ?: ""
        if (causeName.contains("SQLiteFullException") ||
            causeName.contains("SQLiteDiskIOException")
        ) {
            return true
        }
        cause = cause.cause
    }
    return false
}
