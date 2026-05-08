export type Tab = "single" | "batch" | "trips" | "settings";

interface BottomNavProps {
  active: Tab;
  onChange: (tab: Tab) => void;
}

const TABS: { id: Tab; label: string; icon: string }[] = [
  { id: "single", label: "Single", icon: "🏷" },
  { id: "batch", label: "Batch", icon: "▦" },
  { id: "trips", label: "Trips", icon: "⏱" },
  { id: "settings", label: "Settings", icon: "⚙︎" },
];

export function BottomNav({ active, onChange }: BottomNavProps) {
  return (
    <nav className="bottom-nav" aria-label="Primary">
      {TABS.map((t) => (
        <button
          key={t.id}
          className={t.id === active ? "active" : undefined}
          onClick={() => onChange(t.id)}
          aria-current={t.id === active ? "page" : undefined}
        >
          <span className="nav-icon" aria-hidden>{t.icon}</span>
          <span>{t.label}</span>
        </button>
      ))}
    </nav>
  );
}
