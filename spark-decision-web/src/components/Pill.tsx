import type { Decision } from "../lib/types";

const LABELS: Record<Decision, string> = {
  ACCEPT: "ACCEPT",
  MAYBE: "MAYBE",
  REJECT: "REJECT",
  NEEDS_REVIEW: "NEEDS REVIEW",
};

const CLASSES: Record<Decision, string> = {
  ACCEPT: "accept",
  MAYBE: "maybe",
  REJECT: "reject",
  NEEDS_REVIEW: "review",
};

export function DecisionPill({ decision }: { decision: Decision }) {
  return <span className={`pill ${CLASSES[decision]}`}>{LABELS[decision]}</span>;
}

export function BestBadge() {
  return <span className="pill best">BEST</span>;
}
