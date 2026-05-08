import { type Settings, type Trip, tripActualMiles, tripActualMinutes } from "./types";

const HEADERS = [
  "id",
  "date",
  "start_time",
  "end_time",
  "offer_pay",
  "spark_miles",
  "spark_minutes",
  "stops",
  "order_type",
  "estimated_real_miles",
  "actual_miles",
  "actual_minutes",
  "gas_price_per_gallon",
  "gas_cost",
  "cash_after_gas",
  "profit_after_vehicle_cost",
  "decision_score",
  "worth_it",
  "notes",
];

/**
 * Build the CSV string for the given trips. Cost columns are computed at export time using
 * the user's *current* settings — the export always reflects today's assumptions.
 */
export function buildTripsCSV(trips: Trip[], settings: Settings): string {
  const rows: string[] = [];
  rows.push(HEADERS.join(","));

  for (const t of trips) {
    const realMiles = t.shownMiles * 2; // matches default round-trip mode
    const actualMiles = tripActualMiles(t);
    const milesForCost = actualMiles ?? realMiles;
    const gasCost = milesForCost * (settings.gasPricePerGallon / settings.mpg);
    const cashAfterGas = t.pay - gasCost;
    const profit = actualMiles != null ? t.pay - actualMiles * settings.vehicleCostPerMile : null;
    const start = new Date(t.startTimestamp);
    const end = new Date(t.endTimestamp);

    const row = [
      t.id,
      isoDate(start),
      isoTime(start),
      isoTime(end),
      t.pay.toFixed(2),
      t.shownMiles.toFixed(2),
      String(t.shownMinutes),
      String(t.stops),
      t.orderType,
      realMiles.toFixed(2),
      actualMiles == null ? "" : actualMiles.toFixed(2),
      String(tripActualMinutes(t)),
      t.gasPricePerGallon.toFixed(2),
      gasCost.toFixed(2),
      cashAfterGas.toFixed(2),
      profit == null ? "" : profit.toFixed(2),
      String(t.decisionScore),
      t.worthIt ? "yes" : "no",
      t.notes,
    ].map(escape);
    rows.push(row.join(","));
  }

  return rows.join("\n") + "\n";
}

/** Trigger a download in the browser. */
export function downloadCSV(filename: string, csv: string): void {
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  triggerDownload(filename, blob);
}

export function downloadJSON(filename: string, payload: unknown): void {
  const blob = new Blob([JSON.stringify(payload, null, 2)], {
    type: "application/json",
  });
  triggerDownload(filename, blob);
}

function triggerDownload(filename: string, blob: Blob): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  // Need to attach to DOM in some Safari versions before .click() will fire.
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  // Free the blob URL on the next tick so the click event has time to settle.
  setTimeout(() => URL.revokeObjectURL(url), 0);
}

function escape(s: string): string {
  const needsQuoting = s.includes(",") || s.includes('"') || s.includes("\n") || s.includes("\r");
  return needsQuoting ? '"' + s.replace(/"/g, '""') + '"' : s;
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : String(n);
}

function isoDate(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
}

function isoTime(d: Date): string {
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}
