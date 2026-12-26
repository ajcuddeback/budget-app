import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { addAmounts, compareAmounts, trimAmount } from '../../../core/money';
import { Account } from './account.models';
import { CardPayment } from './card.models';

/** The most cards one lump sum may pay (docs/features/money-flow.md, "Pay a card"). */
export const MAX_CARDS = 5;

/** A bill a card payment marked paid. */
export interface BillPaid {
  billId: string;
  name: string;
}

/**
 * What else a card payment did, beyond the transfer (ADR-0058). Every field is optional because a
 * server a release behind sends none of them, and absent reads as "nothing else happened".
 */
export interface CardPaymentEffects {
  /** The payment logged on the manually tracked debt linked to the card. */
  debtPaymentId?: string | null;
  /**
   * Why that debt refused it, when it did. A reason code, never a sentence: `invalid-date`,
   * `conflict` or `currency-mismatch`. The card payment stands either way.
   */
  debtNotUpdated?: string | null;
  billPaid?: BillPaid | null;
  /**
   * What the payment counts toward the month's planned extra (#172), or `null`. A planning figure:
   * the transfer is what moved the money. Absent from a server a release behind.
   */
  plannedExtra?: PlannedExtraCount | null;
}

/** What a card payment counts toward a planned extra (#172). `month` is `YYYY-MM`. */
export interface PlannedExtraCount {
  plannedExtraId: string;
  month: string;
  part: string;
}

/** `POST /api/accounts/{id}/card-payments` (**Pay from**): the payment and what it did besides. */
export type PaidCard = CardPayment & CardPaymentEffects;

/**
 * One card's share of a lump sum. `amount` is unsigned and a string (ADR-0006).
 *
 * The planned extra fields are optional and sent only when the sheet offered one (#172):
 * `plannedExtraId` and `plannedExtraPart` when it counts, `countExtra: false` when it was offered
 * and left off, so Needs you does not ask about it later.
 */
export interface CardAmount {
  accountId: string;
  amount: string;
  plannedExtraId?: string;
  plannedExtraPart?: string;
  countExtra?: false;
}

/** `POST /api/card-payments`: one account's money into one to five cards on one date. */
export interface CardPaymentsRequest {
  fromAccountId: string;
  date: string;
  note?: string;
  cards: CardAmount[];
  /** The bank's rows to use for legs of these payments (rule 30). */
  bankMatchTokens?: string[];
  /** Bank rows were offered and a new one is recorded instead (rule 28a). */
  bankRowsDeclined?: boolean;
}

export interface LumpSumPayment extends CardPaymentEffects {
  accountId: string;
  transferGroupId: string;
  amount: string;
}

/** The server's answer: `groupId` is `null` for a single card, which has no group. */
export interface CardPaymentsResponse {
  groupId: string | null;
  total: string;
  currency?: string;
  payments: LumpSumPayment[];
}

/** What the notice builders need from the language: the person's words and their money. */
export interface NoticeTools {
  t(key: MessageKey, params?: MessageParams): string;
  money(amount: string, currency: string): string;
  /** A `YYYY-MM` month as the person reads it; the bare month without it. */
  month?(month: string): string;
}

/** The ways the sheet may be told an amount. `other` is typed; the other two are the server's. */
export type AmountChoice = 'balance' | 'minimum' | 'other';

/** What a card owes, from its account balance: positive while it owes, `'0'` in credit or square. */
export function owedOn(account: Pick<Account, 'balance'>): string {
  const balance = account.balance.trim();
  if (!balance.startsWith('-')) {
    return '0';
  }
  const owed = trimAmount(balance.slice(1));
  return compareAmounts(owed, '0') === 0 ? '0' : owed;
}

export function isOpenCard(account: Account): boolean {
  return account.type === 'CREDIT_CARD' && !account.archived;
}

/** Open cards, those that owe first (most owed first), then the rest by name. */
export function payableCards(accounts: readonly Account[]): Account[] {
  return accounts
    .filter(isOpenCard)
    .map((account) => ({ account, owed: owedOn(account) }))
    .sort((left, right) => {
      const leftOwes = (compareAmounts(left.owed, '0') ?? 0) > 0;
      const rightOwes = (compareAmounts(right.owed, '0') ?? 0) > 0;
      if (leftOwes !== rightOwes) {
        return leftOwes ? -1 : 1;
      }
      return (
        (compareAmounts(right.owed, left.owed) ?? 0) ||
        left.account.name.localeCompare(right.account.name)
      );
    })
    .map((entry) => entry.account);
}

/** Where the money may come from: open, not a card, in the card's currency. */
export function paidFromChoices(accounts: readonly Account[], currency: string): Account[] {
  return accounts.filter(
    (account) =>
      !account.archived && account.type !== 'CREDIT_CARD' && account.currency === currency,
  );
}

/** The figure a quick choice stands for, or `null` when it has none (so it is not offered). */
export function amountFor(
  choice: AmountChoice,
  owed: string,
  minimum: string | null | undefined,
): string | null {
  if (choice === 'balance') {
    return (compareAmounts(owed, '0') ?? 0) > 0 ? owed : null;
  }
  if (choice === 'minimum') {
    return minimum && (compareAmounts(minimum, '0') ?? 0) > 0 ? trimAmount(minimum) : null;
  }
  return null;
}

/** What the sheet's rows add up to, or `null` while any is not yet an amount. */
export function lumpTotal(amounts: readonly string[]): string | null {
  const given = amounts.map((amount) => amount.trim());
  return given.length === 0 || given.some((amount) => amount === '') ? null : addAmounts(given);
}

/**
 * The reasons a debt may refuse a card payment's amount and date, each with a sentence. A reason
 * this client has not heard of is a newer server, and gets the general one.
 */
const DEBT_NOT_UPDATED: Readonly<Record<string, MessageKey>> = {
  'invalid-date': 'cardPay.debtNotUpdated.invalid-date',
  conflict: 'cardPay.debtNotUpdated.conflict',
  'currency-mismatch': 'cardPay.debtNotUpdated.currency-mismatch',
};

/** The sentences for what else a payment did: the plan, why not, and the bill. */
export function effectLines(
  effects: CardPaymentEffects,
  tools: NoticeTools,
  currency = '',
): string[] {
  const lines: string[] = [];
  if (effects.debtPaymentId) {
    lines.push(tools.t('cardPay.counted'));
  } else if (effects.debtNotUpdated) {
    lines.push(
      tools.t(DEBT_NOT_UPDATED[effects.debtNotUpdated] ?? 'cardPay.debtNotUpdated.unknown'),
    );
  }
  if (effects.billPaid) {
    lines.push(tools.t('cardPay.billPaid', { bill: effects.billPaid.name }));
  }
  if (effects.plannedExtra) {
    lines.push(
      tools.t('cardPay.countedExtra', {
        part: tools.money(effects.plannedExtra.part, currency),
        month: tools.month?.(effects.plannedExtra.month) ?? effects.plannedExtra.month,
      }),
    );
  }
  return lines;
}

/**
 * What to tell somebody after **Pay a card**: one sentence for the money, then what it did
 * besides. With several cards each extra says whose it is, because "counted in your debt plan"
 * about three cards is not an answer. Every figure is the server's.
 */
export function lumpSumNotice(
  response: CardPaymentsResponse,
  nameOf: (accountId: string) => string,
  currencyFallback: string,
  tools: NoticeTools,
): string[] {
  const currency = response.currency ?? currencyFallback;
  const [only, ...rest] = response.payments;
  if (only && rest.length === 0) {
    return [
      tools.t('cardPay.paidOne', {
        card: nameOf(only.accountId),
        amount: tools.money(only.amount, currency),
      }),
      ...effectLines(only, tools, currency),
    ];
  }
  const lines = [
    tools.t('cardPay.paidMany', {
      count: response.payments.length,
      total: tools.money(response.total, currency),
    }),
  ];
  for (const payment of response.payments) {
    for (const line of effectLines(payment, tools, currency)) {
      lines.push(tools.t('cardPay.forCard', { card: nameOf(payment.accountId), what: line }));
    }
  }
  return lines;
}

/** What to tell somebody after **Pay from**: the existing sentence, then what else it did. */
export function payFromNotice(paid: PaidCard, tools: NoticeTools): string[] {
  return [
    tools.t('card.paidNotice', { amount: tools.money(paid.amount, paid.currency) }),
    ...effectLines(paid, tools),
  ];
}
