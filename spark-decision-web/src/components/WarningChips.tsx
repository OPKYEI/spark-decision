import type {
  Decision,
  OcrStatus,
  OfferInput,
  OfferMetrics,
  OfferValidity,
} from "../lib/types";

interface WarningChipsProps {
  input: OfferInput;
  metrics: OfferMetrics;
  validity: OfferValidity;
  decision: Decision;
  ocrStatus: OcrStatus;
  isBest: boolean;
}

type ChipKind = "good" | "warn" | "neutral";

interface Chip {
  label: string;
  kind: ChipKind;
}

const GOOD = new Set(["Best value", "Good $/mile"]);
const WARN = new Set([
  "Needs OCR review",
  "Missing miles",
  "Missing minutes",
  "Low $/mile",
  "Low profit",
  "High miles",
  "Long route",
  "Check OCR",
]);

export function WarningChips(props: WarningChipsProps) {
  const chips = build(props);
  if (chips.length === 0) return null;
  return (
    <div className="chip-row">
      {chips.map((c) => (
        <span
          key={c.label}
          className={`chip ${c.kind === "good" ? "good" : c.kind === "warn" ? "warn" : ""}`}
        >
          {c.label}
        </span>
      ))}
    </div>
  );
}

function build({
  input,
  metrics,
  validity,
  decision,
  ocrStatus,
  isBest,
}: WarningChipsProps): Chip[] {
  if (!validity.isValid) {
    const out: Chip[] = [{ label: "Needs OCR review", kind: "warn" }];
    if (validity.missing.includes("miles")) out.push({ label: "Missing miles", kind: "warn" });
    if (validity.missing.includes("minutes")) out.push({ label: "Missing minutes", kind: "warn" });
    return out;
  }
  const labels: string[] = [];
  if (ocrStatus === "CHECK_OCR") labels.push("Check OCR");
  if (isBest && decision === "ACCEPT") labels.push("Best value");
  if (metrics.payPerMile >= 1.5) labels.push("Good $/mile");
  if (metrics.payPerMile > 0 && metrics.payPerMile <= 1 && input.pay > 0) labels.push("Low $/mile");
  if (metrics.conservativeProfit < 5 && metrics.conservativeProfit >= 0) labels.push("Low profit");
  if (metrics.realMiles > 25) labels.push("High miles");
  else if (metrics.realMiles > 15) labels.push("Long route");
  if (input.shopping) labels.push("Shopping");
  if (input.heavy) labels.push("Heavy");
  if (input.apartment) labels.push("Apartment");
  if (input.badWeather) labels.push("Bad weather");
  return labels.slice(0, 6).map((l) => ({
    label: l,
    kind: GOOD.has(l) ? "good" : WARN.has(l) ? "warn" : "neutral",
  }));
}
