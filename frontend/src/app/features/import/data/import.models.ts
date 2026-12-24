/**
 * File import, as the API speaks it (docs/features/file-import.md, ADR-0037, ADR-0038).
 *
 * **Every amount is a string and stays a string** (ADR-0006). Nothing in this feature parses one:
 * money in, money out and the two balances are the server's arithmetic, formatted for display and
 * never added up here.
 */

export type ImportFormat = 'CSV' | 'OFX' | 'QIF';

export const COLUMN_ROLES = [
  'DATE',
  'AMOUNT',
  'DEBIT',
  'CREDIT',
  'DIRECTION',
  'PAYEE',
  'NOTE',
  'REFERENCE',
  'CURRENCY',
] as const;

export type ColumnRole = (typeof COLUMN_ROLES)[number];

/** The date formats the server allows — an allowlist, never a pattern somebody types. */
export const DATE_FORMATS = [
  'uuuu-MM-dd',
  'dd/MM/uuuu',
  'MM/dd/uuuu',
  'd/M/uuuu',
  'M/d/uuuu',
  'dd.MM.uuuu',
  'dd-MM-uuuu',
  'uuuuMMdd',
  'M/d/yy',
  "M/d'yy",
  'd/M/yy',
] as const;

export const DELIMITERS = [',', ';', '\t', '|'] as const;

/** `''` is "none". */
export const GROUPING_SEPARATORS = ['', ',', '.', ' ', ' ', ' ', "'"] as const;

/**
 * What the person told us about the file. Every field is optional; which ones are *sent* depends on
 * the format, and {@link import-data.ts}'s `optionsFor` is the only place that decides — the
 * server refuses an option that does not apply rather than ignoring it.
 */
export interface ImportOptions {
  charset?: string;
  delimiter?: string;
  headerRow?: number;
  dateFormat?: string;
  decimalSeparator?: string;
  groupingSeparator?: string;
  invertSign?: boolean;
  columns?: Record<string, ColumnRole>;
  directionIn?: string;
  directionOut?: string;
  saveMapping?: boolean;
}

/**
 * The file and what to do with it. **There is no file-name field** (decision 4): file names carry
 * account numbers and holders' names, and the server refuses an unknown property.
 */
export interface ImportRequest {
  accountId: string;
  format: ImportFormat;
  /** Base64, strict, no line breaks. The bytes are never parsed in the browser. */
  file: string;
  options?: ImportOptions;
}

export interface CommitRequest extends ImportRequest {
  previewDigest: string;
  suspectedDuplicates: 'EXCLUDE' | 'INCLUDE';
  /** Only ever names suspected rows; naming any other kind is a `400`. */
  overrides?: { row: number; include: boolean }[];
  /** #57: one answer per likely match. Absent for an older server, which skips them. */
  answers?: SameOneAnswerRequest[];
  /** #65: one answer per card question the person was asked. */
  cardPayments?: CardPaymentAnswerRequest[];
  /** #97: rows saved as the file has them, with no rule applied. Absent, every rule applies. */
  skipRules?: number[];
}

export type SameOne = 'SAME' | 'NEW' | 'SKIP';

export interface SameOneAnswerRequest {
  row: number;
  sameOne: SameOne;
}

export type CardAnswerKind = 'CARD' | 'SPLIT' | 'NOT_CARD' | 'PAIR';

export interface CardPart {
  cardAccountId: string;
  /** A decimal string (ADR-0006). */
  amount: string;
}

export interface CardPaymentAnswerRequest {
  row: number;
  kind: CardAnswerKind;
  cardAccountId?: string;
  parts?: CardPart[];
}

/** The recorded row a suspected line resembles (#57). */
export interface LikelyMatch {
  transactionId: string;
  date: string;
  payeeName: string | null;
  amount: string;
  adoptable: { date: boolean; payee: boolean };
  /** False when the recorded row is a statement line of its own: only New one or Skip. */
  sameOffered: boolean;
}

export interface CardPairWith {
  transactionId: string;
  date: string;
  accountId?: string;
  accountName?: string;
}

export interface OfferedCard {
  accountId: string;
  name: string;
  lastFour: string | null;
  pairWith: CardPairWith | null;
}

/** `BANK`: an outgoing line in a non-card account. `CARD`: an incoming line on a card. */
export interface CardPaymentQuestion {
  side: 'BANK' | 'CARD';
  suggested: string | null;
  why: 'RULE' | 'LAST_FOUR' | 'ISSUER' | null;
  cards: OfferedCard[];
  pairWith: CardPairWith | null;
}

/** A row asked a card question; new rows included. */
export interface CardPaymentRow {
  row: number;
  date: string;
  amount: string;
  payeeName: string | null;
  cardPayment: CardPaymentQuestion;
}

/** A card payment rule: the payee text that suggests a card. */
export interface ImportCardRule {
  id: string;
  cardAccountId: string;
  pattern: string;
  createdAt: string;
}

export type ImportNeed = 'CHARSET' | 'MAPPING' | 'DATE_FORMAT';

export interface ImportAttention {
  row: number;
  kind: 'SUSPECTED_DUPLICATE' | 'DUPLICATE' | 'UNREADABLE';
  date: string | null;
  amount: string | null;
  payeeName: string | null;
  /** For an unreadable row: its `row-*` code. */
  code: string | null;
  column: number | null;
  /** The offending cell, cut to 64 characters — the person's own data, so they can find it. */
  text: string | null;
  resembles: { transactionId: string; date: string } | null;
  /** #57. Absent from a server a release behind. */
  likelyMatch?: LikelyMatch | null;
}

export interface ImportSample {
  row: number;
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  note: string | null;
  payeeCut: boolean;
  noteCut: boolean;
}

export interface CsvSuggestion {
  delimiter: string;
  headerRow: number;
  dateFormat: string | null;
  dateFormatCandidates: string[];
  decimalSeparator: string;
  groupingSeparator: string | null;
  columns: Record<string, ColumnRole>;
}

export interface CsvInfo {
  columnCount: number;
  headerLabels: string[];
  firstRecords: string[][];
  suggested: CsvSuggestion;
  /** `null` when there is no saved mapping, or no header to compare it with. */
  mappingMatchesSaved: boolean | null;
}

export interface ImportPreview {
  /** `null` while a question is open: nothing was classified, so there is nothing to commit. */
  previewDigest: string | null;
  account: { id: string; name: string; lastFour: string | null; currency: string };
  format: ImportFormat;
  decodedBytes: number;
  charset: string | null;
  charsetSource: 'BOM' | 'DECLARED' | 'CHOSEN' | 'DETECTED' | null;
  charsetCandidates: { charset: string; samples: string[] }[];
  charsetsAllowed: string[];
  suggestedCharset: string | null;
  dateFormat: string | null;
  dateFormatSource: 'CHOSEN' | 'DETECTED' | null;
  dateFormatCandidates: string[];
  needs: ImportNeed[];
  statement: {
    from: string | null;
    to: string | null;
    /** OFX `LEDGERBAL`: "your bank says". Never stored. */
    bankClosingBalance: string | null;
    accountHint: 'MATCHES' | 'DIFFERS' | 'UNKNOWN';
  } | null;
  counts: {
    read: number;
    new: number;
    duplicate: number;
    suspected: number;
    unreadable: number;
    zero: number;
  } | null;
  totals: { moneyIn: string; moneyOut: string; currency: string } | null;
  balanceNow: string | null;
  balanceAfter: string | null;
  balanceAfterWithSuspected: string | null;
  attention: ImportAttention[];
  attentionTruncated: boolean;
  sample: ImportSample[];
  identical: { date: string; amount: string; payeeName: string | null; count: number }[];
  reusedIdentifier: boolean;
  textCut: boolean;
  csv: CsvInfo | null;
  /** #65: every row asked a card question (at most 500). Absent from an older server. */
  cardPayments?: CardPaymentRow[];
  cardPaymentsTruncated?: boolean;
  /** #97: rows a rule will file or rename if saved as a plain row. Absent from an older server. */
  rules?: RuledRow[];
  rulesTruncated?: boolean;
}

/** A row one of the household's rules will file or rename (`transaction-rules.md` rule 6). */
export interface RuledRow {
  row: number;
  date: string;
  amount: string;
  payeeName: string | null;
  ruleId: string;
  /** The rule's text, as written. */
  matchText: string | null;
  /** `null` when the rule only renames. */
  categoryId: string | null;
  categoryName: string | null;
  renameTo: string | null;
}

/** One committed import. No file name: none is kept. */
export interface ImportBatch {
  id: string;
  accountId: string;
  accountName: string;
  format: ImportFormat;
  imported: number;
  duplicate: number;
  excluded: number;
  unreadable: number;
  zero: number;
  importedBy: string | null;
  createdAt: string;
  /** How many rows an undo would remove now. */
  removable: number;
  /** #57: rows that took a bank line over. Absent from an older server. */
  adopted?: number;
  /** #65: card transfers written plus pairs made. Absent from an older server. */
  cardPayments?: number;
}

export interface ImportHistory {
  content: ImportBatch[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** An account's saved CSV mapping. */
export interface ImportMapping {
  accountId: string;
  delimiter: string;
  charset: string | null;
  headerRow: number;
  dateFormat: string;
  decimalSeparator: string;
  groupingSeparator: string | null;
  invertSign: boolean;
  columns: Record<string, ColumnRole>;
  directionIn: string | null;
  directionOut: string | null;
  labels: Record<string, string>;
  updatedAt: string;
  version: number;
}
