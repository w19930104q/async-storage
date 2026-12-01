import type { AsyncStorage } from "@react-native-async-storage/async-storage";

class AsyncStorageMemoryImpl implements AsyncStorage {
  private store = new Map<string, string>();

  getItem = async (key: string): Promise<string | null> => {
    return this.store.get(key) ?? null;
  };

  setItem = async (key: string, value: string): Promise<void> => {
    this.store.set(key, value);
  };

  mergeItem = async (key: string, value: string): Promise<void> => {
    const old = this.store.get(key) ?? null;
    this.store.set(key, mergeJson(old, value) ?? "");
  };

  removeItem = async (key: string): Promise<void> => {
    this.store.delete(key);
  };

  getMany = async (keys: string[]): Promise<Record<string, string | null>> => {
    return keys.reduce<Record<string, string | null>>((result, key) => {
      result[key] = this.store.get(key) ?? null;
      return result;
    }, {});
  };

  setMany = async (entries: Record<string, string>): Promise<void> => {
    for (const [key, value] of Object.entries(entries)) {
      this.store.set(key, value);
    }
  };

  mergeMany = async (entries: Record<string, string>): Promise<void> => {
    for (const [key, value] of Object.entries(entries)) {
      const old = this.store.get(key) ?? null;
      this.store.set(key, mergeJson(old, value) ?? "");
    }
  };

  removeMany = async (keys: string[]): Promise<void> => {
    for (const key of keys) {
      this.store.delete(key);
    }
  };

  getAllKeys = async (): Promise<string[]> => {
    return Array.from(this.store.keys());
  };

  clear = async (): Promise<void> => {
    this.store.clear();
  };
}

const inMemoryDbRegistry = new Map<string, AsyncStorage>();

export function createAsyncStorage(databaseName: string): AsyncStorage {
  if (!inMemoryDbRegistry.has(databaseName)) {
    inMemoryDbRegistry.set(databaseName, new AsyncStorageMemoryImpl());
  }
  return inMemoryDbRegistry.get(databaseName)!;
}

export function clearAllMockStorages(): void {
  for (const storage of inMemoryDbRegistry.values()) {
    void storage.clear();
  }
  inMemoryDbRegistry.clear();
  inMemoryDbRegistry.set("legacy", legacyStorage);
}

const legacyStorage = createAsyncStorage("legacy");
export default legacyStorage;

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
    return JSON.stringify(
      deepMerge(
        oldObj as Record<string, unknown>,
        newObj as Record<string, unknown>
      )
    );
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
    if (isPlainObject(oldVal) && isPlainObject(newVal)) {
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
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
