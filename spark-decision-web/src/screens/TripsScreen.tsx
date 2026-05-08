import { useState } from "react";
import { AddTripData, AddTripSheet } from "../components/AddTripSheet";
import { EndTripData, EndTripSheet } from "../components/EndTripSheet";
import { toast } from "../components/Toast";
import { TripHistory } from "../components/TripHistory";
import { buildTripsCSV, downloadCSV } from "../lib/csv";
import { useAppStore } from "../lib/store";
import { type Trip } from "../lib/types";

export function TripsScreen() {
  const settings = useAppStore((s) => s.settings);
  const trips = useAppStore((s) => s.trips);
  const active = useAppStore((s) => s.activeTrip);
  const saveTrip = useAppStore((s) => s.saveTrip);
  const clearActive = useAppStore((s) => s.clearActive);

  const [addOpen, setAddOpen] = useState(false);
  const [endOpen, setEndOpen] = useState(false);

  const onEndTrip = async (data: EndTripData) => {
    if (!active) return;
    const now = Date.now();
    const trip: Trip = {
      id: crypto.randomUUID(),
      pay: active.pay,
      shownMiles: active.shownMiles,
      shownMinutes: active.shownMinutes,
      stops: active.stops,
      orderType: active.orderType,
      startTimestamp: active.startTimestamp,
      endTimestamp: now,
      odometerStart: active.odometerStart,
      odometerEnd: data.odometerEnd,
      gasPricePerGallon: data.gasPrice,
      decisionScore: active.decisionScore,
      worthIt: data.worthIt,
      notes: data.notes,
    };
    await saveTrip(trip);
    clearActive();
    setEndOpen(false);
    toast("Trip saved");
  };

  /**
   * Manual trip insert. Encodes actualMiles into odometerStart=0/odometerEnd=miles so the
   * existing tripActualMiles getter (odoEnd - odoStart) returns the right number — keeps the
   * data model unchanged.
   */
  const onAddCompleted = async (data: AddTripData) => {
    const end = Date.now();
    const start = end - Math.max(data.actualMinutes, 0) * 60_000;
    const useMiles = data.actualMiles != null && data.actualMiles >= 0;
    const trip: Trip = {
      id: crypto.randomUUID(),
      pay: data.pay,
      shownMiles: 0,
      shownMinutes: 0,
      stops: 1,
      orderType: data.orderType,
      startTimestamp: start,
      endTimestamp: end,
      odometerStart: useMiles ? 0 : null,
      odometerEnd: useMiles ? data.actualMiles : null,
      gasPricePerGallon: data.gasPrice,
      decisionScore: 0,
      worthIt: data.worthIt,
      notes: data.notes,
    };
    await saveTrip(trip);
    setAddOpen(false);
    toast("Trip added");
  };

  const exportCSV = () => {
    if (trips.length === 0) return;
    const csv = buildTripsCSV(trips, settings);
    const stamp = new Date().toISOString().replace(/[-:T]/g, "").slice(0, 15);
    downloadCSV(`spark_trips_${stamp}.csv`, csv);
    toast("CSV exported");
  };

  return (
    <div className="screen">
      <h1>Trips</h1>
      <TripHistory
        onAddCompleted={() => setAddOpen(true)}
        onEndTrip={() => setEndOpen(true)}
        onExportCSV={exportCSV}
        onCancelActive={() => {
          clearActive();
          toast("Active trip cancelled");
        }}
      />
      <AddTripSheet
        open={addOpen}
        initialGasPrice={settings.gasPricePerGallon}
        onSave={onAddCompleted}
        onClose={() => setAddOpen(false)}
      />
      {active && (
        <EndTripSheet
          open={endOpen}
          startTimestamp={active.startTimestamp}
          odoStart={active.odometerStart}
          initialGasPrice={settings.gasPricePerGallon}
          onSave={onEndTrip}
          onClose={() => setEndOpen(false)}
        />
      )}
    </div>
  );
}
