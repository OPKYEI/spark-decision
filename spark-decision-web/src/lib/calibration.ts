import {
  type Calibration,
  MIN_TRIPS_FOR_CALIBRATION,
  NO_CALIBRATION,
  type Trip,
  tripActualMiles,
  tripActualMinutes,
} from "./types";

/**
 * Derive learned calibration values from the trip log.
 *
 * - milesMultiplier = mean(actualMiles / shownMiles), clamped ≥ 1.
 * - extraMinutes = mean(actualMinutes − shownMinutes), clamped ≥ 0.
 *
 * Returns NO_CALIBRATION until at least 10 trips qualify; below that the sample is too
 * small to trust over a hard-coded default.
 */
export function calibrationFrom(trips: Trip[]): Calibration {
  const milesSamples: number[] = [];
  const minutesSamples: number[] = [];

  for (const t of trips) {
    const actualMiles = tripActualMiles(t);
    if (actualMiles != null && t.shownMiles > 0 && actualMiles > 0) {
      milesSamples.push(actualMiles / t.shownMiles);
    }
    if (t.shownMinutes > 0) {
      minutesSamples.push(Math.max(tripActualMinutes(t) - t.shownMinutes, 0));
    }
  }

  const sample = Math.min(milesSamples.length, minutesSamples.length);
  if (sample < MIN_TRIPS_FOR_CALIBRATION) return NO_CALIBRATION;

  const multiplier = Math.max(average(milesSamples), 1);
  const extraMinutes = Math.max(Math.round(average(minutesSamples)), 0);
  return { milesMultiplier: multiplier, extraMinutes, sampleSize: sample };
}

function average(xs: number[]): number {
  if (xs.length === 0) return 0;
  let total = 0;
  for (const x of xs) total += x;
  return total / xs.length;
}
