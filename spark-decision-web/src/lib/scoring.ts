import {
  type Decision,
  type OfferInput,
  type OfferMetrics,
  type OfferValidity,
  type ScoreResult,
} from "./types";
import { validity } from "./metrics";

/** Single-offer scoring — same rubric as Android `scoreSingle`. */
export function scoreSingle(input: OfferInput, m: OfferMetrics): ScoreResult {
  const v = validity(input);
  if (!v.isValid) return needsReviewResult(v);

  let score = 0;
  const notes: string[] = [];

  if (input.pay < 8) {
    score -= 3;
    notes.push("Very low total pay.");
  }

  const ppm = m.payPerMile;
  if (ppm < 1) {
    score -= 3;
    notes.push("Below $1.00 per real mile.");
  } else if (ppm < 1.25) {
    notes.push("Weak mileage pay. Only take if pickup is easy and you need the order.");
  } else if (ppm < 1.5) {
    score += 2;
    notes.push("Acceptable mileage pay.");
  } else if (ppm < 2) {
    score += 3;
    notes.push("Good mileage pay.");
  } else {
    score += 4;
    notes.push("Excellent mileage pay.");
  }

  const pph = m.payPerHour;
  if (pph < 18) {
    score -= 3;
    notes.push("Low hourly pay before expenses.");
  } else if (pph < 22) {
    notes.push("Barely okay hourly pay.");
  } else if (pph < 30) {
    score += 2;
    notes.push("Good hourly pay before expenses.");
  } else {
    score += 3;
    notes.push("Excellent hourly pay before expenses.");
  }

  if (input.stops > 2) { score -= 1; notes.push("More than 2 stops adds time/risk."); }
  if (input.shopping) { score -= 1; notes.push("Shopping orders can take longer than the displayed minutes."); }
  if (input.apartment) { score -= 1; notes.push("Apartment/stairs/confusing drop-off risk."); }
  if (input.heavy) { score -= 1; notes.push("Heavy or many items."); }
  if (input.badWeather) { score -= 1; notes.push("Bad weather/night/unsafe area risk."); }

  let decision: Decision;
  let explanation: string;
  if (score >= 4 && ppm >= 1.25 && pph >= 20) {
    decision = "ACCEPT";
    explanation = "This offer looks worth taking based on pay, miles, and time.";
  } else if (score >= 2) {
    decision = "MAYBE";
    explanation = "Only take it if pickup is quick and the order is easy.";
  } else {
    decision = "REJECT";
    explanation = "This offer probably is not worth your time and vehicle cost.";
  }

  return {
    score,
    decision,
    reason: reasonFor(decision, ppm, pph, m.conservativeProfit, input.pay, m.realMiles),
    explanation,
    notes,
  };
}

/** Batch scoring — v2 rubric, different tier breakpoints than single. */
export function scoreBatch(input: OfferInput, m: OfferMetrics): ScoreResult {
  const v = validity(input);
  if (!v.isValid) return needsReviewResult(v);

  let score = 0;
  const notes: string[] = [];

  const ppm = m.payPerMile;
  if (ppm >= 2) { score += 4; notes.push("Excellent pay/mile (>= $2.00)."); }
  else if (ppm >= 1.5) { score += 3; notes.push("Good pay/mile (>= $1.50)."); }
  else if (ppm >= 1.25) { score += 2; notes.push("Acceptable pay/mile (>= $1.25)."); }
  else if (ppm < 1) { score -= 3; notes.push("Bad pay/mile (< $1.00)."); }
  else notes.push("Borderline pay/mile.");

  const pph = m.payPerHour;
  if (pph >= 30) { score += 3; notes.push("Excellent pay/hour (>= $30)."); }
  else if (pph >= 22) { score += 2; notes.push("Good pay/hour (>= $22)."); }
  else if (pph < 18) { score -= 3; notes.push("Bad pay/hour (< $18)."); }
  else notes.push("Borderline pay/hour.");

  const profit = m.conservativeProfit;
  if (profit >= 10) { score += 2; notes.push("Strong profit after vehicle cost (>= $10)."); }
  else if (profit >= 5) { score += 1; notes.push("Decent profit after vehicle cost (>= $5)."); }
  else if (profit < 0) { score -= 2; notes.push("Negative profit after vehicle cost."); }

  if (input.shopping) { score -= 1; notes.push("Shopping order."); }
  if (input.heavy) { score -= 1; notes.push("Heavy items."); }
  if (input.apartment) { score -= 1; notes.push("Apartment / confusing drop-off."); }
  if (input.badWeather) { score -= 1; notes.push("Bad weather / night."); }
  if (input.stops > 2) { score -= 1; notes.push("More than 2 stops."); }

  let decision: Decision;
  let explanation: string;
  if (score >= 4 && ppm >= 1.25 && pph >= 20) {
    decision = "ACCEPT";
    explanation = "Take it.";
  } else if (score >= 2) {
    decision = "MAYBE";
    explanation = "Only if pickup is quick.";
  } else {
    decision = "REJECT";
    explanation = "Skip.";
  }

  return {
    score,
    decision,
    reason: reasonFor(decision, ppm, pph, profit, input.pay, m.realMiles),
    explanation,
    notes,
  };
}

function needsReviewResult(v: OfferValidity): ScoreResult {
  const missing = v.missing.join(", ");
  return {
    score: Number.NEGATIVE_INFINITY,
    decision: "NEEDS_REVIEW",
    reason: `Needs review: missing ${missing}. Tap Edit to fix OCR.`,
    explanation: `Missing ${missing}.`,
    notes: [`Missing fields: ${missing}`],
  };
}

function reasonFor(
  decision: Decision,
  ppm: number,
  pph: number,
  profit: number,
  pay: number,
  realMiles: number,
): string {
  switch (decision) {
    case "ACCEPT":
      if (ppm >= 2 && pph >= 30) return "Strong offer: high $/mile and good hourly rate.";
      if (ppm >= 1.5) return "Solid $/mile with healthy profit after vehicle cost.";
      return "Good balance of $/mile, hourly rate, and profit.";
    case "MAYBE":
      if (pph >= 22 && ppm < 1.25) return "Maybe: good hourly rate but lower $/mile.";
      if (profit < 5) return "Maybe: hourly is okay but profit is thin.";
      return "Maybe: only take if pickup is quick.";
    case "REJECT":
      if (pay >= 20 && ppm < 1.25 && realMiles >= 15) {
        return "High pay, but poor $/mile after the return trip.";
      }
      if (realMiles >= 20 && profit < 5) {
        return "Reject: long route with low vehicle-adjusted profit.";
      }
      if (ppm < 1) return "Reject: below $1.00 per real mile.";
      if (profit < 0) return "Reject: loses money after vehicle cost.";
      if (pph < 18) return "Reject: hourly rate too low.";
      return "Reject: weak across pay, miles, and time.";
    case "NEEDS_REVIEW":
      return "Needs review: fix OCR fields.";
  }
}
