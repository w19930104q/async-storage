import { AsyncStorageError } from "../AsyncStorageError";
import registry from "./IndexedDBConnectionRegistry";

class IndexedDBStorage {
  constructor(private dbName: string) {}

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

  setValues = async (
    values: { key: string; value: string | null }[]
  ): Promise<{ key: string; value: string | null }[]> => {
    try {
      const db = await this.db();
      const tx = db.transaction(registry.TableName, "readwrite");
      const store = tx.objectStore(registry.TableName);

      const result = await Promise.all(
        values.map(async (entry) => {
          await store.put(entry.value, entry.key);
          return { key: entry.key, value: entry.value };
        })
      );

      await tx.done;
      return result;
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  removeValues = async (keys: string[]): Promise<void> => {
    try {
      const db = await this.db();
      const tx = db.transaction(registry.TableName, "readwrite");
      const store = tx.objectStore(registry.TableName);

      await Promise.all(
        keys.map(async (key) => {
          await store.delete(key);
        })
      );
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  mergeValues = async (
    values: { key: string; value: string | null }[]
  ): Promise<{ key: string; value: string | null }[]> => {
    try {
      const db = await this.db();
      const tx = db.transaction(registry.TableName, "readwrite");
      const store = tx.objectStore(registry.TableName);

      const keys = values.map((v) => v.key);
      const oldEntries = await Promise.all(
        keys.map(async (key) => {
          const existing = await store.get(key);
          return { key, value: existing ?? null };
        })
      );
      const oldLookup = new Map(
        oldEntries.map((e) => [e.key, e.value])
      );

      const result = await Promise.all(
        values.map(async (entry) => {
          const oldValue = oldLookup.get(entry.key);
          const mergedValue = mergeJson(oldValue ?? null, entry.value);
          await store.put(mergedValue, entry.key);
          return { key: entry.key, value: mergedValue };
        })
      );

      await tx.done;
      return result;
    } catch (e: any) {
      throw this.createError(e);
    }
  };

  clearStorage = async (): Promise<void> => {
    try {
      const db = await this.db();
      await db.clear(registry.TableName);
    } catch (e: any) {
      throw this.createError(e);
    }
  };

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

function mergeJson(
  oldValue: string | null,
  newValue: string | null
): string | null {
  if (oldValue === null) return newValue;
  if (newValue === null) return null;
  try {
    const oldObj = JSON.parse(oldValue);
    const newObj = JSON.parse(newValue);
    if (
      typeof oldObj !== "object" ||
      oldObj === null ||
      Array.isArray(oldObj) ||
      typeof newObj !== "object" ||
      newObj === null ||
      Array.isArray(newObj)
    ) {
      return newValue;
    }
    return JSON.stringify(deepMerge(oldObj as Record<string, unknown>, newObj as Record<string, unknown>));
  } catch {
    return newValue;
  }
}

function deepMerge(
  oldObj: Record<string, unknown>,
  newObj: Record<string, unknown>
): Record<string, unknown> {
  const result: Record<string, unknown> = { ...oldObj };
  for (const key of Object.keys(newObj)) {
    const oldVal = result[key];
    const newVal = newObj[key];
    if (
      isPlainObject(oldVal) &&
      isPlainObject(newVal)
    ) {
      result[key] = deepMerge(
        oldVal as Record<string, unknown>,
        newVal as Record<string, unknown>
      );
    } else {
      result[key] = newVal;
    }
  }
  return result;
}

function isPlainObject(value: unknown): boolean {
  return (
    typeof value === "object" &&
    value !== null &&
    !Array.isArray(value)
  );
}

export default IndexedDBStorage;
