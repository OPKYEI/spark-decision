import { useState } from "react";
import { Metric, NumberField, Toggle } from "../components/Field";
import { AllocationBlock } from "../components/MoneySplit";
import { DecisionPill } from "../components/Pill";
import { toast } from "../components/Toast";
import { money, moneyOrDash, rateOrDash, stops as fmtStops, trimNumber } from "../lib/format";
import { allocationFor, metrics, validity } from "../lib/metrics";
import { scoreSingle } from "../lib/scoring";
import { useAppStore } from "../lib/store";
import { type ActiveTrip, type OfferInput } from "../lib/types";

export function SingleScreen({ goToTrips }: { goToTrips: () => void }) {
  const settings = useAppStore((s) => s.settings);
  const calibration = useAppStore((s) => s.calibration);
  const startActive = useAppStore((s) => s.startActive);

  const [pay, setPay] = useState("17");
  const [stops, setStops] = useState("2");
  const [sparkMiles, setSparkMiles] = useState("5.6");
  const [sparkMinutes, setSparkMinutes] = useState("16");
  const [extraMinutes, setExtraMinutes] = useState("15");
  const [roundTrip, setRoundTrip] = useState(true);
  const [shopping, setShopping] = useState(true);
  const [apartment, setApartment] = useState(false);
  const [heavy, setHeavy] = useState(false);
  const [badWeather, setBadWeather] = useState(false);

  const num = (s: string) => {
    const n = parseFloat(s);
    return Number.isFinite(n) ? n : 0;
  };
  const int = (s: string) => {
    const n = parseInt(s, 10);
    return Number.isFinite(n) ? n : 0;
  };

  const input: OfferInput = {
    pay: num(pay),
    stops: int(stops) || 1,
    sparkMiles: num(sparkMiles),
    sparkMinutes: int(sparkMinutes),
    extraMinutes: int(extraMinutes),
    orderType: shopping ? "Shopping" : "",
    shopping,
    heavy,
    apartment,
    badWeather,
    roundTrip,
  };

  const useCalib = settings.useLearnedCalibration ? calibration : { milesMultiplier: 0, extraMinutes: 0, sampleSize: 0 };
  const m = metrics(input, settings, useCalib);
  const result = scoreSingle(input, m);
  const valid = validity(input).isValid;
  const allocation = allocationFor(m, settings);

  const onStartTrip = () => {
    const trip: ActiveTrip = {
      pay: input.pay,
      shownMiles: input.sparkMiles,
      shownMinutes: input.sparkMinutes,
      stops: input.stops,
      orderType: input.orderType || "Delivery",
      decisionScore: result.score,
      startTimestamp: Date.now(),
      odometerStart: null,
    };
    startActive(trip);
    toast("Trip started");
    goToTrips();
  };

  const startLabel = !valid
    ? "Fix missing fields"
    : result.decision === "REJECT"
    ? "Start anyway"
    : "Start Trip";

  return (
    <div className="screen">
      <h1>Single Offer</h1>
      <p className="subtitle">Type what the Spark offer card shows.</p>

      <div className="card decision-card">
        <div className="decision-row">
          <DecisionPill decision={result.decision} />
          <span className="label">Score {result.score === Number.NEGATIVE_INFINITY ? "—" : result.score}</span>
        </div>
        <div className="headline-money">{valid ? money(input.pay) : "--"}</div>
        <span className="subtitle" style={{ margin: 0 }}>
          {`${input.sparkMiles.toFixed(1)} mi · ${input.sparkMinutes} min · ${fmtStops(input.stops)} → real ${m.realMiles.toFixed(1)} mi · ${m.totalMinutes} min`}
        </span>
        {valid && input.extraMinutes > 0 && (
          <span className="label">Includes +{input.extraMinutes} min shopping/wait</span>
        )}
        <span style={{ color: "var(--on-muted)", fontSize: 14 }}>{result.reason}</span>

        <div className="divider" />
        <div className="metrics-grid">
          <Metric label="$ / mile" value={moneyOrDash(m.payPerMile, valid)} />
          <Metric label="$ / hour" value={rateOrDash(m.payPerHour, valid)} />
          <Metric label="Cash after gas" value={moneyOrDash(m.cashAfterGas, valid)} />
          <Metric label="Profit after vehicle cost" value={moneyOrDash(m.conservativeProfit, valid)} />
        </div>

        {valid && (
          <>
            <div className="divider" />
            <AllocationBlock allocation={allocation} />
          </>
        )}

        <button
          className={`btn ${valid && result.decision !== "REJECT" ? "primary" : "outlined"} full`}
          disabled={!valid || result.decision === "REJECT"}
          onClick={onStartTrip}
        >
          ▶ {startLabel}
        </button>
      </div>

      <div className="card">
        <strong>Offer details</strong>
        <div className="field-row">
          <NumberField label="Pay ($)" value={pay} onChange={setPay} />
          <NumberField label="Stops" value={stops} decimal={false} onChange={setStops} />
        </div>
        <div className="field-row">
          <NumberField label="Spark miles" value={sparkMiles} onChange={setSparkMiles} />
          <NumberField label="Spark minutes" value={sparkMinutes} decimal={false} onChange={setSparkMinutes} />
        </div>
        <NumberField
          label="Extra pickup/shopping/wait min"
          value={extraMinutes}
          decimal={false}
          onChange={setExtraMinutes}
        />
        <span className="subtitle" style={{ margin: 0 }}>
          For shopping orders, add 10–30 min — Spark's shown minutes can be optimistic.
        </span>
      </div>

      <div className="card">
        <strong>Conditions</strong>
        <Toggle label="Round-trip miles (Spark × 2)" on={roundTrip} onChange={setRoundTrip} />
        <Toggle label="Shopping order" on={shopping} onChange={setShopping} />
        <Toggle label="Apartment / stairs / confusing drop-off" on={apartment} onChange={setApartment} />
        <Toggle label="Heavy or many items" on={heavy} onChange={setHeavy} />
        <Toggle label="Bad weather / night / unsafe area" on={badWeather} onChange={setBadWeather} />
      </div>

      {result.notes.length > 0 && (
        <div className="card muted">
          <strong>Why</strong>
          {result.notes.map((n) => (
            <span key={n} style={{ fontSize: 14 }}>• {n}</span>
          ))}
        </div>
      )}

      <span className="subtitle" style={{ margin: 0, fontSize: 12 }}>
        Assumptions: gas ${trimNumber(settings.gasPricePerGallon, 2)}/gal ·{" "}
        {trimNumber(settings.mpg, 1)} mpg · vehicle ${trimNumber(settings.vehicleCostPerMile, 3)}/mile.
        Change in Settings.
      </span>
    </div>
  );
}
