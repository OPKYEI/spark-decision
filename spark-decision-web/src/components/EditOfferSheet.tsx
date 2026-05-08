import { useState } from "react";
import type { OfferEntry } from "../lib/types";
import { OfferEditor } from "./OfferEditor";
import { Sheet } from "./Sheet";

interface EditOfferSheetProps {
  open: boolean;
  entry: OfferEntry | null;
  onSave: (entry: OfferEntry) => void;
  onClose: () => void;
}

export function EditOfferSheet({ open, entry, onSave, onClose }: EditOfferSheetProps) {
  // Local working copy so cancel discards changes.
  const [working, setWorking] = useState<OfferEntry | null>(entry);

  // Sync working when the parent opens the sheet with a new entry.
  if (open && entry && working?.id !== entry.id) {
    setWorking(entry);
  }

  return (
    <Sheet open={open} title="Edit offer" onClose={onClose}>
      {working && <OfferEditor entry={working} onChange={setWorking} />}
      <div className="sheet-actions">
        <button className="btn outlined" onClick={onClose}>
          Cancel
        </button>
        <button
          className="btn primary"
          onClick={() => {
            if (working) onSave(working);
            onClose();
          }}
        >
          Save
        </button>
      </div>
    </Sheet>
  );
}
