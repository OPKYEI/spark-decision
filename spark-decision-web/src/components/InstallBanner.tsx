import { useEffect, useState } from "react";

const DISMISS_KEY = "spark-decision/install-banner-dismissed";

/**
 * iOS Safari prompt: "Install on iPhone: Share → Add to Home Screen". Only renders when:
 *  - Running in Mobile Safari (UA check) AND
 *  - Not already running as an installed PWA (navigator.standalone) AND
 *  - User hasn't dismissed it before.
 *
 * On Android Chrome / desktop the browser handles `beforeinstallprompt` natively, so we stay
 * out of the way there.
 */
export function InstallBanner() {
  const [show, setShow] = useState(false);

  useEffect(() => {
    if (localStorage.getItem(DISMISS_KEY) === "1") return;
    const ua = navigator.userAgent;
    const isIOS = /iPhone|iPad|iPod/.test(ua) && !("MSStream" in window);
    const isSafari = /^((?!chrome|crios|fxios|edgios).)*safari/i.test(ua);
    type SafariNav = Navigator & { standalone?: boolean };
    const isStandalone = (navigator as SafariNav).standalone === true ||
      window.matchMedia("(display-mode: standalone)").matches;
    if (isIOS && isSafari && !isStandalone) setShow(true);
  }, []);

  if (!show) return null;

  return (
    <div className="banner">
      <span>📲 Install on iPhone: tap <strong>Share</strong> → <strong>Add to Home Screen</strong>.</span>
      <button
        onClick={() => {
          localStorage.setItem(DISMISS_KEY, "1");
          setShow(false);
        }}
        aria-label="Dismiss install banner"
      >
        ✕
      </button>
    </div>
  );
}
