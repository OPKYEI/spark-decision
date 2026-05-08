import { type IDBPDatabase, openDB } from "idb";
import {
  type ActiveTrip,
  DEFAULT_SETTINGS,
  type Settings,
  type Trip,
} from "./types";

const DB_NAME = "spark-decision";
const DB_VERSION = 1;
const TRIP_STORE = "trips";

const SETTINGS_KEY = "spark-decision/settings/v1";
const ACTIVE_TRIP_KEY = "spark-decision/active-trip/v1";

let dbPromise: Promise<IDBPDatabase> | null = null;

function db(): Promise<IDBPDatabase> {
  if (!dbPromise) {
    dbPromise = openDB(DB_NAME, DB_VERSION, {
      upgrade(database) {
        if (!database.objectStoreNames.contains(TRIP_STORE)) {
          database.createObjectStore(TRIP_STORE, { keyPath: "id" });
        }
      },
    });
  }
  return dbPromise;
}

// ----- Trips (IndexedDB) -----

export async function loadTrips(): Promise<Trip[]> {
  const all = await (await db()).getAll(TRIP_STORE) as Trip[];
  // Newest end-time first.
  return all.sort((a, b) => b.endTimestamp - a.endTimestamp);
}

export async function saveTrip(trip: Trip): Promise<void> {
  await (await db()).put(TRIP_STORE, trip);
}

export async function deleteTrip(id: string): Promise<void> {
  await (await db()).delete(TRIP_STORE, id);
}

export async function clearTrips(): Promise<void> {
  await (await db()).clear(TRIP_STORE);
}

// ----- Settings (localStorage) -----

export function loadSettings(): Settings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { ...DEFAULT_SETTINGS };
    const parsed = JSON.parse(raw) as Partial<Settings>;
    // Merge with defaults so newly-added fields don't crash on legacy stored payloads.
    return { ...DEFAULT_SETTINGS, ...parsed };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

export function saveSettings(s: Settings): void {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(s));
  } catch {
    /* quota exceeded — settings are tiny so this is not expected; ignore */
  }
}

// ----- Active trip (localStorage) -----

export function loadActiveTrip(): ActiveTrip | null {
  try {
    const raw = localStorage.getItem(ACTIVE_TRIP_KEY);
    return raw ? (JSON.parse(raw) as ActiveTrip) : null;
  } catch {
    return null;
  }
}

export function saveActiveTrip(trip: ActiveTrip | null): void {
  try {
    if (trip == null) localStorage.removeItem(ACTIVE_TRIP_KEY);
    else localStorage.setItem(ACTIVE_TRIP_KEY, JSON.stringify(trip));
  } catch {
    /* ignore */
  }
}

// ----- Backup (JSON dump / restore of trips + settings) -----

export interface BackupPayload {
  version: 1;
  exportedAt: number;
  settings: Settings;
  trips: Trip[];
}

export async function buildBackup(): Promise<BackupPayload> {
  const [settings, trips] = [loadSettings(), await loadTrips()];
  return { version: 1, exportedAt: Date.now(), settings, trips };
}

export async function restoreBackup(payload: BackupPayload): Promise<void> {
  if (payload.version !== 1) {
    throw new Error(`Unsupported backup version: ${String(payload.version)}`);
  }
  saveSettings({ ...DEFAULT_SETTINGS, ...payload.settings });
  // Replace trips wholesale — restore semantics, not merge.
  const handle = await db();
  const tx = handle.transaction(TRIP_STORE, "readwrite");
  await tx.store.clear();
  for (const t of payload.trips) await tx.store.put(t);
  await tx.done;
}
