import {
  miles as fmtMiles,
  minutes as fmtMinutes,
  money,
  moneyOrDash,
  rateOrDash,
  stops as fmtStops,
} from "../lib/format";
import type {
  Allocation,
  Decision,
  OcrStatus,
  OfferEntry,
  OfferInput,
  OfferMetrics,
  OfferValidity,
  ScoreResult,
} from "../lib/types";
import { AllocationBlock } from "./MoneySplit";
import { OfferEditor } from "./OfferEditor";
import { BestBadge, DecisionPill } from "./Pill";
import { WarningChips } from "./WarningChips";

// ====================================================================
// ReviewCard — used during the Review phase. Always editable.
// ====================================================================

interface ReviewCardProps {
  index: number;
  entry: OfferEntry;
  validity: OfferValidity;
  onChange: (next: OfferEntry) => void;
  onDelete: () => void;
  onDuplicate: () => void;
}

export function ReviewCard({
  index,
  entry,
  validity,
  onChange,
  onDelete,
  onDuplicate,
}: ReviewCardProps) {
  const pay = parseFloat(entry.pay);
  return (
    <div className="card">
      <div className="row-between">
        <div style={{ display: "flex", alignItems: "baseline", gap: 8, flexWrap: "wrap" }}>
          <strong style={{ fontSize: 17 }}>Offer {index + 1}</strong>
          {Number.isFinite(pay) && pay > 0 && (
            <span style={{ color: "var(--on-muted)" }}>· {money(pay)}</span>
          )}
          {entry.orderType && (
            <span style={{ color: "var(--on-muted)", fontSize: 14 }}>· {entry.orderType}</span>
          )}
        </div>
        <div className="btn-row" style={{ flexShrink: 0 }}>
          <button className="icon-btn" aria-label="Duplicate" onClick={onDuplicate}>⎘</button>
          <button className="icon-btn" aria-label="Delete" onClick={onDelete}>🗑</button>
        </div>
      </div>

      {!validity.isValid && (
        <div className="chip warn" style={{ alignSelf: "flex-start" }}>
          Needs review · missing {validity.missing.join(", ")}
        </div>
      )}

      <OfferEditor entry={entry} onChange={onChange} />
    </div>
  );
}

// ====================================================================
// RankedCard — compact card after ranking.
// ====================================================================

interface RankedCardProps {
  rank: number;
  isBest: boolean;
  entry: OfferEntry;
  input: OfferInput;
  metrics: OfferMetrics;
  score: ScoreResult;
  validity: OfferValidity;
  ocrStatus: OcrStatus;
  allocation: Allocation;
  onEdit: () => void;
  onStartTrip: () => void;
  onDelete: () => void;
  onChange: (next: OfferEntry) => void;
}

export function RankedCard(props: RankedCardProps) {
  const {
    rank, isBest, entry, input, metrics, score, validity, ocrStatus, allocation,
    onEdit, onStartTrip, onDelete, onChange,
  } = props;
  const valid = validity.isValid;
  const pay = parseFloat(entry.pay) || 0;
  const extraMin = parseInt(entry.extraMinutes, 10) || 0;

  return (
    <div className={`card${isBest ? " best" : ""}`}>
      <div className="row-between">
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <strong style={{ fontSize: 22 }}>{valid ? `#${rank}` : "—"}</strong>
          {isBest && <BestBadge />}
        </div>
        <DecisionPill decision={score.decision} />
      </div>

      <div className="headline-money">{pay > 0 ? money(pay) : "--"}</div>

      <RouteLine
        label="Spark route"
        miles={parseFloat(entry.sparkMiles) || 0}
        minutes={parseInt(entry.sparkMinutes, 10) || 0}
        stops={parseInt(entry.stops, 10) || 0}
        showStops
        valid={!validity.missing.includes("miles") && !validity.missing.includes("minutes")}
      />
      {valid && (
        <RouteLine
          label="Estimated real"
          miles={metrics.realMiles}
          minutes={metrics.totalMinutes}
          stops={0}
          showStops={false}
          valid
        />
      )}
      {valid && extraMin > 0 && (
        <span className="label">Includes +{extraMin} min shopping/wait</span>
      )}

      <div style={{ color: "var(--on-muted)", fontSize: 14 }}>{score.reason}</div>

      <div className="divider" />

      <div className="metrics-grid">
        <Metric label="$ / mile" value={moneyOrDash(metrics.payPerMile, valid)} />
        <Metric label="$ / hour" value={rateOrDash(metrics.payPerHour, valid)} />
        <Metric label="Cash after gas" value={moneyOrDash(metrics.cashAfterGas, valid)} />
        <Metric
          label="Profit after vehicle cost"
          value={moneyOrDash(metrics.conservativeProfit, valid)}
        />
      </div>

      {valid && (
        <>
          <div className="divider" />
          <AllocationBlock allocation={allocation} />
        </>
      )}

      <WarningChips
        input={input}
        metrics={metrics}
        validity={validity}
        decision={score.decision}
        ocrStatus={ocrStatus}
        isBest={isBest}
      />

      {valid && <QuickAdjustRow entry={entry} onChange={onChange} />}

      <ActionRow
        decision={score.decision}
        isBest={isBest}
        valid={valid}
        onStartTrip={onStartTrip}
        onEdit={onEdit}
        onDelete={onDelete}
      />
    </div>
  );
}

function Metric({ label, value }: { label: string; value: string }) {
  return (
    <div className="metric">
      <span className="label">{label}</span>
      <span className="value">{value}</span>
    </div>
  );
}

function RouteLine({
  label,
  miles,
  minutes,
  stops,
  showStops,
  valid,
}: {
  label: string;
  miles: number;
  minutes: number;
  stops: number;
  showStops: boolean;
  valid: boolean;
}) {
  const parts: string[] = [];
  parts.push(miles > 0 ? fmtMiles(miles) : "-- mi");
  parts.push(minutes > 0 ? fmtMinutes(minutes) : "-- min");
  if (showStops) parts.push(stops > 0 ? fmtStops(stops) : "-- stops");
  return (
    <div className="row-between">
      <span className="label">{label}</span>
      <span style={{ fontWeight: 600, color: valid ? "var(--on-bg)" : "var(--on-muted)" }}>
        {parts.join(" · ")}
      </span>
    </div>
  );
}

function QuickAdjustRow({
  entry,
  onChange,
}: {
  entry: OfferEntry;
  onChange: (next: OfferEntry) => void;
}) {
  const currentExtra = parseInt(entry.extraMinutes, 10) || 0;
  const addMins = (delta: number) =>
    onChange({ ...entry, extraMinutes: String(currentExtra + delta) });
  const toggle = <K extends keyof OfferEntry>(key: K, value: OfferEntry[K]) =>
    onChange({ ...entry, [key]: value });

  return (
    <div className="chip-row">
      <button className="chip toggle" onClick={() => addMins(5)}>+5 min</button>
      <button className="chip toggle" onClick={() => addMins(10)}>+10 min</button>
      <button
        className={`chip toggle${entry.heavy ? " on" : ""}`}
        onClick={() => toggle("heavy", !entry.heavy)}
      >
        Heavy
      </button>
      <button
        className={`chip toggle${entry.apartment ? " on" : ""}`}
        onClick={() => toggle("apartment", !entry.apartment)}
      >
        Apt
      </button>
      <button
        className={`chip toggle${entry.badWeather ? " on" : ""}`}
        onClick={() => toggle("badWeather", !entry.badWeather)}
      >
        Weather
      </button>
    </div>
  );
}

function ActionRow({
  decision,
  isBest,
  valid,
  onStartTrip,
  onEdit,
  onDelete,
}: {
  decision: Decision;
  isBest: boolean;
  valid: boolean;
  onStartTrip: () => void;
  onEdit: () => void;
  onDelete: () => void;
}) {
  if (!valid) {
    return (
      <div className="btn-row">
        <button className="btn primary" onClick={onEdit}>⚠️ Fix OCR</button>
        <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
      </div>
    );
  }
  if (decision === "REJECT") {
    return (
      <div className="btn-row">
        <button className="btn outlined" onClick={onEdit}>✎ Edit</button>
        <button className="btn outlined" onClick={onStartTrip}>Start anyway</button>
        <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
      </div>
    );
  }
  if (decision === "ACCEPT" && isBest) {
    return (
      <div className="btn-row">
        <button className="btn primary" onClick={onStartTrip}>▶ Start Trip</button>
        <button className="btn outlined" onClick={onEdit}>✎ Edit</button>
        <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
      </div>
    );
  }
  if (decision === "ACCEPT") {
    return (
      <div className="btn-row">
        <button className="btn tonal" onClick={onStartTrip}>▶ Start Trip</button>
        <button className="btn outlined" onClick={onEdit}>✎ Edit</button>
        <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
      </div>
    );
  }
  // MAYBE — outlined Start Trip, secondary feel.
  return (
    <div className="btn-row">
      <button className="btn outlined" onClick={onEdit}>✎ Edit</button>
      <button className="btn outlined" onClick={onStartTrip}>Start Trip</button>
      <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
    </div>
  );
}
