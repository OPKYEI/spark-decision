import { useMemo, useState } from "react";
import { EditOfferSheet } from "../components/EditOfferSheet";
import { RankedCard, ReviewCard } from "../components/OfferCard";
import { toast } from "../components/Toast";
import { allocationFor, metrics, ocrStatus, validity } from "../lib/metrics";
import { scoreBatch } from "../lib/scoring";
import { useAppStore } from "../lib/store";
import {
  type ActiveTrip,
  type Decision,
  type OfferEntry,
  entryToInput,
  newOfferEntry,
  NO_CALIBRATION,
} from "../lib/types";

type Phase = "review" | "ranked";
type FilterTab = "ALL" | Decision;

const FILTERS: { id: FilterTab; label: string }[] = [
  { id: "ALL", label: "All" },
  { id: "ACCEPT", label: "Accept" },
  { id: "MAYBE", label: "Maybe" },
  { id: "REJECT", label: "Reject" },
  { id: "NEEDS_REVIEW", label: "Needs review" },
];

export function BatchScreen({ goToTrips }: { goToTrips: () => void }) {
  const settings = useAppStore((s) => s.settings);
  const calibration = useAppStore((s) => s.calibration);
  const startActive = useAppStore((s) => s.startActive);

  const [entries, setEntries] = useState<OfferEntry[]>(() => [newOfferEntry(settings)]);
  const [phase, setPhase] = useState<Phase>("review");
  const [filter, setFilter] = useState<FilterTab>("ALL");
  const [editing, setEditing] = useState<OfferEntry | null>(null);

  const useCalib = settings.useLearnedCalibration ? calibration : NO_CALIBRATION;

  const ranked = useMemo(() => {
    const computed = entries.map((entry) => {
      const input = entryToInput(entry);
      const v = validity(input);
      const m = metrics(input, settings, useCalib);
      const s = scoreBatch(input, m);
      const o = ocrStatus(input);
      const a = allocationFor(m, settings);
      return { entry, input, validity: v, metrics: m, score: s, ocrStatus: o, allocation: a };
    });
    const valid = computed
      .filter((q) => q.validity.isValid)
      .sort((a, b) => {
        if (a.score.score !== b.score.score) return b.score.score - a.score.score;
        return b.metrics.payPerMile - a.metrics.payPerMile;
      });
    const invalid = computed.filter((q) => !q.validity.isValid);
    const out: Array<(typeof computed)[number] & { rank: number }> = [];
    valid.forEach((q, i) => out.push({ ...q, rank: i + 1 }));
    invalid.forEach((q) => out.push({ ...q, rank: 0 }));
    return out;
  }, [entries, settings, useCalib]);

  const validCount = ranked.filter((r) => r.validity.isValid).length;
  const needsReviewCount = ranked.length - validCount;
  const best = ranked.find((r) => r.validity.isValid && r.rank === 1);
  const visible = filter === "ALL" ? ranked : ranked.filter((r) => r.score.decision === filter);

  const updateEntry = (id: string, transform: (e: OfferEntry) => OfferEntry) =>
    setEntries((cur) => cur.map((e) => (e.id === id ? transform(e) : e)));

  const removeEntry = (id: string) => setEntries((cur) => cur.filter((e) => e.id !== id));

  const addBlank = () => {
    setEntries((cur) => [...cur, newOfferEntry(settings)]);
    setPhase("review");
  };

  const duplicate = (id: string) => {
    const idx = entries.findIndex((e) => e.id === id);
    if (idx < 0) return;
    const copy: OfferEntry = { ...entries[idx], id: crypto.randomUUID() };
    const next = [...entries];
    next.splice(idx + 1, 0, copy);
    setEntries(next);
  };

  const clearAll = () => setEntries([newOfferEntry(settings)]);

  const startTrip = (r: (typeof ranked)[number]) => {
    const trip: ActiveTrip = {
      pay: r.input.pay,
      shownMiles: r.input.sparkMiles,
      shownMinutes: r.input.sparkMinutes,
      stops: r.input.stops,
      orderType: r.input.orderType || "Delivery",
      decisionScore: r.score.score,
      startTimestamp: Date.now(),
      odometerStart: null,
    };
    startActive(trip);
    toast("Trip started");
    goToTrips();
  };

  return (
    <div className="screen">
      <h1>{phase === "review" ? (entries.length > 1 ? "Review extracted offers" : "Add offer") : "Ranked offers"}</h1>
      <p className="subtitle">
        {phase === "review"
          ? "Edit any field, then tap Rank."
          : "Best on top. Tap Edit on a card to tweak it."}
      </p>

      <div className="card muted">
        <span className="label">📷 Screenshot OCR coming later. Enter offer fields manually.</span>
      </div>

      <div className="btn-row">
        <button className="btn outlined" onClick={addBlank}>＋ Add offer</button>
        {phase === "review" ? (
          <button className="btn primary" onClick={() => setPhase("ranked")}>
            ✨ Rank these offers
          </button>
        ) : (
          <button className="btn outlined" onClick={() => setPhase("review")}>
            Back to review
          </button>
        )}
      </div>
      {phase === "ranked" && (
        <div className="btn-row">
          <button className="btn outlined" onClick={clearAll}>Clear all</button>
        </div>
      )}

      {phase === "review" ? (
        entries.map((e, i) => (
          <ReviewCard
            key={e.id}
            index={i}
            entry={e}
            validity={validity(entryToInput(e))}
            onChange={(next) => updateEntry(e.id, () => next)}
            onDelete={() => removeEntry(e.id)}
            onDuplicate={() => duplicate(e.id)}
          />
        ))
      ) : (
        <>
          <TopSummary
            best={best}
            needsReviewCount={needsReviewCount}
            validCount={validCount}
          />
          <div className="filter-row">
            {FILTERS.map((f) => {
              const count = f.id === "ALL"
                ? ranked.length
                : ranked.filter((r) => r.score.decision === f.id).length;
              return (
                <button
                  key={f.id}
                  className={`chip${filter === f.id ? " on" : ""}`}
                  onClick={() => setFilter(f.id)}
                >
                  {f.label} · {count}
                </button>
              );
            })}
          </div>
          {visible.length === 0 ? (
            <div className="card muted">
              <span className="subtitle">
                No offers match "{FILTERS.find((f) => f.id === filter)?.label}".
              </span>
            </div>
          ) : (
            visible.map((r) => (
              <RankedCard
                key={r.entry.id}
                rank={r.rank}
                isBest={r.validity.isValid && r.rank === 1 && validCount > 1}
                entry={r.entry}
                input={r.input}
                metrics={r.metrics}
                score={r.score}
                validity={r.validity}
                ocrStatus={r.ocrStatus}
                allocation={r.allocation}
                onEdit={() => setEditing(r.entry)}
                onStartTrip={() => startTrip(r)}
                onDelete={() => removeEntry(r.entry.id)}
                onChange={(next) => updateEntry(r.entry.id, () => next)}
              />
            ))
          )}
        </>
      )}

      <EditOfferSheet
        open={editing !== null}
        entry={editing}
        onSave={(updated) => updateEntry(updated.id, () => updated)}
        onClose={() => setEditing(null)}
      />
    </div>
  );
}

interface TopSummaryProps {
  best?: {
    input: { pay: number };
    metrics: { payPerMile: number; payPerHour: number; conservativeProfit: number };
    score: { reason: string };
  };
  needsReviewCount: number;
  validCount: number;
}

function TopSummary({ best, needsReviewCount, validCount }: TopSummaryProps) {
  return (
    <div className={`card${validCount > 0 ? " best" : ""}`}>
      {validCount === 0 ? (
        <>
          <strong>No valid offers yet</strong>
          <span className="subtitle" style={{ margin: 0 }}>Fix OCR fields to rank.</span>
        </>
      ) : (
        best && (
          <>
            <span className="pill best" style={{ alignSelf: "flex-start" }}>BEST OFFER</span>
            <strong style={{ fontSize: 18 }}>
              ${best.input.pay.toFixed(2)} · ${best.metrics.payPerMile.toFixed(2)}/mi · ${best.metrics.payPerHour.toFixed(2)}/hr · Profit ${best.metrics.conservativeProfit.toFixed(2)}
            </strong>
            <span className="subtitle" style={{ margin: 0 }}>{best.score.reason}</span>
          </>
        )
      )}
      {needsReviewCount > 0 && (
        <span className="chip warn" style={{ alignSelf: "flex-start" }}>
          {needsReviewCount} {needsReviewCount === 1 ? "offer needs" : "offers need"} review
        </span>
      )}
    </div>
  );
}
