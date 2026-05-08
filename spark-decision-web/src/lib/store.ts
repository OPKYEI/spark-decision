import { create } from "zustand";
import { calibrationFrom } from "./calibration";
import * as storage from "./storage";
import {
  type ActiveTrip,
  type Calibration,
  DEFAULT_SETTINGS,
  NO_CALIBRATION,
  type Settings,
  type Trip,
} from "./types";

interface StoreState {
  hydrated: boolean;
  settings: Settings;
  trips: Trip[];
  activeTrip: ActiveTrip | null;
  calibration: Calibration;

  hydrate: () => Promise<void>;
  updateSettings: (patch: Partial<Settings>) => void;
  resetSettings: () => void;
  saveTrip: (trip: Trip) => Promise<void>;
  deleteTrip: (id: string) => Promise<void>;
  startActive: (trip: ActiveTrip) => void;
  setActiveOdometerStart: (value: number | null) => void;
  clearActive: () => void;
  reloadTrips: () => Promise<void>;
}

export const useAppStore = create<StoreState>((set, get) => ({
  hydrated: false,
  settings: { ...DEFAULT_SETTINGS },
  trips: [],
  activeTrip: null,
  calibration: NO_CALIBRATION,

  async hydrate() {
    const settings = storage.loadSettings();
    const trips = await storage.loadTrips();
    const activeTrip = storage.loadActiveTrip();
    set({
      hydrated: true,
      settings,
      trips,
      activeTrip,
      calibration: calibrationFrom(trips),
    });
  },

  updateSettings(patch) {
    const next: Settings = { ...get().settings, ...patch };
    storage.saveSettings(next);
    set({ settings: next });
  },

  resetSettings() {
    const next: Settings = { ...DEFAULT_SETTINGS };
    storage.saveSettings(next);
    set({ settings: next });
  },

  async saveTrip(trip) {
    await storage.saveTrip(trip);
    const trips = await storage.loadTrips();
    set({ trips, calibration: calibrationFrom(trips) });
  },

  async deleteTrip(id) {
    await storage.deleteTrip(id);
    const trips = await storage.loadTrips();
    set({ trips, calibration: calibrationFrom(trips) });
  },

  startActive(trip) {
    storage.saveActiveTrip(trip);
    set({ activeTrip: trip });
  },

  setActiveOdometerStart(value) {
    const current = get().activeTrip;
    if (!current) return;
    const next: ActiveTrip = { ...current, odometerStart: value };
    storage.saveActiveTrip(next);
    set({ activeTrip: next });
  },

  clearActive() {
    storage.saveActiveTrip(null);
    set({ activeTrip: null });
  },

  async reloadTrips() {
    const trips = await storage.loadTrips();
    set({ trips, calibration: calibrationFrom(trips) });
  },
}));
