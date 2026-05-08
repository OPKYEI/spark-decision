import { type Settings, type Trip, tripActualMiles, tripActualMinutes } from "./types";

export type StatsPeriod = "day" | "week" | "month";

export const PERIOD_LABELS: Record<StatsPeriod, string> = {
  day: "Today",
  week: "This week",
  month: "This month",
};

export interface MoneySplitStats {
  period: StatsPeriod;
  grossPay: number;
  gasReserve: number;
  carReserve: number;
  taxReserve: number;
  safeToSpend: number;
  actualMiles: number;
  activeMinutes: number;
  completedTrips: number;
}

export function moneySplitFor(
  trips: Trip[],
  period: StatsPeriod,
  settings: Settings,
  now: Date = new Date(),
): MoneySplitStats {
  const inPeriod = trips.filter((t) => isInPeriod(new Date(t.endTimestamp), period, now));
  if (inPeriod.length === 0) {
    return {
      period,
      grossPay: 0,
      gasReserve: 0,
      carReserve: 0,
      taxReserve: 0,
      safeToSpend: 0,
      actualMiles: 0,
      activeMinutes: 0,
      completedTrips: 0,
    };
  }

  const gross = inPeriod.reduce((s, t) => s + t.pay, 0);
  const miles = inPeriod.reduce((s, t) => s + (tripActualMiles(t) ?? 0), 0);
  const gas = miles * (settings.gasPricePerGallon / settings.mpg);
  const totalVehicle = miles * settings.vehicleCostPerMile;
  const car = Math.max(totalVehicle - gas, 0);
  const profit = gross - totalVehicle;
  const tax = settings.taxReserveEnabled ? Math.max(profit * settings.taxReservePercent, 0) : 0;
  const safe = profit - tax;
  const activeMin = inPeriod.reduce((s, t) => s + tripActualMinutes(t), 0);

  return {
    period,
    grossPay: gross,
    gasReserve: gas,
    carReserve: car,
    taxReserve: tax,
    safeToSpend: safe,
    actualMiles: miles,
    activeMinutes: activeMin,
    completedTrips: inPeriod.length,
  };
}

/** Same calendar day / ISO week / month as `now`. */
function isInPeriod(d: Date, period: StatsPeriod, now: Date): boolean {
  switch (period) {
    case "day":
      return sameDay(d, now);
    case "week":
      return sameWeek(d, now);
    case "month":
      return d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth();
  }
}

function sameDay(a: Date, b: Date): boolean {
  return (
    a.getFullYear() === b.getFullYear() &&
    a.getMonth() === b.getMonth() &&
    a.getDate() === b.getDate()
  );
}

function sameWeek(a: Date, b: Date): boolean {
  const startOfWeek = (d: Date): Date => {
    const copy = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    // Match Monday-start weeks (ISO-ish) by rolling Sunday back to the previous Monday.
    const dow = (copy.getDay() + 6) % 7; // Mon=0..Sun=6
    copy.setDate(copy.getDate() - dow);
    return copy;
  };
  const sa = startOfWeek(a);
  const sb = startOfWeek(b);
  return sa.getTime() === sb.getTime();
}
