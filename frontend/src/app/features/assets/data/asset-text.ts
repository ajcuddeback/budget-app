import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { trimAmount } from '../../../core/money';
import {
  Asset,
  AssetKind,
  AssetValuation,
  CreateAssetRequest,
  MassUnit,
  Metal,
  UpdateAssetRequest,
} from './asset.models';

/** A sentence to render: a message key and its parameters. */
export interface Said {
  readonly key: MessageKey;
  readonly params?: MessageParams;
}

/** What a page hands in so these functions hold no locale. */
export interface Formatters {
  money(amount: string, currency: string): string;
  month(period: string): string;
  date(iso: string): string;
  /** "2 hours" from a number of seconds. */
  duration(seconds: number): string;
}

export const KIND_KEY: Readonly<Record<AssetKind, MessageKey>> = {
  PROPERTY: 'assets.kind.PROPERTY',
  VEHICLE: 'assets.kind.VEHICLE',
  PRECIOUS_METAL: 'assets.kind.PRECIOUS_METAL',
  INVESTMENT: 'assets.kind.INVESTMENT',
  OTHER: 'assets.kind.OTHER',
};

export const METAL_KEY: Readonly<Record<Metal, MessageKey>> = {
  GOLD: 'assets.metal.GOLD',
  SILVER: 'assets.metal.SILVER',
  PLATINUM: 'assets.metal.PLATINUM',
  PALLADIUM: 'assets.metal.PALLADIUM',
};

/** Each metal's design token, as a CSS value: its chart line and its swatch (design/README.md). */
export const METAL_COLOR: Readonly<Record<Metal, string>> = {
  GOLD: 'var(--color-metal-gold)',
  SILVER: 'var(--color-metal-silver)',
  PLATINUM: 'var(--color-metal-platinum)',
  PALLADIUM: 'var(--color-metal-palladium)',
};

export const UNIT_KEY: Readonly<Record<MassUnit, MessageKey>> = {
  TROY_OUNCE: 'assets.unit.TROY_OUNCE',
  GRAM: 'assets.unit.GRAM',
};

/**
 * `'62.200000'` → `'62.2'`: a quantity or purity with its trailing zeros off. String surgery, never
 * a parse, as `trimAmount` is; unlike it, any number of decimals (a weight carries six).
 */
export function trimDecimal(text: string): string {
  if (!/^\d+\.\d+$/.test(text)) {
    return text;
  }
  return text.replace(/0+$/, '').replace(/\.$/, '');
}

/** A day older than this shows its date rather than an age. */
const DAY_SECONDS = 24 * 60 * 60;

/**
 * A car kept on its depreciation curve (#151): "Estimated: bought for $32,000.00 in Mar 2023, about
 * 15% a year". Null when no estimate is on, or a server a release behind sent no details.
 */
export function estimateSaid(asset: Asset, f: Formatters): Said | null {
  const vehicle = asset.vehicle;
  if (
    asset.estimate !== 'DEPRECIATION' ||
    !vehicle ||
    vehicle.estimateStartValue === null ||
    vehicle.estimateStartDate === null ||
    vehicle.estimateRate === null
  ) {
    return null;
  }
  return {
    key: vehicle.estimateFrom === 'VALUE' ? 'assets.estimated.value' : 'assets.estimated.purchase',
    params: {
      price: f.money(vehicle.estimateStartValue, asset.currency),
      month: f.month(vehicle.estimateStartDate.slice(0, 7)),
      rate: trimDecimal(vehicle.estimateRate),
    },
  };
}

/** Where the value came from, and how old it is: "Updated Nov 2026", "Spot $2,341.10/oz, 2 hours ago". */
export function valueSource(asset: Asset, f: Formatters, now: Date): Said {
  const estimated = estimateSaid(asset, f);
  if (estimated !== null) {
    return estimated;
  }
  if (asset.valuation === 'LIVE_PRICE') {
    if (asset.price === null) {
      return { key: 'assets.noPriceYet' };
    }
    const price = f.money(asset.price.price, asset.price.currency);
    const seconds = Math.max(
      0,
      Math.floor((now.getTime() - new Date(asset.price.takenAt).getTime()) / 1000),
    );
    return seconds < DAY_SECONDS
      ? { key: 'assets.spotAgo', params: { price, age: f.duration(Math.max(seconds, 60)) } }
      : { key: 'assets.spotOn', params: { price, date: f.date(asset.price.takenAt) } };
  }
  if (asset.valuation === 'HOLDINGS') {
    const unpriced = asset.unpricedPositions ?? 0;
    if (unpriced > 0) {
      return unpriced === 1
        ? { key: 'assets.invest.unpricedOne' }
        : { key: 'assets.invest.unpriced', params: { count: unpriced } };
    }
    if (asset.valueAsOf === null) {
      return asset.value === null
        ? { key: 'assets.invest.noneYet' }
        : { key: 'assets.invest.fromHoldings' };
    }
  }
  if (asset.valueSource === 'BANK' && asset.valueAsOf !== null) {
    // A market value the bank reported: a valuation, never money moving (rule 32a).
    return { key: 'assets.invest.fromBank', params: { date: f.date(asset.valueAsOf) } };
  }
  return asset.valueAsOf === null
    ? { key: 'assets.noValue' }
    : { key: 'assets.updated', params: { month: f.month(asset.valueAsOf.slice(0, 7)) } };
}

/** "2 troy oz of gold · purity 0.9167". Null for anything that is not a metal holding. */
export function holdingSaid(asset: Asset): Said | null {
  if (asset.metal === null || asset.quantity === null || asset.unit === null) {
    return null;
  }
  return {
    key: asset.unit === 'GRAM' ? 'assets.holdingGrams' : 'assets.holdingOunces',
    params: { quantity: trimDecimal(asset.quantity), purity: trimDecimal(asset.purity ?? '') },
  };
}

/** The equity line, or why there is none. Null when the asset secures no debt. */
export function equitySaid(asset: Asset, f: Formatters): Said | null {
  if (asset.debtId === null || asset.debtName === null) {
    return null;
  }
  const owed =
    asset.debtBalance !== null && asset.debtCurrency !== null
      ? f.money(asset.debtBalance, asset.debtCurrency)
      : '';
  if (asset.equity !== null) {
    return {
      key: 'assets.equity',
      params: { equity: f.money(asset.equity, asset.currency), owed, debt: asset.debtName },
    };
  }
  return {
    key:
      asset.equityReason === 'currency-differs' ? 'assets.equityCurrency' : 'assets.equityNoValue',
    params: { owed, debt: asset.debtName },
  };
}

/** The debt page's line: "Home equity $142,000.00 · value $410,000.00, owed $268,000.00, updated Nov 2026". */
export function debtEquitySaid(asset: Asset, f: Formatters): Said | null {
  if (asset.equity === null || asset.value === null || asset.debtBalance === null) {
    return null;
  }
  const params = {
    name: asset.name,
    equity: f.money(asset.equity, asset.currency),
    value: f.money(asset.value, asset.currency),
    owed: f.money(asset.debtBalance, asset.debtCurrency ?? asset.currency),
  };
  return asset.valueAsOf === null
    ? { key: 'debt.detail.equityLive', params }
    : {
        key: 'debt.detail.equity',
        params: { ...params, month: f.month(asset.valueAsOf.slice(0, 7)) },
      };
}

/** What the asset form holds. Every field is the text a person typed. */
export interface AssetFormValue {
  name: string;
  kind: AssetKind;
  valuation: AssetValuation;
  value: string;
  valueAsOf: string;
  currency: string;
  metal: Metal | '';
  quantity: string;
  unit: MassUnit;
  purity: string;
  debtId: string;
  note: string;
  /** A new metal holding only (#103): what was paid, and the account it came From. */
  paid: string;
  paidFrom: string;
}

function trimmed(text: string): string | undefined {
  const value = text.trim();
  return value === '' ? undefined : value;
}

/** The create body. Metal facts only for a metal; a value only for a manual valuation. */
export function buildCreateAsset(form: AssetFormValue): CreateAssetRequest {
  const metal = form.kind === 'PRECIOUS_METAL';
  const investment = form.kind === 'INVESTMENT';
  if (investment && form.valuation === 'HOLDINGS') {
    // Valued from what it holds: no value to type, and its positions come next (#99).
    return {
      name: form.name.trim(),
      kind: form.kind,
      valuation: 'HOLDINGS',
      ...optional('currency', trimmed(form.currency)),
      ...optional('debtId', trimmed(form.debtId)),
      ...optional('note', trimmed(form.note)),
    };
  }
  const manual = form.valuation === 'MANUAL' || investment;
  return {
    name: form.name.trim(),
    kind: form.kind,
    valuation: metal ? form.valuation : 'MANUAL',
    ...(manual || !metal ? { value: form.value.trim(), valueAsOf: form.valueAsOf } : {}),
    ...(manual || !metal ? optional('currency', trimmed(form.currency)) : {}),
    ...(metal
      ? {
          metal: form.metal === '' ? undefined : form.metal,
          quantity: form.quantity.trim(),
          unit: form.unit,
          purity: form.purity.trim(),
          ...optional('paid', trimmed(form.paid)),
          ...(trimmed(form.paid) ? optional('paidFromAccountId', trimmed(form.paidFrom)) : {}),
        }
      : {}),
    ...optional('debtId', trimmed(form.debtId)),
    ...optional('note', trimmed(form.note)),
  };
}

/**
 * The PATCH body: only what changed, so a field nobody touched is never sent. A new value is
 * sent with its date, and only when one of the two moved.
 */
export function buildUpdateAsset(asset: Asset, form: AssetFormValue): UpdateAssetRequest {
  const request: UpdateAssetRequest = { version: asset.version };
  if (form.name.trim() !== asset.name) {
    request.name = form.name.trim();
  }
  const valuation =
    asset.kind === 'PRECIOUS_METAL' || asset.kind === 'INVESTMENT' ? form.valuation : 'MANUAL';
  if (valuation !== asset.valuation) {
    request.valuation = valuation;
  }
  if (valuation === 'MANUAL') {
    const value = form.value.trim();
    const changedValue = asset.value === null || trimAmount(asset.value) !== trimAmount(value);
    // Leaving another valuation for a typed value always carries the value (#99).
    if (
      changedValue ||
      valuation !== asset.valuation ||
      form.valueAsOf !== (asset.valueAsOf ?? '')
    ) {
      request.value = value;
      request.valueAsOf = form.valueAsOf;
    }
  }
  if (asset.kind === 'PRECIOUS_METAL') {
    if (form.metal !== '' && form.metal !== asset.metal) {
      request.metal = form.metal;
    }
    if (trimDecimal(form.quantity.trim()) !== trimDecimal(asset.quantity ?? '')) {
      request.quantity = form.quantity.trim();
    }
    if (form.unit !== asset.unit) {
      request.unit = form.unit;
    }
    if (trimDecimal(form.purity.trim()) !== trimDecimal(asset.purity ?? '')) {
      request.purity = form.purity.trim();
    }
  }
  const debtId = trimmed(form.debtId) ?? null;
  if (debtId !== asset.debtId) {
    request.debtId = debtId;
  }
  const note = trimmed(form.note) ?? null;
  if (note !== asset.note) {
    request.note = note;
  }
  return request;
}

function optional<K extends string>(key: K, value: string | undefined): Partial<Record<K, string>> {
  return value === undefined ? {} : ({ [key]: value } as Record<K, string>);
}
