/**
 * Assets, equity and net worth (docs/features/assets.md). `AssetResponses.java` is the contract.
 *
 * Amounts, quantities and purities are **strings** (ADR-0006) and are never parsed into numbers
 * here: the server computes every figure, the browser states it.
 */

export type AssetKind = 'PROPERTY' | 'VEHICLE' | 'PRECIOUS_METAL' | 'INVESTMENT' | 'OTHER';
/** `HOLDINGS`: an investment valued from its positions (#99). */
export type AssetValuation = 'MANUAL' | 'LIVE_PRICE' | 'HOLDINGS';
export type Metal = 'GOLD' | 'SILVER' | 'PLATINUM' | 'PALLADIUM';
export type MassUnit = 'TROY_OUNCE' | 'GRAM';
/** An automatic estimate that adds value entries to a typed home (V77, ADR-0072). */
export type AssetEstimate = 'HOUSE_PRICE_INDEX' | 'DEPRECIATION';
export type HousePriceArea = 'STATE' | 'METRO';

export const ASSET_KINDS: readonly AssetKind[] = [
  'PROPERTY',
  'VEHICLE',
  'PRECIOUS_METAL',
  'INVESTMENT',
  'OTHER',
];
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
  /**
   * Sale state (#103). Optional only because a server a release behind does not send them: absent
   * reads as not sold.
   */
  sold?: boolean;
  /** `YYYY-MM-DD`; `null` for a holding sold down under 0.6.0, with no sale on record. */
  soldOn?: string | null;
  soldAmount?: string | null;
  soldTransactionId?: string | null;
  soldAccountId?: string | null;
  /**
   * Where the value entry it is worth came from (#99): `BANK` for an investment a bank connection
   * values. Absent from a server a release behind.
   */
  valueSource?: 'MANUAL' | 'BANK' | 'INDEX' | 'ESTIMATE' | null;
  /** An investment's positions, cash included; `null` for anything else. */
  positionCount?: number | null;
  /** An investment valued from its holdings: positions held with no price. */
  unpricedPositions?: number | null;
  /** An investment a bank connection values; `null` for anything else. */
  bankLinked?: boolean | null;
  /** For a bank-valued investment, when its bank was last reached (#174); absent otherwise. */
  bankCheck?: BankCheck | null;
  /**
   * The automatic estimate adding entries to it: `HOUSE_PRICE_INDEX` for a home that follows the
   * index (#150), `DEPRECIATION` for a car on its curve (#151). Absent from a server a release behind.
   */
  estimate?: AssetEstimate | null;
  /** The index area a home follows or last followed; `null` for one that never has. */
  homeIndex?: HomeIndex | null;
  /** A vehicle's details and its estimate's settings (#151); `null` for anything else. */
  vehicle?: VehicleDetails | null;
}

/** The house price index area of a home (ADR-0072). */
export interface HomeIndex {
  area: HousePriceArea;
  placeId: string;
  /** FHFA's name; `null` once no stored index covers the area. */
  placeName: string | null;
  series: 'PURCHASE_ONLY' | 'ALL_TRANSACTIONS' | null;
  /** The quarter the current value was estimated from, `2026-Q3`; `null` when it was typed. */
  period: string | null;
  /** The last refresh moved too far, so the earlier estimate was kept. */
  heldBack: boolean;
}

/** `GET /api/house-price-index`: whether it is on, and the areas a home may follow. */
/** When Nightjar Budget last reached the bank behind a figure, and whether it is failing to now. */
export interface BankCheck {
  checkedAt: string | null;
  failing: boolean;
}

export interface HousePriceIndex {
  enabled: boolean;
  source: string;
  loadedAt: string | null;
  latest: string | null;
  states: HousePricePlace[];
  metros: HousePricePlace[];
}

export interface HousePricePlace {
  placeId: string;
  name: string;
}

export type EstimateStart = 'PURCHASE' | 'VALUE';

/** What a car is, and how its value is estimated. The VIN is only ever its last six characters. */
export interface VehicleDetails {
  modelYear: number | null;
  make: string | null;
  model: string | null;
  trim: string | null;
  vinEnding: string | null;
  purchasePrice: string | null;
  purchaseDate: string | null;
  /** What the household said; `null` when it did not say. */
  boughtNew: boolean | null;
  /** Whether the curve's first year is a new car's bigger drop, as the server worked it out. */
  newCarFirstYear: boolean;
  /** Percent a year, `"15.0"`. Kept while the estimate is off. */
  estimateRate: string | null;
  estimateFrom: EstimateStart | null;
  estimateStartValue: string | null;
  estimateStartDate: string | null;
  /**
   * While the estimate is on but the value shown is still a typed one, the day the estimate takes
   * over. Absent from a server a release behind.
   */
  estimateShowsFrom?: string | null;
}

/**
 * `PUT /api/assets/{id}/vehicle`. The details replace what is stored (absent clears); `vin`,
 * `yearlyRate`, `startFrom` and `estimate` are kept when absent, and `vin: null` forgets it.
 */
export interface UpdateVehicleRequest {
  modelYear: number | null;
  make: string | null;
  model: string | null;
  trim: string | null;
  vin?: string | null;
  purchasePrice: string | null;
  purchaseDate: string | null;
  boughtNew: boolean | null;
  yearlyRate?: string;
  startFrom?: EstimateStart;
  estimate?: AssetEstimate | null;
  version: number;
}

/** `GET /api/vin-lookup`: whether Look up is offered, and where a VIN would go. */
export interface VinLookupStatus {
  enabled: boolean;
  source: string;
}

/** What the decoder said; any part may be missing. Nothing is saved by a lookup. */
export interface VinDecoded {
  modelYear: number | null;
  make: string | null;
  model: string | null;
  trim: string | null;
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
  /** What was paid for a metal holding (#103); with {@link paidFromAccountId} the money leaves it. */
  paid?: string;
  paidFromAccountId?: string;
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
  /** Three-way like `debtId`: absent leaves it, `null` stops it, a value starts it (#150). */
  estimate?: AssetEstimate | null;
  indexArea?: HousePriceArea;
  indexPlaceId?: string;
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

/** `ALL` is the server's default and is for old clients; this app always names one (#103). */
export type AssetStatus = 'ACTIVE' | 'SOLD';

/** `POST /api/assets/{id}/sale`. `quantity` is for a metal only; absent sells all. */
export interface SellRequest {
  date: string;
  amount: string;
  quantity?: string;
  intoAccountId?: string;
}

/** The sale as the server recorded it. Both ids null means **no money moved**. */
export interface Sale {
  assetId: string;
  kind: AssetKind;
  date: string;
  received: string;
  currency: string;
  entryId: string | null;
  quantity: string | null;
  holdingQuantity: string | null;
  soldOut: boolean;
  transactionId: string | null;
  accountId: string | null;
  /** Average cost of what was sold, and the gain; `null` unless the cost is known. */
  costBasis: string | null;
  gain: string | null;
  version: number;
}

/** `GET /api/security-prices`: whether investment prices follow the feed (ADR-0071). */
export interface SecurityPrices {
  enabled: boolean;
  configured: boolean;
  source: string;
}
