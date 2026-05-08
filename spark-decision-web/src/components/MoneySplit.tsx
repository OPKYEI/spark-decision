import { money } from "../lib/format";
import type { Allocation } from "../lib/types";

const SWATCHES = {
  gas: "var(--warn-bg)",
  car: "var(--review-bg)",
  tax: "var(--reject-bg)",
  safe: "var(--primary-container)",
};

interface AllocationBarProps {
  allocation: Allocation;
}

/**
 * Compact horizontal stacked-bar visualization. Each segment is sized in proportion to its
 * dollar value relative to gross pay; tiny segments get a 2% floor so they stay visible.
 */
export function AllocationBar({ allocation }: AllocationBarProps) {
  const segments = buildSegments(allocation);
  if (segments.length === 0) return null;
  const gross = Math.max(allocation.grossPay, 0.01);
  const raw = segments.map((s) => Math.min(Math.max(s.value / gross, 0), 1));
  const floored = raw.map((w) => Math.max(w, 0.02));
  const total = floored.reduce((a, b) => a + b, 0);
  const weights = floored.map((w) => w / total);

  return (
    <div className="alloc-bar" aria-hidden>
      {segments.map((seg, i) => (
        <div
          key={seg.label}
          style={{
            width: `${weights[i] * 100}%`,
            background: seg.fill,
          }}
        />
      ))}
    </div>
  );
}

interface AllocationBlockProps {
  allocation: Allocation;
  /** When true, the heading text is suppressed — useful inside a card that already has one. */
  bare?: boolean;
}

/** Full "Where this payout should go" block — bar + per-bucket lines. */
export function AllocationBlock({ allocation, bare = false }: AllocationBlockProps) {
  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
      {!bare && <span className="label">Where this payout should go</span>}
      <AllocationBar allocation={allocation} />
      <AllocationLine label="Gas reserve" value={allocation.gasReserve} swatch={SWATCHES.gas} />
      <AllocationLine label="Car maintenance reserve" value={allocation.carReserve} swatch={SWATCHES.car} />
      {allocation.taxReserve > 0 && (
        <AllocationLine label="Tax reserve" value={allocation.taxReserve} swatch={SWATCHES.tax} />
      )}
      <AllocationLine
        label="Safe-to-spend profit"
        value={allocation.safeToSpendProfit}
        swatch={SWATCHES.safe}
        emphasize
      />
    </div>
  );
}

function AllocationLine({
  label,
  value,
  swatch,
  emphasize = false,
}: {
  label: string;
  value: number;
  swatch: string;
  emphasize?: boolean;
}) {
  return (
    <div className={`alloc-line${emphasize ? " emph" : ""}`}>
      <span className="alloc-swatch" style={{ background: swatch }} />
      <span className="label">{label}</span>
      <span className="value">{money(value)}</span>
    </div>
  );
}

interface Segment {
  label: string;
  value: number;
  fill: string;
}

function buildSegments(a: Allocation): Segment[] {
  const out: Segment[] = [];
  const gas = Math.max(a.gasReserve, 0);
  const car = Math.max(a.carReserve, 0);
  const tax = Math.max(a.taxReserve, 0);
  const safe = Math.max(a.safeToSpendProfit, 0);
  if (gas > 0) out.push({ label: "Gas", value: gas, fill: SWATCHES.gas });
  if (car > 0) out.push({ label: "Car", value: car, fill: SWATCHES.car });
  if (tax > 0) out.push({ label: "Tax", value: tax, fill: SWATCHES.tax });
  if (safe > 0) out.push({ label: "Safe", value: safe, fill: SWATCHES.safe });
  if (a.safeToSpendProfit < 0) {
    out.push({ label: "Loss", value: -a.safeToSpendProfit, fill: SWATCHES.tax });
  }
  return out;
}
