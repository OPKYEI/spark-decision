import {
  type Allocation,
  type Calibration,
  type OcrStatus,
  type OfferInput,
  type OfferMetrics,
  type OfferValidity,
  type Settings,
  calibrationHasData,
} from "./types";

export function validity(input: OfferInput): OfferValidity {
  const missing: string[] = [];
  if (input.pay <= 0) missing.push("pay");
  if (input.sparkMiles <= 0) missing.push("miles");
  if (input.sparkMinutes <= 0) missing.push("minutes");
  if (input.stops <= 0) missing.push("stops");
  return { missing, isValid: missing.length === 0 };
}

export function ocrStatus(input: OfferInput): OcrStatus {
  if (!validity(input).isValid) return "NEEDS_REVIEW";

  const realMiles = input.roundTrip ? input.sparkMiles * 2 : input.sparkMiles;
  const totalMin = Math.max(input.sparkMinutes + input.extraMinutes, 1);
  const pph = input.pay / (totalMin / 60);

  if (pph > 100) return "CHECK_OCR";
  if (input.pay >= 20 && realMiles < 2) return "CHECK_OCR";
  if (input.sparkMinutes >= 1 && input.sparkMinutes <= 3 && input.pay >= 15) return "CHECK_OCR";
  if (realMiles > 0 && input.pay / realMiles > 5 && input.pay >= 15) return "CHECK_OCR";

  return "OK";
}

export function metrics(
  input: OfferInput,
  settings: Settings,
  calibration: Calibration,
): OfferMetrics {
  const hasMiles = input.sparkMiles > 0;
  const hasMinutes = input.sparkMinutes > 0;
  const multiplier = calibrationHasData(calibration) ? calibration.milesMultiplier : 2;
  const miles = input.roundTrip ? input.sparkMiles * multiplier : input.sparkMiles;
  const minutes = Math.max(input.sparkMinutes + input.extraMinutes, 1);
  const hours = minutes / 60;
  const ppm = hasMiles && miles > 0 ? input.pay / miles : 0;
  const pph = hasMinutes && hours > 0 ? input.pay / hours : 0;
  const gasCost = hasMiles ? miles * (settings.gasPricePerGallon / settings.mpg) : 0;
  const totalVehicleReserve = hasMiles ? miles * settings.vehicleCostPerMile : 0;
  const carReserve = Math.max(totalVehicleReserve - gasCost, 0);

  return {
    realMiles: hasMiles ? miles : 0,
    totalMinutes: hasMinutes ? minutes : 0,
    payPerMile: ppm,
    payPerHour: pph,
    gasCost,
    gasProfit: hasMiles ? input.pay - gasCost : 0,
    conservativeVehicleCost: totalVehicleReserve,
    conservativeProfit: hasMiles ? input.pay - totalVehicleReserve : 0,
    cashAfterGas: hasMiles ? input.pay - gasCost : 0,
    gasReserve: gasCost,
    totalVehicleReserve,
    carReserve,
    hasFullRoute: hasMiles && hasMinutes,
  };
}

export function allocationFor(m: OfferMetrics, settings: Settings): Allocation {
  const gross = m.gasProfit + m.gasCost; // = pay
  const car = Math.max(m.totalVehicleReserve - m.gasCost, 0);
  const profitAfterVehicleCost = gross - m.totalVehicleReserve;
  const tax = settings.taxReserveEnabled
    ? Math.max(profitAfterVehicleCost * settings.taxReservePercent, 0)
    : 0;
  return {
    grossPay: gross,
    gasReserve: m.gasCost,
    carReserve: car,
    taxReserve: tax,
    safeToSpendProfit: profitAfterVehicleCost - tax,
  };
}
