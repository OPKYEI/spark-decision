import { useEffect, useState } from "react";
import { BottomNav, type Tab } from "./components/BottomNav";
import { InstallBanner } from "./components/InstallBanner";
import { ToastHost } from "./components/Toast";
import { useAppStore } from "./lib/store";
import { BatchScreen } from "./screens/BatchScreen";
import { SettingsScreen } from "./screens/SettingsScreen";
import { SingleScreen } from "./screens/SingleScreen";
import { TripsScreen } from "./screens/TripsScreen";

export default function App() {
  const hydrated = useAppStore((s) => s.hydrated);
  const hydrate = useAppStore((s) => s.hydrate);
  const [tab, setTab] = useState<Tab>("single");

  useEffect(() => {
    void hydrate();
  }, [hydrate]);

  if (!hydrated) {
    return (
      <div className="app">
        <div className="screen"><p className="subtitle">Loading…</p></div>
      </div>
    );
  }

  return (
    <div className="app">
      <InstallBanner />
      <main className="app-content">
        {tab === "single" && <SingleScreen goToTrips={() => setTab("trips")} />}
        {tab === "batch" && <BatchScreen goToTrips={() => setTab("trips")} />}
        {tab === "trips" && <TripsScreen />}
        {tab === "settings" && <SettingsScreen />}
      </main>
      <BottomNav active={tab} onChange={setTab} />
      <ToastHost />
    </div>
  );
}
