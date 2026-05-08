import { useEffect, type ReactNode } from "react";

interface SheetProps {
  open: boolean;
  title?: string;
  children: ReactNode;
  onClose: () => void;
}

/** Bottom-sheet modal. Tap-the-backdrop and Escape both dismiss. */
export function Sheet({ open, title, children, onClose }: SheetProps) {
  useEffect(() => {
    if (!open) return;
    const handler = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    window.addEventListener("keydown", handler);
    return () => window.removeEventListener("keydown", handler);
  }, [open, onClose]);

  if (!open) return null;
  return (
    <div
      className="sheet-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      role="dialog"
      aria-modal="true"
    >
      <div className="sheet">
        {title && <h2>{title}</h2>}
        {children}
      </div>
    </div>
  );
}
