package org.asyncstorage.storage

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.WritableMap
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.asyncstorage.shared_storage.SharedStorage
import org.asyncstorage.shared_storage.StorageException

private fun createStorageScope(name: String): Pair<CoroutineScope, Job> {
    val job = SupervisorJob()
    return CoroutineScope(job + CoroutineName(name)) to job
}

class RNStorage(
    private val db: SharedStorage,
    dbName: String,
    coroutineContext: CoroutineContext = EmptyCoroutineContext,
) {
    private val (scope, supervisorJob) = createStorageScope(dbName)
    private val effectiveScope = scope + coroutineContext

    fun get(rnKeys: ReadableArray, promise: Promise) =
        effectiveScope.lunchWithRejection(promise) {
            val keys = rnKeys.toKeyList()
            val result = db.getValues(keys).toRNResults()
            promise.resolve(result)
        }

    fun set(values: ReadableArray, promise: Promise) =
        effectiveScope.lunchWithRejection(promise) {
            val entries = values.toEntryList()
            val result = db.setValues(entries).toRNResults()
            promise.resolve(result)
        }

    fun remove(keys: ReadableArray, promise: Promise) =
        effectiveScope.lunchWithRejection(promise) {
            db.removeValues(keys.toKeyList())
            promise.resolve(null)
        }

    fun allKeys(promise: Promise) =
        effectiveScope.lunchWithRejection(promise) {
            val result = db.getKeys().toRNKeys()
            promise.resolve(result)
        }

    fun clear(promise: Promise) =
        effectiveScope.lunchWithRejection(promise) {
            db.clear()
            promise.resolve(null)
        }

    /**
     * Closes this storage wrapper: cancels the supervisor job so all pending
     * coroutines are cancelled and their promises rejected with a clear
     * "database closed" error. The underlying [SharedStorage] is also closed.
     */
    fun close() {
        supervisorJob.cancel(
            CancellationException("Database connection closed during upgrade")
        )
        db.close()
    }
}

private fun <T> CoroutineScope.lunchWithRejection(promise: Promise, block: suspend () -> T) {
    launch {
        try {
            block()
        } catch (e: CancellationException) {
            promise.reject(
                code = "AsyncStorageError",
                message = e.message ?: "Operation cancelled: database connection closed",
                throwable = e,
                userInfo = Arguments.createMap().also {
                    it.putString("type", "DatabaseClosed")
                },
            )
        } catch (e: Exception) {

            var userInfo: WritableMap? = null

            if (e is StorageException) {
                userInfo =
                    Arguments.createMap().also {
                        if (e is StorageException.SqliteException) {
                            it.putString("type", "SqliteException")
                        } else {
                            it.putString("type", "OtherException")
                        }
                    }
            }

            promise.reject(
                code = "AsyncStorageError",
                message = e.message,
                throwable = e,
                userInfo = userInfo,
            )
        }
    }
}
