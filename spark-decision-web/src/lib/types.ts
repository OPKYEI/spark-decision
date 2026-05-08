// Core types — direct port of the Android/iOS domain so behavior stays identical.

export interface Settings {
  gasPricePerGallon: number;
  mpg: number;
  vehicleCostPerMile: number;
  defaultExtraShoppingMinutes: number;
  defaultRoundTrip: boolean;
  taxReserveEnabled: boolean;
  taxReservePercent: number; // 0..1
  useLearnedCalibration: boolean;
}

export const DEFAULT_SETTINGS: Settings = {
  gasPricePerGallon: 4.75,
  mpg: 26,
  vehicleCostPerMile: 0.725,
  defaultExtraShoppingMinutes: 15,
  defaultRoundTrip: true,
  taxReserveEnabled: false,
  taxReservePercent: 0.2,
  useLearnedCalibration: false,
};

export interface OfferInput {
  pay: number;
  stops: number;
  sparkMiles: number;
  sparkMinutes: number;
  extraMinutes: number;
  orderType: string;
  shopping: boolean;
  heavy: boolean;
  apartment: boolean;
  badWeather: boolean;
  roundTrip: boolean;
}

export const EMPTY_OFFER_INPUT: OfferInput = {
  pay: 0,
  stops: 1,
  sparkMiles: 0,
  sparkMinutes: 0,
  extraMinutes: 0,
  orderType: "",
  shopping: false,
  heavy: false,
  apartment: false,
  badWeather: false,
  roundTrip: true,
};

export type Decision = "ACCEPT" | "MAYBE" | "REJECT" | "NEEDS_REVIEW";

export type OcrStatus = "OK" | "CHECK_OCR" | "NEEDS_REVIEW";

export interface OfferValidity {
  missing: string[];
  isValid: boolean;
}

export interface OfferMetrics {
  realMiles: number;
  totalMinutes: number;
  payPerMile: number;
  payPerHour: number;
  gasCost: number;
  gasProfit: number;
  conservativeVehicleCost: number;
  conservativeProfit: number;
  cashAfterGas: number;

  gasReserve: number;
  totalVehicleReserve: number;
  carReserve: number;

  hasFullRoute: boolean;
}

export interface ScoreResult {
  score: number;
  decision: Decision;
  reason: string;
  explanation: string;
  notes: string[];
}

export interface Allocation {
  grossPay: number;
  gasReserve: number;
  carReserve: number;
  taxReserve: number;
  safeToSpendProfit: number;
}

export interface Calibration {
  milesMultiplier: number;
  extraMinutes: number;
  sampleSize: number;
}

export const NO_CALIBRATION: Calibration = {
  milesMultiplier: 0,
  extraMinutes: 0,
  sampleSize: 0,
};

export const MIN_TRIPS_FOR_CALIBRATION = 10;

export function calibrationHasData(c: Calibration): boolean {
  return c.sampleSize >= MIN_TRIPS_FOR_CALIBRATION && c.milesMultiplier > 0;
}

/** Persisted offer line in the batch screen. String-backed so empty inputs render correctly. */
export interface OfferEntry {
  id: string; // crypto.randomUUID
  pay: string;
  stops: string;
  sparkMiles: string;
  sparkMinutes: string;
  extraMinutes: string;
  orderType: string;
  shopping: boolean;
  heavy: boolean;
  apartment: boolean;
  badWeather: boolean;
  roundTrip: boolean;
}

export function newOfferEntry(settings: Settings): OfferEntry {
  return {
    id: crypto.randomUUID(),
    pay: "",
    stops: "1",
    sparkMiles: "",
    sparkMinutes: "",
    extraMinutes: String(settings.defaultExtraShoppingMinutes),
    orderType: "",
    shopping: false,
    heavy: false,
    apartment: false,
    badWeather: false,
    roundTrip: settings.defaultRoundTrip,
  };
}

export function entryToInput(e: OfferEntry): OfferInput {
  const num = (s: string): number => {
    const n = parseFloat(s);
    return Number.isFinite(n) ? n : 0;
  };
  const int = (s: string): number => {
    const n = parseInt(s, 10);
    return Number.isFinite(n) ? n : 0;
  };
  return {
    pay: num(e.pay),
    stops: int(e.stops) || 1,
    sparkMiles: num(e.sparkMiles),
    sparkMinutes: int(e.sparkMinutes),
    extraMinutes: int(e.extraMinutes),
    orderType: e.orderType,
    shopping: e.shopping,
    heavy: e.heavy,
    apartment: e.apartment,
    badWeather: e.badWeather,
    roundTrip: e.roundTrip,
  };
}

/** What Spark showed at offer time + what the trip actually became. Persisted in IndexedDB. */
export interface Trip {
  id: string;
  pay: number;
  shownMiles: number;
  shownMinutes: number;
  stops: number;
  orderType: string;
  startTimestamp: number; // epoch ms
  endTimestamp: number;
  odometerStart: number | null;
  odometerEnd: number | null;
  gasPricePerGallon: number;
  decisionScore: number;
  worthIt: boolean;
  notes: string;
}

export function tripActualMinutes(t: Trip): number {
  return Math.max(Math.floor((t.endTimestamp - t.startTimestamp) / 60000), 0);
}

export function tripActualMiles(t: Trip): number | null {
  if (t.odometerStart != null && t.odometerEnd != null && t.odometerEnd >= t.odometerStart) {
    return t.odometerEnd - t.odometerStart;
  }
  return null;
}

export function tripPayPerHour(t: Trip): number {
  const m = tripActualMinutes(t);
  return m > 0 ? t.pay / (m / 60) : 0;
}

export interface ActiveTrip {
  pay: number;
  shownMiles: number;
  shownMinutes: number;
  stops: number;
  orderType: string;
  decisionScore: number;
  startTimestamp: number;
  odometerStart: number | null;
}
