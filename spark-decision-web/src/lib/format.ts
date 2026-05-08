// Money / time / number formatting, mirrored from Android Format.kt + iOS Fmt.swift.

export const money = (x: number): string =>
  `$${(Math.round(x * 100) / 100).toFixed(2)}`;

export const rate = (x: number): string => `${money(x)}/hr`;

export const miles = (x: number): string => `${x.toFixed(1)} mi`;

export const minutes = (x: number): string => `${Math.round(x)} min`;

export const stops = (x: number): string => (x === 1 ? "1 stop" : `${x} stops`);

export const moneyOrDash = (x: number, valid: boolean): string =>
  valid ? money(x) : "--";
export const rateOrDash = (x: number, valid: boolean): string =>
  valid ? rate(x) : "--";

/** Trim trailing zeros so 0.7250000238 displays as 0.725 but 26.0 stays 26.0 and 4.75 stays 4.75. */
export function trimNumber(x: number, maxFractionDigits = 3): string {
  const rounded = x.toFixed(maxFractionDigits);
  let trimmed = rounded;
  while (trimmed.endsWith("0")) trimmed = trimmed.slice(0, -1);
  if (trimmed.endsWith(".")) trimmed = trimmed.slice(0, -1);
  return trimmed === "" || trimmed === "-" ? "0" : trimmed;
}

export function formatActive(min: number): string {
  if (min < 60) return `${min} min`;
  const h = Math.floor(min / 60);
  const m = min % 60;
  return m === 0 ? `${h} hr` : `${h}h ${m}m`;
}
