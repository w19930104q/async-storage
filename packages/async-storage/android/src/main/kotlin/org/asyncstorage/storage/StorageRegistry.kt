package org.asyncstorage.storage

import android.content.Context
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.asyncstorage.shared_storage.SharedStorage
import org.asyncstorage.shared_storage.StorageException

/**
 * StorageRegistry is a singleton responsible for managing and providing access to SharedStorage and
 * RNStorage instances in a thread-safe manner.
 *
 * Supports database upgrades: [upgradeStorage] safely closes old connections (rejecting any pending
 * callbacks with a clear error), creates new connections with the updated schema, and runs
 * availability checks on both old and new connections.
 */
object StorageRegistry {
    private const val TAG = "AsyncStorageRegistry"

    /**
     * Cache for Shared Storages instances. These instances are shared by native and RN
     * implementation.
     */
    private val storages = ConcurrentHashMap<String, SharedStorage>()

    /**
     * Cache for PersistentStorage used by RN module. It uses shared storage singleton instances.
     */
    private val rnStorages = ConcurrentHashMap<String, RNStorage>()

    fun getRNStorage(ctx: Context, name: String): RNStorage =
        rnStorages.computeIfAbsent(name) {
            val storage = storages.getOrPut(name) { SharedStorage(ctx, name) }
            RNStorage(storage, name)
        }

    fun getStorage(ctx: Context, name: String): SharedStorage =
        storages.computeIfAbsent(name) { SharedStorage(ctx, name) }

    /**
     * Upgrades the storage for [name] by safely closing the old database connection and creating
     * a new one. After this call:
     * - All pending callbacks on the old connection are rejected with a clear "database closed"
     *   error.
     * - New writes go exclusively to the new connection.
     * - Both old and new connections each execute one availability check.
     *
     * @return the new [RNStorage] instance wrapping the upgraded database.
     */
    fun upgradeStorage(ctx: Context, name: String): RNStorage {
        val oldStorage = storages.remove(name)
        val oldRNStorage = rnStorages.remove(name)

        // Run availability check on the old connection before closing
        checkAvailability(oldStorage, "old")

        // Close old connections: this cancels pending coroutines and rejects their promises
        oldRNStorage?.close()

        // Run availability check on the old connection after closing (expects closed/failure)
        checkAvailability(oldStorage, "old (post-close)")

        // Create new connections
        val newStorage: SharedStorage = SharedStorage(ctx, name)
        storages[name] = newStorage

        val newRNStorage = RNStorage(newStorage, name)
        rnStorages[name] = newRNStorage

        // Run availability check on the new connection
        checkAvailability(newStorage, "new")

        Log.i(TAG, "Storage '$name' upgraded successfully")
        return newRNStorage
    }

    /**
     * Runs a single availability check against [storage].
     * A simple getKeys() call verifies that the database connection is usable.
     * Failures are logged but never thrown — the check is informational.
     */
    private fun checkAvailability(storage: SharedStorage?, label: String) {
        if (storage == null) {
            Log.i(TAG, "Availability check ($label): no storage instance (null)")
            return
        }
        try {
            runBlocking {
                storage.getKeys()
            }
            Log.i(TAG, "Availability check ($label): OK")
        } catch (e: StorageException) {
            Log.w(TAG, "Availability check ($label): FAILED — ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Availability check ($label): FAILED — ${e.message}")
        }
    }
}
