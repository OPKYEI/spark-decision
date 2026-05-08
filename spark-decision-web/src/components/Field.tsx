import type { ChangeEvent, ReactNode } from "react";

interface NumberFieldProps {
  label: string;
  value: string;
  onChange: (value: string) => void;
  decimal?: boolean;
  placeholder?: string;
  inputMode?: "decimal" | "numeric";
}

/**
 * Mobile-friendly numeric field. Uses inputMode rather than type="number" so iOS Safari shows
 * the keypad (decimal / numeric) without losing leading zeros or eating the minus sign.
 */
export function NumberField({
  label,
  value,
  onChange,
  decimal = true,
  placeholder = "",
  inputMode,
}: NumberFieldProps) {
  const handle = (e: ChangeEvent<HTMLInputElement>) => {
    const cleaned = e.target.value.replace(decimal ? /[^0-9.\-]/g : /[^0-9\-]/g, "");
    onChange(cleaned);
  };
  return (
    <div className="field">
      <label>{label}</label>
      <input
        type="text"
        inputMode={inputMode ?? (decimal ? "decimal" : "numeric")}
        value={value}
        placeholder={placeholder}
        onChange={handle}
      />
    </div>
  );
}

interface TextFieldProps {
  label: string;
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  multiline?: boolean;
}

export function TextField({ label, value, onChange, placeholder, multiline }: TextFieldProps) {
  return (
    <div className="field">
      <label>{label}</label>
      {multiline ? (
        <textarea
          value={value}
          placeholder={placeholder}
          onChange={(e) => onChange(e.target.value)}
        />
      ) : (
        <input
          type="text"
          value={value}
          placeholder={placeholder}
          onChange={(e) => onChange(e.target.value)}
        />
      )}
    </div>
  );
}

interface ToggleProps {
  label: ReactNode;
  on: boolean;
  onChange: (next: boolean) => void;
}

export function Toggle({ label, on, onChange }: ToggleProps) {
  return (
    <label className="toggle-row">
      <span className="label-text">{label}</span>
      <span className="switch">
        <input
          type="checkbox"
          checked={on}
          onChange={(e) => onChange(e.target.checked)}
        />
        <span className="switch-track" />
        <span className="switch-thumb" />
      </span>
    </label>
  );
}

interface MetricProps {
  label: string;
  value: string;
}

export function Metric({ label, value }: MetricProps) {
  return (
    <div className="metric">
      <span className="label">{label}</span>
      <span className="value">{value}</span>
    </div>
  );
}
