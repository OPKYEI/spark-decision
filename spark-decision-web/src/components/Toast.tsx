import { useEffect, useState } from "react";

type ToastFn = (text: string) => void;

let showFn: ToastFn = () => {};
export const toast: ToastFn = (text) => showFn(text);

/** Drop one of these somewhere near the root of the app. */
export function ToastHost() {
  const [text, setText] = useState<string | null>(null);

  useEffect(() => {
    showFn = (t: string) => setText(t);
    return () => {
      showFn = () => {};
    };
  }, []);

  useEffect(() => {
    if (!text) return;
    const id = setTimeout(() => setText(null), 2400);
    return () => clearTimeout(id);
  }, [text]);

  if (!text) return null;
  return <div className="toast">{text}</div>;
}
