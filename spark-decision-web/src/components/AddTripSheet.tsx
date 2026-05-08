import { useState } from "react";
import { NumberField, TextField, Toggle } from "./Field";
import { Sheet } from "./Sheet";

interface AddTripSheetProps {
  open: boolean;
  initialGasPrice: number;
  onSave: (data: AddTripData) => void;
  onClose: () => void;
}

export interface AddTripData {
  pay: number;
  actualMiles: number | null;
  actualMinutes: number;
  gasPrice: number;
  orderType: string;
  worthIt: boolean;
  notes: string;
}

export function AddTripSheet({ open, initialGasPrice, onSave, onClose }: AddTripSheetProps) {
  const [pay, setPay] = useState("");
  const [miles, setMiles] = useState("");
  const [mins, setMins] = useState("");
  const [gasPrice, setGasPrice] = useState(initialGasPrice.toFixed(2));
  const [orderType, setOrderType] = useState("Delivery");
  const [worth, setWorth] = useState(true);
  const [notes, setNotes] = useState("");

  const canSave = (parseFloat(pay) || 0) > 0 && (parseInt(mins, 10) || 0) > 0;

  const reset = () => {
    setPay(""); setMiles(""); setMins("");
    setGasPrice(initialGasPrice.toFixed(2));
    setOrderType("Delivery"); setWorth(true); setNotes("");
  };

  return (
    <Sheet open={open} title="Add completed trip" onClose={() => { reset(); onClose(); }}>
      <div className="field-row">
        <NumberField label="Pay ($)" value={pay} onChange={setPay} />
        <NumberField label="Actual miles" value={miles} onChange={setMiles} />
      </div>
      <div className="field-row">
        <NumberField label="Actual minutes" value={mins} decimal={false} onChange={setMins} />
        <NumberField label="Gas price ($/gal)" value={gasPrice} onChange={setGasPrice} />
      </div>
      <TextField
        label="Order type"
        value={orderType}
        placeholder="Delivery / Shopping / …"
        onChange={setOrderType}
      />
      <Toggle label="Worth it?" on={worth} onChange={setWorth} />
      <TextField
        label="Notes"
        value={notes}
        placeholder="Anything to remember"
        multiline
        onChange={setNotes}
      />
      <div className="sheet-actions">
        <button className="btn outlined" onClick={() => { reset(); onClose(); }}>Cancel</button>
        <button
          className="btn primary"
          disabled={!canSave}
          onClick={() => {
            const milesNum = parseFloat(miles);
            onSave({
              pay: parseFloat(pay) || 0,
              actualMiles: Number.isFinite(milesNum) && milesNum >= 0 ? milesNum : null,
              actualMinutes: parseInt(mins, 10) || 0,
              gasPrice: parseFloat(gasPrice) || initialGasPrice,
              orderType: orderType.trim() || "Delivery",
              worthIt: worth,
              notes,
            });
            reset();
            onClose();
          }}
        >
          Save
        </button>
      </div>
    </Sheet>
  );
}
