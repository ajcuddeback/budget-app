import { MessageKey } from '../../../core/i18n/messages';
import { BankPairOverview } from '../../bank/data/bank-pairs.models';
import { BankQuestion } from '../../bank/data/bank.models';
import { BillMatchInbox } from '../../bills/data/statement-names';
import { DayTotal, Transaction, isSplit, splitsOf, transferGroupIdOf } from './transaction.models';

/**
 * The redesigned ledger's rules, kept out of the templates so each is tested once
 * (transactions.md, *Redesign (A)*): one chip per row, rows grouped by day, and a transfer whose two
 * legs are both on the page drawn as one row.
 */

/** What the *Needs you* reads say about rows on this page, joined by transaction id. */
export interface RowSignals {
  /** `GET /api/bill-matches` asks: the bill named when there is one choice, else `null`. */
  readonly billAsks: ReadonlyMap<string, string | null>;
  /** `GET /api/bank-matches`: the rows a "same one?" question is about. */
  readonly sameOne: ReadonlySet<string>;
  /** `GET /api/bank-pairs` questions: "Which account paid this?". */
  readonly pairQuestions: ReadonlySet<string>;
  /** `GET /api/bank-pairs` card payments still waiting for the bank's side. */
  readonly waiting: ReadonlySet<string>;
  /** `GET /api/bank-pairs` bank rows paying a linked card, waiting for the card's side (2026-12-30). */
  readonly waitingForCard: ReadonlySet<string>;
  /**
   * The day each waiting card payment is asked about if nothing has matched it (`askFrom`, the
   * pairing window's end, ADR-0082). Absent for a row that is not waiting.
   */
  readonly askFrom: ReadonlyMap<string, string>;
  /** Marked by a statement name, or paired by the matcher: "Matched by Nightjar Budget". */
  readonly matched: ReadonlySet<string>;
}

export const NO_SIGNALS: RowSignals = {
  billAsks: new Map(),
  sameOne: new Set(),
  pairQuestions: new Set(),
  waiting: new Set(),
  waitingForCard: new Set(),
  askFrom: new Map(),
  matched: new Set(),
};

/** Joins the three *Needs you* reads into what the rows need to know. Any may be absent. */
export function signalsFrom(
  inbox: BillMatchInbox | null,
  questions: readonly BankQuestion[],
  pairs: BankPairOverview | null,
): RowSignals {
  const billAsks = new Map<string, string | null>();
  for (const ask of inbox?.asks ?? []) {
    billAsks.set(ask.transactionId, ask.choices.length === 1 ? ask.choices[0].billName : null);
  }
  const sameOne = new Set<string>();
  for (const question of questions) {
    if (question.bankRowId) {
      sameOne.add(question.bankRowId);
    }
    if (question.match) {
      sameOne.add(question.match.transactionId);
    }
  }
  const waiting = (pairs?.waiting ?? []).filter(
    (one) => one.state === 'WAITING' && one.side !== 'BANK',
  );
  const waitingForCard = (pairs?.waiting ?? []).filter(
    (one) => one.state === 'WAITING' && one.side === 'BANK',
  );
  return {
    billAsks,
    sameOne,
    pairQuestions: new Set((pairs?.questions ?? []).map((question) => question.row.transactionId)),
    waiting: new Set(waiting.map((one) => one.row.transactionId)),
    waitingForCard: new Set(waitingForCard.map((one) => one.row.transactionId)),
    askFrom: new Map(waiting.map((one) => [one.row.transactionId, one.askFrom])),
    matched: new Set([
      ...(inbox?.marked ?? []).map((mark) => mark.transactionId),
      ...(pairs?.paired ?? []).flatMap((pair) => [pair.from.transactionId, pair.to.transactionId]),
    ]),
  };
}

export type ChipTone = 'accent' | 'warning' | 'positive' | 'brand';

export interface RowChip {
  readonly key: MessageKey;
  readonly params?: Readonly<Record<string, string | number>>;
  readonly tone: ChipTone;
  readonly icon: 'sparkle' | 'clock' | 'tag' | 'check' | 'jar' | 'split' | 'target' | 'card';
}

/** How many line categories a split chip names before it says "+N". */
const SPLIT_NAMES_SHOWN = 2;

/**
 * The one chip a row carries: the first rung that applies, or `null` (the category then leads the
 * meta line). The order is the spec's: a question about the row, then waiting for the bank, then
 * needs a category, then what it fulfils.
 */
export function rowChip(row: Transaction, signals: RowSignals): RowChip | null {
  const bill = signals.billAsks.get(row.id);
  if (bill !== undefined) {
    return bill === null
      ? { key: 'transactions.chip.whichBill', tone: 'accent', icon: 'sparkle' }
      : {
          key: 'transactions.chip.isItBill',
          params: { name: bill },
          tone: 'accent',
          icon: 'sparkle',
        };
  }
  if (signals.sameOne.has(row.id)) {
    return { key: 'transactions.chip.alreadyTyped', tone: 'accent', icon: 'sparkle' };
  }
  if (signals.pairQuestions.has(row.id)) {
    return { key: 'transactions.chip.whichAccount', tone: 'accent', icon: 'sparkle' };
  }
  if (signals.waiting.has(row.id)) {
    return { key: 'bank.pairs.waiting', tone: 'warning', icon: 'clock' };
  }
  if (signals.waitingForCard.has(row.id)) {
    return { key: 'bank.pairs.waitingCard', tone: 'warning', icon: 'clock' };
  }
  if (
    !row.transfer &&
    row.balanceCorrection !== true &&
    !row.investment &&
    !isSplit(row) &&
    row.categoryId === null
  ) {
    return { key: 'transactions.needsCategory', tone: 'accent', icon: 'tag' };
  }
  return fulfilsChip(row);
}

function fulfilsChip(row: Transaction): RowChip | null {
  if (row.bill) {
    return {
      key: 'transactions.chip.paidBill',
      params: { name: row.bill.name },
      tone: 'positive',
      icon: 'check',
    };
  }
  if (row.envelope) {
    return {
      key: 'transactions.chip.envelope',
      params: { name: row.envelope.name },
      tone: 'brand',
      icon: 'jar',
    };
  }
  if (row.income) {
    return {
      key: 'transactions.chip.received',
      params: { name: row.income.name },
      tone: 'positive',
      icon: 'check',
    };
  }
  if (row.debtPayment) {
    return {
      key: 'transactions.chip.paidDebt',
      params: { name: row.debtPayment.name },
      tone: 'positive',
      icon: 'check',
    };
  }
  if (row.savedFor) {
    // A set-aside into a bill's fund (#212): named after the bill, never a goal.
    return {
      key: 'transactions.chip.savedFor',
      params: { name: row.savedFor.name },
      tone: 'brand',
      icon: 'target',
    };
  }
  if (row.goal) {
    return {
      key: 'transactions.chip.setAside',
      params: { name: row.goal.name },
      tone: 'brand',
      icon: 'target',
    };
  }
  if (isSplit(row)) {
    const names: string[] = [];
    for (const line of splitsOf(row)) {
      if (line.categoryName !== null && !names.includes(line.categoryName)) {
        names.push(line.categoryName);
      }
    }
    const more = names.length - SPLIT_NAMES_SHOWN;
    return more > 0
      ? {
          key: 'transactions.chip.splitMore',
          params: { names: names.slice(0, SPLIT_NAMES_SHOWN).join(', '), count: more },
          tone: 'brand',
          icon: 'split',
        }
      : {
          key: 'transactions.chip.split',
          params: { names: names.join(', ') },
          tone: 'brand',
          icon: 'split',
        };
  }
  if (row.investment) {
    return {
      key: row.investment.kind === 'CONTRIBUTION' ? 'moves.row.movedTo' : 'moves.row.cameFrom',
      params: { name: row.investment.name },
      tone: 'brand',
      icon: 'target',
    };
  }
  if (row.cardItem?.paid) {
    return { key: 'card.paid', tone: 'positive', icon: 'check' };
  }
  return null;
}

/** One line of the timeline: an ordinary row, or a transfer with both legs on the page. */
export type TimelineItem =
  | { readonly kind: 'row'; readonly row: Transaction }
  | { readonly kind: 'transfer'; readonly out: Transaction; readonly in: Transaction };

export interface TimelineDay {
  /** `YYYY-MM-DD`. */
  readonly date: string;
  readonly items: readonly TimelineItem[];
}

/**
 * The page's rows under their days, in the order the server sent them (newest first). With
 * `collapse`, the two legs of a transfer that are both on the page become one item, where the
 * first of them was; a leg whose partner is elsewhere stays a row of its own.
 */
export function timelineDays(rows: readonly Transaction[], collapse: boolean): TimelineDay[] {
  const legs = new Map<string, Transaction[]>();
  if (collapse) {
    for (const row of rows) {
      const group = transferGroupIdOf(row);
      if (group !== null) {
        legs.set(group, [...(legs.get(group) ?? []), row]);
      }
    }
  }
  const days: { date: string; items: TimelineItem[] }[] = [];
  const placed = new Set<string>();
  for (const row of rows) {
    const group = transferGroupIdOf(row);
    const pair = group === null ? undefined : legs.get(group);
    let item: TimelineItem;
    if (pair && pair.length === 2) {
      if (placed.has(group!)) {
        continue;
      }
      placed.add(group!);
      const out = pair.find(isOutgoing) ?? pair[0];
      item = { kind: 'transfer', out, in: pair.find((leg) => leg !== out)! };
    } else {
      item = { kind: 'row', row };
    }
    const last = days.at(-1);
    if (last && last.date === row.date) {
      last.items.push(item);
    } else {
      days.push({ date: row.date, items: [item] });
    }
  }
  return days;
}

/** "Today", "Yesterday", or nothing: the word before a day heading's date. */
export function dayWord(date: string, today: string, yesterday: string): MessageKey | null {
  if (date === today) {
    return 'transactions.today';
  }
  return date === yesterday ? 'transactions.yesterday' : null;
}

export function isOutgoing(row: Transaction): boolean {
  return row.amount.trimStart().startsWith('-');
}

/** A transaction's amount with its sign dropped, for a transfer that is drawn as moved. */
export function unsigned(amount: string): string {
  return amount.trimStart().replace(/^[-+]/, '');
}

/**
 * The days' totals the server sent, by date, for the day headers: only the days with a figure. A
 * mixed-currency day (`null`) and a day the server said nothing of are absent, so they draw nothing.
 * Later pages repeat a day split across them with the same figure, so the last one simply wins.
 */
export function dayTotalsByDate(
  totals: readonly DayTotal[],
): ReadonlyMap<string, { readonly total: string; readonly currency: string }> {
  const byDate = new Map<string, { total: string; currency: string }>();
  for (const day of totals) {
    if (day.total !== null && day.currency !== null) {
      byDate.set(day.date, { total: day.total, currency: day.currency });
    }
  }
  return byDate;
}

/** How many of a payee's earlier categories *What was it?* offers before **Other…**. */
export const PAYEE_CATEGORIES_SHOWN = 2;

/**
 * The categories a payee was filed under before, newest first and each once, for the panel's
 * *What was it?* chips: from the payee's other rows only, never the row's own current category.
 * `known` is the categories the picker may offer, so an archived or unknown one is skipped rather
 * than taking a place.
 */
export function payeeCategoryIds(
  history: readonly Transaction[],
  row: Transaction,
  known: ReadonlySet<string>,
): string[] {
  const ids: string[] = [];
  for (const other of history) {
    const id = other.categoryId;
    if (
      other.id === row.id ||
      other.payeeId !== row.payeeId ||
      id === null ||
      id === row.categoryId ||
      ids.includes(id) ||
      !known.has(id)
    ) {
      continue;
    }
    ids.push(id);
    if (ids.length === PAYEE_CATEGORIES_SHOWN) {
      break;
    }
  }
  return ids;
}
