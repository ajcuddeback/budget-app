/**
 * Assets, equity and net worth (docs/features/assets.md). `AssetResponses.java` is the contract.
 *
 * Amounts, quantities and purities are **strings** (ADR-0006) and are never parsed into numbers
 * here: the server computes every figure, the browser states it.
 */

export type AssetKind = 'PROPERTY' | 'VEHICLE' | 'PRECIOUS_METAL' | 'OTHER';
export type AssetValuation = 'MANUAL' | 'LIVE_PRICE';
export type Metal = 'GOLD' | 'SILVER' | 'PLATINUM' | 'PALLADIUM';
export type MassUnit = 'TROY_OUNCE' | 'GRAM';

export const ASSET_KINDS: readonly AssetKind[] = ['PROPERTY', 'VEHICLE', 'PRECIOUS_METAL', 'OTHER'];
export const METALS: readonly Metal[] = ['GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM'];
export const MASS_UNITS: readonly MassUnit[] = ['TROY_OUNCE', 'GRAM'];

/** A spot price per troy ounce, and when the provider said it was true. */
export interface SpotPrice {
  price: string;
  currency: string;
  takenAt: string;
}

export interface Asset {
  id: string;
  name: string;
  kind: AssetKind;
  currency: string;
  valuation: AssetValuation;
  /** `null` for a live-priced holding with no stored price yet — not zero. */
  value: string | null;
  /** The day a typed value was true; `null` for a live price. */
  valueAsOf: string | null;
  metal: Metal | null;
  quantity: string | null;
  unit: MassUnit | null;
  purity: string | null;
  price: SpotPrice | null;
  debtId: string | null;
  debtName: string | null;
  debtBalance: string | null;
  debtCurrency: string | null;
  /** Value less the secured debt's balance; `null` with {@link equityReason} otherwise. */
  equity: string | null;
  equityReason: 'no-debt' | 'no-value' | 'currency-differs' | null;
  note: string | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CreateAssetRequest {
  name: string;
  kind: AssetKind;
  valuation: AssetValuation;
  value?: string;
  valueAsOf?: string;
  currency?: string;
  metal?: Metal;
  quantity?: string;
  unit?: MassUnit;
  purity?: string;
  debtId?: string;
  note?: string;
}

/** Partial: an absent key leaves the field alone; `debtId: null` and `note: null` clear it. */
export interface UpdateAssetRequest {
  name?: string;
  valuation?: AssetValuation;
  value?: string;
  valueAsOf?: string;
  metal?: Metal;
  quantity?: string;
  unit?: MassUnit;
  purity?: string;
  debtId?: string | null;
  note?: string | null;
  version: number;
}

export interface KindTotal {
  kind: AssetKind;
  total: string;
  count: number;
}

export interface NotInTotal {
  part: 'ASSET' | 'ACCOUNT' | 'DEBT';
  id: string;
  name: string;
  amount: string;
  currency: string;
}

export interface TrendPoint {
  /** `YYYY-MM`. */
  month: string;
  asOf: string;
  assets: string;
}

export interface NetWorth {
  currency: string;
  netWorth: string;
  assets: string;
  accounts: string;
  debts: string;
  assetsByKind: KindTotal[];
  notInTotal: NotInTotal[];
  trend: TrendPoint[];
  assetCount: number;
}

export interface MetalPriceRow {
  metal: Metal;
  symbol: string;
  price: string;
  currency: string;
  takenAt: string;
}

export interface MetalPrices {
  enabled: boolean;
  source: string;
  prices: MetalPriceRow[];
}
