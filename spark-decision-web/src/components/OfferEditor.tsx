import type { OfferEntry } from "../lib/types";
import { NumberField, TextField, Toggle } from "./Field";

interface OfferEditorProps {
  entry: OfferEntry;
  onChange: (next: OfferEntry) => void;
}

/** Editable form for one offer. Used inside both ReviewCard rows and EditOfferSheet. */
export function OfferEditor({ entry, onChange }: OfferEditorProps) {
  const set = <K extends keyof OfferEntry>(key: K, value: OfferEntry[K]) =>
    onChange({ ...entry, [key]: value });

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: 10 }}>
      <div className="field-row">
        <NumberField label="Pay ($)" value={entry.pay} onChange={(v) => set("pay", v)} />
        <NumberField
          label="Stops"
          value={entry.stops}
          decimal={false}
          onChange={(v) => set("stops", v)}
        />
      </div>
      <div className="field-row">
        <NumberField
          label="Spark miles"
          value={entry.sparkMiles}
          onChange={(v) => set("sparkMiles", v)}
        />
        <NumberField
          label="Spark minutes"
          value={entry.sparkMinutes}
          decimal={false}
          onChange={(v) => set("sparkMinutes", v)}
        />
      </div>
      <div className="field-row">
        <NumberField
          label="Extra min"
          value={entry.extraMinutes}
          decimal={false}
          onChange={(v) => set("extraMinutes", v)}
        />
        <TextField
          label="Order type"
          value={entry.orderType}
          placeholder="Shopping / Curbside / …"
          onChange={(v) => set("orderType", v)}
        />
      </div>
      <Toggle
        label="Round-trip miles (Spark × 2)"
        on={entry.roundTrip}
        onChange={(v) => set("roundTrip", v)}
      />
      <Toggle label="Shopping order" on={entry.shopping} onChange={(v) => set("shopping", v)} />
      <Toggle label="Heavy or many items" on={entry.heavy} onChange={(v) => set("heavy", v)} />
      <Toggle
        label="Apartment / confusing drop-off"
        on={entry.apartment}
        onChange={(v) => set("apartment", v)}
      />
      <Toggle
        label="Bad weather / night"
        on={entry.badWeather}
        onChange={(v) => set("badWeather", v)}
      />
    </div>
  );
}
