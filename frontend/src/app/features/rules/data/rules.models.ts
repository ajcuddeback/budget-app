import { MessageKey } from '../../../core/i18n/messages';

/** How a rule's text is compared with a row's payee. Always ignoring case; never a pattern. */
export type RuleMatchKind = 'CONTAINS' | 'STARTS_WITH' | 'EXACT';

export const RULE_MATCH_KINDS: readonly RuleMatchKind[] = ['CONTAINS', 'STARTS_WITH', 'EXACT'];

/** The latest *Apply to past rows* that has not been undone. */
export interface RuleRun {
  id: string;
  filed: number;
  createdAt: string;
}

/**
 * A rule, in its place in the order (`docs/features/transaction-rules.md`). Amounts are strings,
 * sizes rather than signs (ADR-0006).
 */
export interface Rule {
  id: string;
  position: number;
  matchKind: RuleMatchKind;
  /** The rule's text, or the payee's own name for a rule the check-in wrote. */
  matchText: string;
  payeeId: string | null;
  accountId: string | null;
  accountName: string | null;
  amountMin: string | null;
  amountMax: string | null;
  categoryId: string | null;
  categoryName: string | null;
  categoryArchived: boolean;
  renameTo: string | null;
  lastRun: RuleRun | null;
  version: number;
  /** #161: files a matching row as money moved to or from this investment. Absent before. */
  investmentId?: string | null;
  investmentName?: string | null;
}

/** What a rule matches and does. Every optional field absent means "none". */
export interface RuleRequest {
  matchKind: RuleMatchKind;
  matchText: string;
  accountId?: string;
  amountMin?: string;
  amountMax?: string;
  categoryId?: string;
  renameTo?: string;
  /** #161: never with a category. Left out for a rule that moves no money. */
  investmentId?: string;
}

/** The "File under" field's value for an investment rather than a category (#161). */
export const RULE_MOVE_PREFIX = 'move:';

export interface ReplaceRuleRequest extends RuleRequest {
  version: number;
}

/** A row *Apply to past rows* would file. */
export interface PastRow {
  id: string;
  accountId: string;
  date: string;
  amount: string;
  payeeName: string | null;
}

export interface ApplyPreview {
  count: number;
  /** More rows than one run files; running it again files the rest. */
  more: boolean;
  limit: number;
  rows: PastRow[];
}

export interface UndoResult {
  restored: number;
  leftAlone: number;
}

/** What "Create a rule from this row" fills in. */
export interface RuleDraft {
  matchText: string;
  categoryId: string | null;
}

/** The form's value, every field a string ('' for none). */
export interface RuleFormValue {
  matchKind: RuleMatchKind;
  matchText: string;
  accountId: string;
  amountMin: string;
  amountMax: string;
  categoryId: string;
  renameTo: string;
}

export function matchKindKey(kind: RuleMatchKind): MessageKey {
  switch (kind) {
    case 'CONTAINS':
      return 'rules.kind.CONTAINS';
    case 'STARTS_WITH':
      return 'rules.kind.STARTS_WITH';
    case 'EXACT':
      return 'rules.kind.EXACT';
  }
}

/** Trimmed, and a blank field left out, so the server reads it as "none". */
export function buildRuleRequest(form: RuleFormValue): RuleRequest {
  const request: RuleRequest = { matchKind: form.matchKind, matchText: form.matchText.trim() };
  const optional = (value: string): string | undefined => {
    const trimmed = value.trim();
    return trimmed === '' ? undefined : trimmed;
  };
  const accountId = optional(form.accountId);
  const amountMin = optional(form.amountMin);
  const amountMax = optional(form.amountMax);
  const categoryId = optional(form.categoryId);
  const renameTo = optional(form.renameTo);
  if (accountId) request.accountId = accountId;
  if (amountMin) request.amountMin = amountMin;
  if (amountMax) request.amountMax = amountMax;
  if (categoryId?.startsWith(RULE_MOVE_PREFIX)) {
    request.investmentId = categoryId.slice(RULE_MOVE_PREFIX.length);
  } else if (categoryId) request.categoryId = categoryId;
  if (renameTo) request.renameTo = renameTo;
  return request;
}

/** The ids in order with one moved up (`-1`) or down (`+1`); unchanged at either end. */
export function moved(rules: readonly Rule[], index: number, delta: -1 | 1): string[] {
  const ids = rules.map((rule) => rule.id);
  const target = index + delta;
  if (index < 0 || index >= ids.length || target < 0 || target >= ids.length) {
    return ids;
  }
  [ids[index], ids[target]] = [ids[target], ids[index]];
  return ids;
}

/** An amount without trailing zeros, for a form field: `"20.0000"` → `"20"`. Never parsed. */
export function trimAmount(amount: string | null): string {
  if (amount === null) {
    return '';
  }
  return amount.includes('.') ? amount.replace(/0+$/, '').replace(/\.$/, '') : amount;
}

/** What a rule matched in the recent rows (`docs/features/rules.md`, rule 4). */
export interface RecentMatch {
  count: number;
  /** The newest row it met; null when it met none. `amount` is signed: money out is negative. */
  latest: { date: string; amount: string; currency: string; payeeName: string | null } | null;
}

/** A bill's statement name: "It pays a bill". */
export interface BillRule {
  id: string;
  billId: string;
  billName: string;
  billActive: boolean;
  matchKind: RuleMatchKind;
  matchText: string;
  accountId: string | null;
  accountName: string | null;
  /** The bill's expected amount less and plus its give or take; equal for a fixed bill. */
  amountFrom: string;
  amountTo: string;
  currency: string;
  /** A debt this bill pays: marking the bill can pay it down too. */
  debtName: string | null;
  /** The bill pays a card: no name marks it, the card payment does. */
  paysACard: boolean;
  /** Copied from a charge rule (*Remember this payee*). */
  remembered: boolean;
  recent: RecentMatch;
}

/** A remembered answer about one bank row. */
export interface BankRowRule {
  transactionId: string;
  answer: 'NONE' | 'OUTSIDE';
  date: string;
  amount: string;
  currency: string;
  payeeName: string | null;
  accountName: string;
}

/** `GET /api/rules/overview`: every kind of rule, each with what it matched recently. */
export interface RulesOverview {
  recentDays: number;
  categorise: { rule: Rule; recent: RecentMatch }[];
  bills: BillRule[];
  bankRows: BankRowRule[];
  bankRowsMore: number;
}

/** `GET /api/rules/summary`: whether the menus list Rules, and how many rules there are. */
export interface RulesSummary {
  listed: boolean;
  count: number;
}
