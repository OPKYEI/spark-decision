import {
  type Settings,
  type Trip,
  tripActualMiles,
  tripActualMinutes,
  tripPayPerHour,
} from "./types";

const MIN_TRIPS = 10;
const MIN_TRIPS_PER_TYPE = 3;

export interface OrderTypeRanking {
  orderType: string;
  tripCount: number;
  avgPayPerHour: number;
  avgSafeToSpendPerHour: number;
}

export interface Insights {
  tripCount: number;
  averageMilesMultiplier: number;
  averageExtraMinutes: number;
  averageProfitAfterVehicleCost: number;
  averageSafeToSpendPerHour: number;
  bestOrderType: OrderTypeRanking | null;
  worstOrderType: OrderTypeRanking | null;
}

export function insightsFrom(trips: Trip[], settings: Settings): Insights | null {
  if (trips.length < MIN_TRIPS) return null;

  const milesSamples: number[] = [];
  const minutesSamples: number[] = [];
  const profitSamples: number[] = [];
  const safePerHourSamples: number[] = [];

  for (const t of trips) {
    const actualMiles = tripActualMiles(t);
    const actualMin = tripActualMinutes(t);
    if (actualMiles != null && t.shownMiles > 0 && actualMiles > 0) {
      milesSamples.push(actualMiles / t.shownMiles);
    }
    if (t.shownMinutes > 0) {
      minutesSamples.push(Math.max(actualMin - t.shownMinutes, 0));
    }
    if (actualMiles != null) {
      const profit = t.pay - actualMiles * settings.vehicleCostPerMile;
      profitSamples.push(profit);
      if (actualMin > 0) {
        const tax = settings.taxReserveEnabled
          ? Math.max(profit, 0) * settings.taxReservePercent
          : 0;
        safePerHourSamples.push((profit - tax) / (actualMin / 60));
      }
    }
  }

  // Per-order-type ranking — only types with ≥ MIN_TRIPS_PER_TYPE trips.
  const groups: Record<string, Trip[]> = {};
  for (const t of trips) {
    const key = t.orderType.trim() === "" ? "Delivery" : t.orderType;
    (groups[key] ||= []).push(t);
  }
  const rankings: OrderTypeRanking[] = [];
  for (const [orderType, group] of Object.entries(groups)) {
    if (group.length < MIN_TRIPS_PER_TYPE) continue;
    const pphSamples = group.filter((t) => tripActualMinutes(t) > 0).map(tripPayPerHour);
    const s2sSamples: number[] = [];
    for (const t of group) {
      const am = tripActualMiles(t);
      const mins = tripActualMinutes(t);
      if (am == null || mins <= 0) continue;
      const profit = t.pay - am * settings.vehicleCostPerMile;
      const tax = settings.taxReserveEnabled
        ? Math.max(profit, 0) * settings.taxReservePercent
        : 0;
      s2sSamples.push((profit - tax) / (mins / 60));
    }
    rankings.push({
      orderType,
      tripCount: group.length,
      avgPayPerHour: avg(pphSamples),
      avgSafeToSpendPerHour: avg(s2sSamples),
    });
  }
  rankings.sort((a, b) => b.avgSafeToSpendPerHour - a.avgSafeToSpendPerHour);
  const best = rankings[0] ?? null;
  const worst = rankings.length > 1 ? rankings[rankings.length - 1] : null;

  return {
    tripCount: trips.length,
    averageMilesMultiplier: avg(milesSamples),
    averageExtraMinutes: avg(minutesSamples),
    averageProfitAfterVehicleCost: avg(profitSamples),
    averageSafeToSpendPerHour: avg(safePerHourSamples),
    bestOrderType: best,
    worstOrderType: worst,
  };
}

function avg(xs: number[]): number {
  return xs.length === 0 ? 0 : xs.reduce((a, b) => a + b, 0) / xs.length;
}
