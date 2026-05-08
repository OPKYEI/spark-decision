import { useEffect, useState } from "react";
import { formatActive, money, rate } from "../lib/format";
import {
  type Insights,
  insightsFrom,
  type OrderTypeRanking,
} from "../lib/insights";
import { type StatsPeriod, PERIOD_LABELS, moneySplitFor } from "../lib/moneySplit";
import { useAppStore } from "../lib/store";
import {
  type Trip,
  tripActualMiles,
  tripActualMinutes,
  tripPayPerHour,
} from "../lib/types";
import { AllocationBlock } from "./MoneySplit";

interface TripHistoryProps {
  onAddCompleted: () => void;
  onEndTrip: () => void;
  onExportCSV: () => void;
  onCancelActive: () => void;
}

export function TripHistory({
  onAddCompleted,
  onEndTrip,
  onExportCSV,
  onCancelActive,
}: TripHistoryProps) {
  const trips = useAppStore((s) => s.trips);
  const settings = useAppStore((s) => s.settings);
  const active = useAppStore((s) => s.activeTrip);
  const setActiveOdo = useAppStore((s) => s.setActiveOdometerStart);
  const deleteTrip = useAppStore((s) => s.deleteTrip);

  const [period, setPeriod] = useState<StatsPeriod>("day");
  const split = moneySplitFor(trips, period, settings);
  const insights = insightsFrom(trips, settings);

  return (
    <>
      {active ? (
        <ActiveTripCard
          startTimestamp={active.startTimestamp}
          orderType={active.orderType}
          pay={active.pay}
          odoStart={active.odometerStart}
          onSetOdoStart={setActiveOdo}
          onCancel={onCancelActive}
          onEnd={onEndTrip}
        />
      ) : (
        <div className="empty">
          <span className="empty-title">No active trip</span>
          <span className="empty-body">
            Start one from a Single Offer or a Batch card. Or back-fill manually below.
          </span>
          <button className="btn outlined" onClick={onAddCompleted}>＋ Add completed trip</button>
        </div>
      )}

      <div className="card">
        <div className="row-between">
          <strong style={{ fontSize: 16 }}>Money split</strong>
          <span className="label">
            {split.completedTrips} {split.completedTrips === 1 ? "trip" : "trips"}
          </span>
        </div>
        <div className="segmented" role="tablist">
          {(Object.keys(PERIOD_LABELS) as StatsPeriod[]).map((p) => (
            <button
              key={p}
              role="tab"
              className={p === period ? "on" : undefined}
              onClick={() => setPeriod(p)}
            >
              {PERIOD_LABELS[p]}
            </button>
          ))}
        </div>
        <div className="divider" />
        <div className="metrics-grid">
          <div className="metric"><span className="label">Gross pay</span><span className="value">{money(split.grossPay)}</span></div>
          <div className="metric"><span className="label">Actual miles</span><span className="value">{split.actualMiles.toFixed(1)} mi</span></div>
          <div className="metric"><span className="label">Active time</span><span className="value">{formatActive(split.activeMinutes)}</span></div>
          <div className="metric"><span className="label">Trips</span><span className="value">{split.completedTrips}</span></div>
        </div>
        <div className="divider" />
        <AllocationBlock
          allocation={{
            grossPay: split.grossPay,
            gasReserve: split.gasReserve,
            carReserve: split.carReserve,
            taxReserve: split.taxReserve,
            safeToSpendProfit: split.safeToSpend,
          }}
        />
      </div>

      <InsightsCard insights={insights} tripCount={trips.length} />

      <div className="btn-row">
        <button className="btn outlined" onClick={onExportCSV} disabled={trips.length === 0}>
          ↓ Export CSV
        </button>
      </div>

      <div className="row-between">
        <strong style={{ fontSize: 16 }}>History · {trips.length}</strong>
      </div>

      {trips.length === 0 ? (
        <div className="empty">
          <span className="empty-title">No trips logged yet</span>
          <span className="empty-body">
            Start a trip from an accepted offer, or tap Add completed trip above to back-fill one.
          </span>
        </div>
      ) : (
        trips.map((t) => <TripRow key={t.id} trip={t} onDelete={() => deleteTrip(t.id)} />)
      )}
    </>
  );
}

function ActiveTripCard({
  startTimestamp,
  orderType,
  pay,
  odoStart,
  onSetOdoStart,
  onCancel,
  onEnd,
}: {
  startTimestamp: number;
  orderType: string;
  pay: number;
  odoStart: number | null;
  onSetOdoStart: (v: number | null) => void;
  onCancel: () => void;
  onEnd: () => void;
}) {
  const [elapsed, setElapsed] = useState(Date.now() - startTimestamp);
  useEffect(() => {
    const id = setInterval(() => setElapsed(Date.now() - startTimestamp), 1000);
    return () => clearInterval(id);
  }, [startTimestamp]);

  const [odoText, setOdoText] = useState(odoStart != null ? odoStart.toFixed(1) : "");

  return (
    <div className="card" style={{ background: "var(--primary-container)", color: "var(--on-primary-container)" }}>
      <div className="row-between">
        <strong>ACTIVE TRIP</strong>
        <span style={{ fontSize: 22, fontWeight: 700, fontVariantNumeric: "tabular-nums" }}>
          {formatElapsed(elapsed)}
        </span>
      </div>
      <span style={{ fontWeight: 700 }}>
        {(orderType || "Delivery") + " · " + money(pay)}
      </span>
      <div className="field">
        <label>Odometer start (optional)</label>
        <input
          type="text"
          inputMode="decimal"
          value={odoText}
          onChange={(e) => {
            const cleaned = e.target.value.replace(/[^0-9.\-]/g, "");
            setOdoText(cleaned);
            const n = parseFloat(cleaned);
            onSetOdoStart(Number.isFinite(n) ? n : null);
          }}
          style={{ background: "var(--surface-2)", color: "var(--on-surface)" }}
        />
      </div>
      <div className="btn-row">
        <button className="btn outlined" onClick={onCancel}>Cancel</button>
        <button className="btn danger" onClick={onEnd}>■ End Trip</button>
      </div>
    </div>
  );
}

function InsightsCard({ insights, tripCount }: { insights: Insights | null; tripCount: number }) {
  return (
    <div className="card">
      <strong style={{ fontSize: 16 }}>Insights</strong>
      {!insights ? (
        <p className="subtitle" style={{ margin: 0 }}>
          {tripCount >= 10 ? "Log 10 trips to unlock insights." :
            `Log ${10 - tripCount} more ${10 - tripCount === 1 ? "trip" : "trips"} to unlock insights.`}
        </p>
      ) : (
        <>
          <div className="divider" />
          <div className="metrics-grid">
            <div className="metric"><span className="label">Avg miles multiplier</span><span className="value">×{insights.averageMilesMultiplier.toFixed(2)}</span></div>
            <div className="metric"><span className="label">Avg extra minutes</span><span className="value">{insights.averageExtraMinutes.toFixed(0)} min</span></div>
            <div className="metric"><span className="label">Avg profit after vehicle cost</span><span className="value">{money(insights.averageProfitAfterVehicleCost)}</span></div>
            <div className="metric"><span className="label">Avg safe-to-spend / hour</span><span className="value">{rate(insights.averageSafeToSpendPerHour)}</span></div>
          </div>
          {insights.bestOrderType && <OrderTypeLine prefix="Best" ranking={insights.bestOrderType} />}
          {insights.worstOrderType && <OrderTypeLine prefix="Worst" ranking={insights.worstOrderType} />}
        </>
      )}
    </div>
  );
}

function OrderTypeLine({ prefix, ranking }: { prefix: string; ranking: OrderTypeRanking }) {
  return (
    <p className="subtitle" style={{ margin: 0 }}>
      {prefix} order type: <strong>{ranking.orderType}</strong> ·{" "}
      {rate(ranking.avgSafeToSpendPerHour)} safe/hr · {ranking.tripCount} trips
    </p>
  );
}

function TripRow({ trip, onDelete }: { trip: Trip; onDelete: () => void }) {
  const m = tripActualMiles(trip);
  const milesText = m != null ? `${m.toFixed(1)} mi` : "— mi";
  const dt = new Date(trip.startTimestamp);
  const date = dt.toLocaleDateString(undefined, { month: "short", day: "numeric" });
  const time = dt.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  return (
    <div className="card tight">
      <div className="row-between">
        <span className="label">{date}, {time}</span>
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <span className={`pill ${trip.worthIt ? "accept" : "reject"}`}>
            {trip.worthIt ? "Worth it" : "Not worth it"}
          </span>
          <button className="icon-btn" onClick={onDelete} aria-label="Delete">🗑</button>
        </div>
      </div>
      <strong style={{ fontSize: 17 }}>
        {(trip.orderType || "Delivery") + " · " + money(trip.pay)}
      </strong>
      <span className="subtitle" style={{ margin: 0 }}>
        {tripActualMinutes(trip)} min · {milesText} · {rate(tripPayPerHour(trip))}
      </span>
      {(trip.shownMiles > 0 || trip.shownMinutes > 0) && (
        <span className="subtitle" style={{ margin: 0, fontSize: 12 }}>
          Spark showed: {trip.shownMiles.toFixed(1)} mi / {trip.shownMinutes} min · {trip.stops} stops
        </span>
      )}
      {trip.notes && (
        <span style={{ color: "var(--on-bg)", fontSize: 14 }}>"{trip.notes}"</span>
      )}
    </div>
  );
}

function formatElapsed(ms: number): string {
  const total = Math.max(Math.floor(ms / 1000), 0);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n: number) => (n < 10 ? `0${n}` : String(n));
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${m}:${pad(s)}`;
}
