/**
 * Over by, named by account, and the rule-based tips (docs/features/money-flow.md, "Over by",
 * "Tips"; #30, #31). Every amount is a string in `currency`, the household's base currency, and
 * every sentence is rendered here from the figures: the server sends none.
 */

export type AccountType = 'CHECKING' | 'SAVINGS' | 'CREDIT_CARD' | 'CASH' | 'INVESTMENT';

/** A savings account that holds enough to cover a bank account's share. Advice only. */
export interface CoverFrom {
  readonly accountId: string;
  readonly accountName: string;
  readonly balance: string;
}

/** One account's share of the spending past the plan. */
export interface OverByLine {
  readonly accountId: string;
  readonly accountName: string;
  readonly accountType: AccountType | string;
  readonly amount: string;
  readonly coverFrom: CoverFrom | null;
  /** A card's next due date, this month only. */
  readonly dueDate: string | null;
  /** What a card owes in all, this month only. */
  readonly owed: string | null;
  /** `false` is the flag: the pay before the due date won't cover what the card owes. */
  readonly incomeCovers: boolean | null;
}

/** `amount = fromSpending + planned`; `fromSpending = Σ accounts + notFromAnAccount`. */
export interface OverBy {
  readonly amount: string;
  readonly fromSpending: string;
  /** The plan itself needs this beyond income. No money has moved for it. */
  readonly planned: string;
  readonly notFromAnAccount: string;
  readonly accounts: readonly OverByLine[];
}

export interface CardShare {
  readonly accountId: string;
  readonly accountName: string;
  readonly amount: string;
}

export type TipKind = 'PAY_CARD_TO_AVOID_INTEREST' | 'CARD_SPENDING_PAST_LEFT';

/** One tip. Fields its kind does not use are null; a kind this client does not know is skipped. */
export interface Tip {
  readonly key: string;
  readonly kind: TipKind | string;
  readonly accountId: string | null;
  readonly accountName: string | null;
  readonly fromAccountId: string | null;
  readonly fromAccountName: string | null;
  readonly amount: string | null;
  readonly dueDate: string | null;
  readonly interest: string | null;
  readonly apr: string | null;
  readonly days: number | null;
  readonly fromBalance: string | null;
  readonly billsBefore: string | null;
  readonly incomeBefore: string | null;
  readonly lowestBalance: string | null;
  readonly left: string | null;
  readonly cards: readonly CardShare[];
}

export interface MoneyAdvice {
  readonly period: string;
  readonly currency: string;
  readonly today: string;
  readonly overBy: OverBy | null;
  readonly tips: readonly Tip[];
}

const KNOWN: readonly string[] = ['PAY_CARD_TO_AVOID_INTEREST', 'CARD_SPENDING_PAST_LEFT'];

/** The tips this client knows how to say; a newer server's other kinds are left out. */
export function knownTips(tips: readonly Tip[]): readonly Tip[] {
  return tips.filter((tip) => KNOWN.includes(tip.kind));
}

/** The tips about one card, for its page. */
export function tipsForCard(tips: readonly Tip[], accountId: string): readonly Tip[] {
  return knownTips(tips).filter(
    (tip) =>
      tip.accountId === accountId || tip.cards.some((share) => share.accountId === accountId),
  );
}

/** The Over by line for one account, if the month is over and some of it is there. */
export function overByLineFor(overBy: OverBy | null, accountId: string): OverByLine | null {
  return overBy?.accounts.find((line) => line.accountId === accountId) ?? null;
}
