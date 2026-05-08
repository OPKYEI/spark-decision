import { useState } from "react";
import { NumberField, TextField, Toggle } from "./Field";
import { Sheet } from "./Sheet";

interface EndTripSheetProps {
  open: boolean;
  startTimestamp: number;
  odoStart: number | null;
  initialGasPrice: number;
  onSave: (data: EndTripData) => void;
  onClose: () => void;
}

export interface EndTripData {
  odometerEnd: number | null;
  gasPrice: number;
  worthIt: boolean;
  notes: string;
}

export function EndTripSheet({
  open,
  startTimestamp,
  odoStart,
  initialGasPrice,
  onSave,
  onClose,
}: EndTripSheetProps) {
  const [odoEnd, setOdoEnd] = useState("");
  const [gasPrice, setGasPrice] = useState(initialGasPrice.toFixed(2));
  const [worth, setWorth] = useState(true);
  const [notes, setNotes] = useState("");

  const elapsedMin = Math.max(Math.floor((Date.now() - startTimestamp) / 60000), 0);

  return (
    <Sheet open={open} title="End trip" onClose={onClose}>
      <p className="value">{elapsedMin} actual minutes</p>
      <NumberField
        label={
          odoStart != null
            ? `Odometer end (start was ${odoStart.toFixed(1)})`
            : "Odometer end (optional)"
        }
        value={odoEnd}
        onChange={setOdoEnd}
      />
      <NumberField label="Gas price ($/gal)" value={gasPrice} onChange={setGasPrice} />
      <Toggle label="Worth it?" on={worth} onChange={setWorth} />
      <TextField
        label="Notes"
        value={notes}
        placeholder="Anything to remember"
        multiline
        onChange={setNotes}
      />
      <div className="sheet-actions">
        <button className="btn outlined" onClick={onClose}>Cancel</button>
        <button
          className="btn primary"
          onClick={() => {
            const odo = parseFloat(odoEnd);
            onSave({
              odometerEnd: Number.isFinite(odo) ? odo : null,
              gasPrice: parseFloat(gasPrice) || initialGasPrice,
              worthIt: worth,
              notes,
            });
          }}
        >
          Save
        </button>
      </div>
    </Sheet>
  );
}
