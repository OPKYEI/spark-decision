import { useEffect, useState } from "react";
import { trimNumber } from "../lib/format";
import { useAppStore } from "../lib/store";
import { calibrationHasData } from "../lib/types";
import { NumberField, Toggle } from "./Field";

interface SettingsFormProps {
  onRequestRestore: () => void;
  onExportBackup: () => void;
  onImportBackup: () => void;
  onExportCSV: () => void;
}

export function SettingsForm({
  onRequestRestore,
  onExportBackup,
  onImportBackup,
  onExportCSV,
}: SettingsFormProps) {
  const settings = useAppStore((s) => s.settings);
  const calibration = useAppStore((s) => s.calibration);
  const update = useAppStore((s) => s.updateSettings);

  const [gas, setGas] = useState(trimNumber(settings.gasPricePerGallon, 2));
  const [mpg, setMpg] = useState(trimNumber(settings.mpg, 1));
  const [vehicle, setVehicle] = useState(trimNumber(settings.vehicleCostPerMile, 3));
  const [extra, setExtra] = useState(String(settings.defaultExtraShoppingMinutes));
  const [taxPct, setTaxPct] = useState(trimNumber(settings.taxReservePercent * 100, 1));

  // Re-seed text fields if settings change externally (e.g. Restore).
  useEffect(() => setGas(trimNumber(settings.gasPricePerGallon, 2)), [settings.gasPricePerGallon]);
  useEffect(() => setMpg(trimNumber(settings.mpg, 1)), [settings.mpg]);
  useEffect(() => setVehicle(trimNumber(settings.vehicleCostPerMile, 3)), [settings.vehicleCostPerMile]);
  useEffect(() => setExtra(String(settings.defaultExtraShoppingMinutes)), [settings.defaultExtraShoppingMinutes]);
  useEffect(() => setTaxPct(trimNumber(settings.taxReservePercent * 100, 1)), [settings.taxReservePercent]);

  return (
    <>
      <div className="card">
        <h3 style={{ margin: 0 }}>Cost assumptions</h3>
        <p className="subtitle" style={{ margin: 0 }}>
          Used to estimate gas cost and profit after vehicle cost. Update these whenever your
          real numbers change.
        </p>
        <NumberField
          label="Gas price ($/gal)"
          value={gas}
          onChange={(v) => {
            setGas(v);
            const n = parseFloat(v);
            if (Number.isFinite(n)) update({ gasPricePerGallon: n });
          }}
        />
        <NumberField
          label="Fuel economy (mpg)"
          value={mpg}
          onChange={(v) => {
            setMpg(v);
            const n = parseFloat(v);
            if (Number.isFinite(n)) update({ mpg: n });
          }}
        />
        <NumberField
          label="Vehicle cost estimate ($/mile)"
          value={vehicle}
          onChange={(v) => {
            setVehicle(v);
            const n = parseFloat(v);
            if (Number.isFinite(n)) update({ vehicleCostPerMile: n });
          }}
        />
        <p className="subtitle" style={{ margin: 0 }}>
          Use $0.65–$0.80/mile for conservative profit. Lower values make offers look better
          than they really are. The IRS standard rate is $0.67/mile.
        </p>
        <p className="subtitle" style={{ margin: 0 }}>
          Used to estimate profit after fuel, maintenance, tires, repairs, and depreciation.
        </p>
      </div>

      <div className="card">
        <h3 style={{ margin: 0 }}>Defaults for new offers</h3>
        <NumberField
          label="Default extra shopping minutes"
          value={extra}
          decimal={false}
          onChange={(v) => {
            setExtra(v);
            const n = parseInt(v, 10);
            if (Number.isFinite(n)) update({ defaultExtraShoppingMinutes: n });
          }}
        />
        <Toggle
          label="Round-trip miles by default (Spark × 2)"
          on={settings.defaultRoundTrip}
          onChange={(v) => update({ defaultRoundTrip: v })}
        />
      </div>

      <div className="card">
        <h3 style={{ margin: 0 }}>Tax reserve</h3>
        <p className="subtitle" style={{ margin: 0 }}>
          Set aside a fraction of profit-after-vehicle-cost for self-employment + income tax.
          Off by default. Drivers commonly use 20–30%.
        </p>
        <Toggle
          label="Enable tax reserve"
          on={settings.taxReserveEnabled}
          onChange={(v) => update({ taxReserveEnabled: v })}
        />
        {settings.taxReserveEnabled && (
          <NumberField
            label="Tax reserve (%)"
            value={taxPct}
            onChange={(v) => {
              setTaxPct(v);
              const n = parseFloat(v);
              if (Number.isFinite(n)) {
                update({ taxReservePercent: Math.min(Math.max(n / 100, 0), 0.6) });
              }
            }}
          />
        )}
      </div>

      <div className="card">
        <h3 style={{ margin: 0 }}>Learned calibration</h3>
        <p className="subtitle" style={{ margin: 0 }}>
          {calibrationHasData(calibration)
            ? `Using ×${calibration.milesMultiplier.toFixed(2)} miles multiplier and +${calibration.extraMinutes} min from ${calibration.sampleSize} of your trips. Turn this on to apply learned values instead of round-trip ×2.`
            : "Not enough data yet. Need 10+ logged trips with both miles and minutes. When unlocked, replaces the round-trip ×2 multiplier and the default extra-minutes padding with values learned from your driving."}
        </p>
        <Toggle
          label="Use learned calibration"
          on={settings.useLearnedCalibration}
          onChange={(v) => update({ useLearnedCalibration: v })}
        />
      </div>

      <div className="card">
        <h3 style={{ margin: 0 }}>Data</h3>
        <div className="btn-row">
          <button className="btn outlined" onClick={onExportCSV}>Export CSV</button>
          <button className="btn outlined" onClick={onExportBackup}>Backup JSON</button>
        </div>
        <button className="btn outlined" onClick={onImportBackup}>Import backup JSON</button>
        <p className="subtitle" style={{ margin: 0 }}>
          CSV exports trip history. Backup includes settings + trips. Importing replaces all
          stored trips.
        </p>
      </div>

      <div className="card muted">
        <h3 style={{ margin: 0 }}>Restore defaults</h3>
        <p className="subtitle" style={{ margin: 0 }}>
          Resets cost assumptions to gas $4.75 / 26 mpg / $0.725 per mile.
        </p>
        <button className="btn ghost" onClick={onRequestRestore}>
          Restore
        </button>
      </div>
    </>
  );
}
