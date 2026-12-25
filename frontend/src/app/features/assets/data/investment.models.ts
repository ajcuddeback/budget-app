/**
 * An investment's holdings (#99, docs/features/assets.md "Investments"). `InvestmentResponses.java`
 * is the contract. Quantities, prices and amounts are **strings** (ADR-0006) and are never parsed
 * into numbers: the server computes every figure, the browser states it.
 */

export type SecurityType = 'STOCK' | 'BOND' | 'FUND' | 'CASH' | 'OTHER';

/** The types a member may give a ticker; cash is its own line. */
export const TICKER_TYPES: readonly SecurityType[] = ['STOCK', 'FUND', 'BOND', 'OTHER'];

/** Who said a price: typed, the bank, or the opt-in feed. */
export type PriceSource = 'MANUAL' | 'BANK' | 'FEED';

export type EntryKind = 'BOUGHT' | 'SOLD';

export type HoldingsRange = '1w' | '1m' | '3m' | '1y' | 'all';

export const HOLDINGS_RANGES: readonly HoldingsRange[] = ['1w', '1m', '3m', '1y', 'all'];

export interface PositionPrice {
  price: string;
  currency: string;
  date: string;
  source: PriceSource;
}

export interface Position {
  id: string;
  /** `null` for the cash line. */
  symbol: string | null;
  name: string | null;
  type: SecurityType;
  /** `BANK` once a bank sync set its quantity. */
  source: 'MANUAL' | 'BANK';
  quantity: string;
  price: PositionPrice | null;
  /** `null` when something is held and there is no price: unpriced, not zero. */
  value: string | null;
  /** Value now less its value at the range's start; `null` when either is unknown. */
  change: string | null;
  priced: boolean;
  version: number;
}

export interface Allocation {
  type: SecurityType;
  value: string;
  /** Four decimals of one: `0.6234`. */
  share: string;
}

export interface Holdings {
  assetId: string;
  currency: string;
  range: HoldingsRange;
  positions: Position[];
  cash: Position | null;
  allocation: Allocation[];
  total: string;
  unpriced: number;
  bankLinked: boolean;
}

export interface InvestmentEntry {
  id: string;
  kind: EntryKind;
  date: string;
  quantity: string;
  source: 'MANUAL' | 'BANK';
  /** The entry the holding was created with: shown as "Owned before", never as a purchase (#90). */
  opening: boolean;
  createdAt: string;
}

export interface RecordedInvestmentEntry {
  entry: InvestmentEntry;
  positionQuantity: string;
}

/** `POST /api/assets/{id}/positions`. Cash has no `symbol` and no `price`. */
export interface CreatePositionRequest {
  symbol?: string;
  name?: string;
  type: SecurityType;
  quantity: string;
  date?: string;
  price?: string;
}

/** Partial: an absent key leaves the field alone; `name: null` clears it. */
export interface UpdatePositionRequest {
  name?: string | null;
  type?: SecurityType;
  version?: number;
}
