import { AsyncStorageError } from "../AsyncStorageError";
import registry from "./IndexedDBConnectionRegistry";

class IndexedDBStorage {
  constructor(private dbName: string) {}

  /** Atomically reads values for the given keys within a single readonly transaction. */
  getValues = async (
    keys: string[]
  ): Promise<{ key: string; value: string | null }[]> => {
    try {
      const db = await this.db();
      const tx = db.transaction(registry.TableName, "readonly");
      const store = tx.objectStore(registry.TableName);

      const result = await Promise.all(
        keys.map(async (key) => {
          const entry = await store.get(key);
          return { key, value: entry ?? null };
        })
      );

      await tx.done;
      return result;
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  /**
   * Atomically writes multiple key-value pairs within a single readwrite transaction.
   * All puts are queued synchronously before any await yields, ensuring they share
   * the same IndexedDB transaction. If any write fails, the entire batch is rolled back.
   */
  setValues = async (
    values: { key: string; value: string | null }[]
  ): Promise<{ key: string; value: string | null }[]> => {
    try {
      const db = await this.db();
      const result: { key: string; value: string | null }[] = new Array(values.length);
      const tx = db.transaction(registry.TableName, "readwrite");
      const store = tx.objectStore(registry.TableName);

      // Queue every put request synchronously (no await inside map) so that
      // all writes are registered inside the same transaction before the
      // first microtask boundary, preventing premature auto-commit.
      const putPromises = values.map((entry, index) =>
        store.put(entry.value, entry.key).then(() => {
          result[index] = { key: entry.key, value: entry.value };
        })
      );

      await Promise.all(putPromises);
      await tx.done;
      return result;
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  /** Atomically removes multiple keys within a single readwrite transaction. */
  removeValues = async (keys: string[]): Promise<void> => {
    try {
      const db = await this.db();
      const tx = db.transaction(registry.TableName, "readwrite");
      const store = tx.objectStore(registry.TableName);

      const deletePromises = keys.map((key) => store.delete(key));
      await Promise.all(deletePromises);
      await tx.done;
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  /** Clears all entries from storage. */
  clearStorage = async (): Promise<void> => {
    try {
      const db = await this.db();
      await db.clear(registry.TableName);
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  /** Returns all keys currently in storage. */
  getKeys = async (): Promise<string[]> => {
    try {
      const db = await this.db();
      return await db.getAllKeys(registry.TableName);
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  private db = () => registry.getOrCreate(this.dbName);

  private createError(e: any): AsyncStorageError {
    if (e instanceof AsyncStorageError) {
      return e;
    }
    return AsyncStorageError.jsError(
      e?.message ?? `IndexedDB error: ${e}`,
      AsyncStorageError.Type.WebStorageError
    );
  }
}

export default IndexedDBStorage;
