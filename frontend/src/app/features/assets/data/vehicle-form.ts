import { AbstractControl, ValidationErrors } from '@angular/forms';
import { trimDecimal } from './asset-text';
import { Asset, EstimateStart, UpdateVehicleRequest, VinDecoded } from './asset.models';

/**
 * A car's details form (#151): what it holds, how it starts, what it sends. Pure functions, so the
 * rules are tested without a component. Amounts and the rate stay strings (ADR-0006); a model year
 * is a whole number, not money.
 */

/** New, used, or not said: the server works "not said" out from the model year. */
export type Condition = 'unknown' | 'new' | 'used';

export interface VehicleFormValue {
  /** Empty keeps the saved VIN: the browser only ever sees its last six characters. */
  vin: string;
  forgetVin: boolean;
  modelYear: string;
  make: string;
  model: string;
  trim: string;
  purchasePrice: string;
  purchaseDate: string;
  condition: Condition;
  estimate: boolean;
  yearlyRate: string;
  startFrom: EstimateStart;
}

/** The default yearly drop (ADR-0073). */
export const DEFAULT_RATE = '15';

const VIN = /^[A-HJ-NPR-Z0-9]{17}$/;

/** As the server reads one: spaces round it dropped, letters upper-cased. */
export function normalizeVin(typed: string): string {
  return typed.trim().toUpperCase();
}

/** 17 characters, digits and capitals without I, O or Q. Empty is allowed: it keeps the saved one. */
export function vinValidator(control: AbstractControl): ValidationErrors | null {
  const value: unknown = control.value;
  if (typeof value !== 'string' || value.trim() === '') {
    return null;
  }
  return VIN.test(normalizeVin(value)) ? null : { vin: true };
}

/** Whether Look up can be asked about this text. */
export function isVin(typed: string): boolean {
  return VIN.test(normalizeVin(typed));
}

export function modelYearValidator(control: AbstractControl): ValidationErrors | null {
  const value: unknown = control.value;
  if (typeof value !== 'string' || value.trim() === '') {
    return null;
  }
  const text = value.trim();
  return /^\d{4}$/.test(text) && Number(text) >= 1900 && Number(text) <= 2100
    ? null
    : { modelYear: true };
}

/** From 5 to 40 percent, at most one decimal: text compared as text, as the server does. */
export function yearlyRateValidator(control: AbstractControl): ValidationErrors | null {
  const value: unknown = control.value;
  if (typeof value !== 'string' || value.trim() === '') {
    return null;
  }
  const text = value.trim();
  if (!/^\d{1,2}(\.\d)?$/.test(text)) {
    return { yearlyRate: true };
  }
  const [whole, tenth = '0'] = text.split('.');
  const tenths = Number(whole) * 10 + Number(tenth);
  return tenths >= 50 && tenths <= 400 ? null : { yearlyRate: true };
}

/**
 * The curve's start, when nothing was chosen before: a typed value later than the purchase is the
 * better start (#151), otherwise the purchase.
 */
function defaultStart(asset: Asset): EstimateStart {
  const bought = asset.vehicle?.purchaseDate ?? null;
  const typedLater =
    asset.valueSource === 'MANUAL' &&
    asset.valueAsOf !== null &&
    bought !== null &&
    asset.valueAsOf > bought;
  return typedLater ? 'VALUE' : 'PURCHASE';
}

/** The form as the asset stands. */
export function vehicleFormFrom(asset: Asset): VehicleFormValue {
  const vehicle = asset.vehicle ?? null;
  const said = vehicle?.boughtNew ?? null;
  return {
    vin: '',
    forgetVin: false,
    modelYear: vehicle?.modelYear == null ? '' : String(vehicle.modelYear),
    make: vehicle?.make ?? '',
    model: vehicle?.model ?? '',
    trim: vehicle?.trim ?? '',
    purchasePrice: vehicle?.purchasePrice == null ? '' : trimDecimal(vehicle.purchasePrice),
    purchaseDate: vehicle?.purchaseDate ?? '',
    condition: said === true ? 'new' : said === false ? 'used' : 'unknown',
    estimate: asset.estimate === 'DEPRECIATION',
    yearlyRate: vehicle?.estimateRate == null ? DEFAULT_RATE : trimDecimal(vehicle.estimateRate),
    startFrom: vehicle?.estimateFrom ?? defaultStart(asset),
  };
}

function textOrNull(text: string): string | null {
  return text.trim() === '' ? null : text.trim();
}

/** The request: the details replace what is stored; the VIN and the estimate say only a change. */
export function buildVehicleRequest(asset: Asset, form: VehicleFormValue): UpdateVehicleRequest {
  const request: UpdateVehicleRequest = {
    modelYear: form.modelYear.trim() === '' ? null : Number(form.modelYear.trim()),
    make: textOrNull(form.make),
    model: textOrNull(form.model),
    trim: textOrNull(form.trim),
    purchasePrice: textOrNull(form.purchasePrice),
    purchaseDate: textOrNull(form.purchaseDate),
    boughtNew: form.condition === 'new' ? true : form.condition === 'used' ? false : null,
    version: asset.version,
  };
  if (form.forgetVin) {
    request.vin = null;
  } else if (form.vin.trim() !== '') {
    request.vin = normalizeVin(form.vin);
  }
  if (form.yearlyRate.trim() !== '') {
    request.yearlyRate = form.yearlyRate.trim();
  }
  if (form.estimate) {
    request.estimate = 'DEPRECIATION';
    request.startFrom = form.startFrom;
  } else if (asset.estimate === 'DEPRECIATION') {
    request.estimate = null;
  }
  return request;
}

/** A lookup fills only what it knew; what the member typed stays where it knew nothing. */
export function applyDecoded(form: VehicleFormValue, decoded: VinDecoded): VehicleFormValue {
  return {
    ...form,
    modelYear: decoded.modelYear === null ? form.modelYear : String(decoded.modelYear),
    make: decoded.make ?? form.make,
    model: decoded.model ?? form.model,
    trim: decoded.trim ?? form.trim,
  };
}

/** "2021 Honda Civic EX", or null with nothing to say. */
export function vehicleTitle(asset: Asset): string | null {
  const vehicle = asset.vehicle;
  if (!vehicle) {
    return null;
  }
  const parts = [
    vehicle.modelYear === null ? null : String(vehicle.modelYear),
    vehicle.make,
    vehicle.model,
    vehicle.trim,
  ].filter((part): part is string => part !== null && part !== '');
  return parts.length === 0 ? null : parts.join(' ');
}
