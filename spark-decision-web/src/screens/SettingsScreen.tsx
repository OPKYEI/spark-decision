import { useState } from "react";
import { SettingsForm } from "../components/SettingsForm";
import { Sheet } from "../components/Sheet";
import { toast } from "../components/Toast";
import { buildTripsCSV, downloadCSV, downloadJSON } from "../lib/csv";
import { type BackupPayload, buildBackup, restoreBackup } from "../lib/storage";
import { useAppStore } from "../lib/store";

export function SettingsScreen() {
  const trips = useAppStore((s) => s.trips);
  const settings = useAppStore((s) => s.settings);
  const reset = useAppStore((s) => s.resetSettings);
  const reloadTrips = useAppStore((s) => s.reloadTrips);

  const [restoreOpen, setRestoreOpen] = useState(false);

  const onExportCSV = () => {
    if (trips.length === 0) {
      toast("No trips to export");
      return;
    }
    const csv = buildTripsCSV(trips, settings);
    const stamp = new Date().toISOString().replace(/[-:T]/g, "").slice(0, 15);
    downloadCSV(`spark_trips_${stamp}.csv`, csv);
    toast("CSV exported");
  };

  const onExportBackup = async () => {
    const payload = await buildBackup();
    const stamp = new Date().toISOString().replace(/[-:T]/g, "").slice(0, 15);
    downloadJSON(`spark_decision_backup_${stamp}.json`, payload);
    toast("Backup exported");
  };

  const onImportBackup = () => {
    // Lazy-mount a file input so we don't keep one in the DOM.
    const input = document.createElement("input");
    input.type = "file";
    input.accept = "application/json,.json";
    input.onchange = async () => {
      const file = input.files?.[0];
      if (!file) return;
      try {
        const text = await file.text();
        const parsed = JSON.parse(text) as BackupPayload;
        await restoreBackup(parsed);
        // Re-hydrate the in-memory store from the freshly-restored localStorage + IDB.
        await useAppStore.getState().hydrate();
        await reloadTrips();
        toast("Backup restored");
      } catch (e) {
        toast(e instanceof Error ? `Restore failed: ${e.message}` : "Restore failed");
      }
    };
    input.click();
  };

  return (
    <div className="screen">
      <h1>Settings</h1>
      <SettingsForm
        onRequestRestore={() => setRestoreOpen(true)}
        onExportBackup={onExportBackup}
        onImportBackup={onImportBackup}
        onExportCSV={onExportCSV}
      />
      <Sheet open={restoreOpen} title="Restore default settings?" onClose={() => setRestoreOpen(false)}>
        <p>
          This will reset gas price, MPG, vehicle cost, default extra minutes, round-trip mode,
          tax reserve, and learned calibration. Your trip history is not affected.
        </p>
        <div className="sheet-actions">
          <button className="btn outlined" onClick={() => setRestoreOpen(false)}>Cancel</button>
          <button
            className="btn danger"
            onClick={() => {
              reset();
              setRestoreOpen(false);
              toast("Defaults restored");
            }}
          >
            Restore
          </button>
        </div>
      </Sheet>
    </div>
  );
}
