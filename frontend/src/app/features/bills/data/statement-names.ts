import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';

/**
 * A bill's statement names and what they marked or ask (#163, ADR-0083,
 * `docs/features/bills-and-income.md`, "How it shows on your statement"). The household is the
 * caller's; every id is a lookup key.
 */
export type MatchKind = 'CONTAINS' | 'STARTS_WITH' | 'EXACT';

export interface StatementName {
  id: string;
  matchKind: MatchKind;
  matchText: string;
  accountId: string | null;
  accountName: string | null;
}

/** What the form sends: no id, the server keeps one that stays the same. */
export interface StatementNameDraft {
  matchText: string;
  matchKind: MatchKind;
  accountId: string | null;
}

export interface PreviewRow {
  transactionId: string;
  date: string;
  amount: string;
  payeeName: string;
  accountName: string;
}

export interface StatementPreview {
  rows: PreviewRow[];
  matched: number;
}

export type AskReason = 'OUT_OF_RANGE' | 'TWO_DATES' | 'NO_DATE' | 'SEVERAL_BILLS';

export interface AskChoice {
  billId: string;
  billName: string;
  /** The date Mark paid links to; null when the bill has no unpaid date to link. */
  dueDate: string | null;
  low: string;
  high: string;
  amountVaries: boolean;
}

/**
 * "Count the extra {amount} toward {month}'s planned extra?" (#170): a debt's bill paid above its
 * range in a month with a planned extra for that debt that has something left. Absent from a server
 * a release behind, and on every other question.
 */
export interface AskCountExtra {
  plannedExtraId: string;
  /** `YYYY-MM`. */
  month: string;
  /** What of the payment would count toward the planned extra. */
  amount: string;
  debtId: string;
  debtName: string;
}

export interface BillAsk {
  id: string;
  reason: AskReason;
  transactionId: string;
  date: string;
  amount: string;
  payeeName: string;
  accountName: string;
  choices: AskChoice[];
  countExtra?: AskCountExtra | null;
}

export interface BillMark {
  id: string;
  transactionId: string;
  billId: string;
  billName: string;
  dueDate: string;
  date: string;
  amount: string;
  accountName: string;
}

/**
 * A card payment Needs you asks about (#172): "Count the extra {amount} toward {month}'s planned
 * extra?". It landed some other way than Pay a card (the bank's pairing, an answered pair, an
 * import, Pay from), and the card's debt has a planned extra open that month.
 */
export interface CardExtraAsk {
  transferGroupId: string;
  transactionId: string;
  cardId: string;
  cardName: string;
  fromAccountName: string;
  date: string;
  /** What arrived on the card. */
  amount: string;
  currency: string;
  countExtra: AskCountExtra;
}

/**
 * "Was this a payment to {card}?" (#176, G11): a bank row that reads as a card payment, for a card
 * kept by hand, which no card's own row pairs with. Yes records it through Pay a card with that row
 * as the money that left; No stops asking. Absent from a server a release behind.
 */
export interface CardPaymentAsk {
  transactionId: string;
  date: string;
  /** What left the account. */
  amount: string;
  currency: string;
  payeeName: string;
  accountName: string;
  /** The cards kept by hand it may have paid, by name. */
  cards: { cardId: string; cardName: string }[];
}

/**
 * "Was your {paymentAmount} payment on {paymentDate} the {dueDate} payment for {debtName}?"
 * (#176): the bank's row marked the date paid, and a payment logged by hand early may be that one,
 * so nothing was paid down twice. Absent from a server a release behind.
 */
export interface ClaimAsk {
  occurrenceId: string;
  billId: string;
  billName: string;
  dueDate: string;
  debtId: string;
  debtName: string;
  paymentId: string;
  paymentAmount: string;
  paymentDate: string;
  rowAmount: string;
  rowDate: string;
  currency: string;
}

/**
 * "Your bank paid {billName} {rowAmount} on {rowDate}. Record it on {debtName}?" (#176, the review
 * of 993b8a2f): the bank's row paid the bill while a payment logged by hand held the debt's pay-down
 * back, and nothing claims the date now. Absent from a server a release behind.
 */
export interface HeldAsk {
  occurrenceId: string;
  billId: string;
  billName: string;
  dueDate: string;
  debtId: string;
  debtName: string;
  rowAmount: string;
  rowDate: string;
  currency: string;
}

export interface BillMatchInbox {
  marked: BillMark[];
  asks: BillAsk[];
  asksTotal: number;
  currency: string;
  /** Absent from a server a release behind (#172). */
  cardExtras?: CardExtraAsk[];
  /** Absent from a server a release behind (#176). */
  cardPaymentAsks?: CardPaymentAsk[];
  /** Absent from a server a release behind (#176). */
  claimAsks?: ClaimAsk[];
  /** Absent from a server a release behind (#176, the review of 993b8a2f). */
  heldAsks?: HeldAsk[];
}

export type Decided = 'NONE' | 'MARKED' | 'ASKED';

@Injectable({ providedIn: 'root' })
export class StatementNamesService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  list(billId: string): Observable<{ names: StatementName[] }> {
    return this.http.get<{ names: StatementName[] }>(
      `/api/bills/${encodeURIComponent(billId)}/statement-names`,
    );
  }

  replace(billId: string, names: StatementNameDraft[]): Observable<{ names: StatementName[] }> {
    return this.http.put<{ names: StatementName[] }>(
      `/api/bills/${encodeURIComponent(billId)}/statement-names`,
      { names },
    );
  }

  /**
   * One name changed and the bill's others untouched (#196, the Rules page): a name added
   * meanwhile by another member or a sync is kept. A name a charge rule copied becomes a plain one.
   */
  editOne(billId: string, nameId: string, draft: StatementNameDraft): Observable<StatementName> {
    return this.http.patch<StatementName>(
      `/api/bills/${encodeURIComponent(billId)}/statement-names/${encodeURIComponent(nameId)}`,
      draft,
    );
  }

  /** One name removed and the bill's others untouched (#196). */
  removeOne(billId: string, nameId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/bills/${encodeURIComponent(billId)}/statement-names/${encodeURIComponent(nameId)}`,
    );
  }

  /** "Match to a bill or debt" with a bill chosen: saves the name, then decides that row. */
  add(
    billId: string,
    matchText: string,
    transactionId: string,
  ): Observable<{ name: StatementName; decided: Decided }> {
    return this.http.post<{ name: StatementName; decided: Decided }>(
      `/api/bills/${encodeURIComponent(billId)}/statement-names`,
      { matchText, matchKind: 'EXACT', transactionId },
    );
  }

  /** A `POST` that writes nothing, so the text being typed never lands in a URL. */
  preview(draft: StatementNameDraft): Observable<StatementPreview> {
    return this.http.post<StatementPreview>('/api/statement-names/preview', {
      matchText: draft.matchText,
      matchKind: draft.matchKind,
      accountId: draft.accountId,
    });
  }

  inbox(): Observable<BillMatchInbox> {
    return this.http.get<BillMatchInbox>('/api/bill-matches');
  }

  undo(id: string): Observable<void> {
    return this.http.post<void>(`/api/bill-matches/${encodeURIComponent(id)}/undo`, null);
  }

  /**
   * Mark paid. `countExtra` answers "Count the extra?" (#170), and is sent only then: either answer
   * also records the debt payment; `true` counts the extra toward the planned extra.
   */
  markPaid(id: string, billId: string, dueDate: string, countExtra?: boolean): Observable<void> {
    return this.http.post<void>(`/api/bill-matches/${encodeURIComponent(id)}/mark-paid`, {
      billId,
      dueDate,
      ...(countExtra === undefined ? {} : { countExtra }),
    });
  }

  /**
   * Answers a card payment's question (#172): Yes counts the extra toward the planned extra, No
   * stops asking. The planned extra and amount are what the question offered; a `409` means it has
   * changed since.
   */
  countCardExtra(ask: CardExtraAsk, count: boolean): Observable<void> {
    return this.http.post<void>(
      `/api/card-payments/${encodeURIComponent(ask.transferGroupId)}/count-extra`,
      {
        count,
        plannedExtraId: ask.countExtra.plannedExtraId,
        amount: ask.countExtra.amount,
      },
    );
  }

  /**
   * Yes: the row is recorded as Pay a card records a payment to this card (#176, G11). Answers the
   * card payment's transfer, for its Undo (`DELETE /api/transfers/{id}`, which leaves the row).
   */
  payCardFromRow(ask: CardPaymentAsk, cardId: string): Observable<string | null> {
    // Money moves: a retry after a lost response must not pay the card twice (ADR-0063).
    return this.writes
      .post<{
        payments?: { transferGroupId?: string }[];
      } | null>(`/api/card-payments/from-row/${encodeURIComponent(ask.transactionId)}`, { cardId })
      .pipe(map((paid) => paid?.payments?.[0]?.transferGroupId ?? null));
  }

  /** No: the row is not a card payment, and is not asked about again. */
  notACardPayment(ask: CardPaymentAsk): Observable<void> {
    return this.http.post<void>(
      `/api/card-payments/from-row/${encodeURIComponent(ask.transactionId)}/not-a-card-payment`,
      {},
    );
  }

  /** Yes: the hand payment was this date's. Nothing new is logged. */
  claimYes(ask: ClaimAsk): Observable<void> {
    return this.http.post<void>(
      `/api/bill-matches/claims/${encodeURIComponent(ask.occurrenceId)}/yes`,
      { paymentId: ask.paymentId },
    );
  }

  /** Undo of Yes: the payment no longer says which bill date it pays. Nothing moves. */
  unclaim(ask: ClaimAsk): Observable<void> {
    return this.http.delete<void>(
      `/api/debts/${encodeURIComponent(ask.debtId)}/payments/${encodeURIComponent(ask.paymentId)}/claim`,
    );
  }

  /** No: the bank's row is another payment, logged on the debt now. */
  claimNo(ask: ClaimAsk): Observable<void> {
    // Logs a debt payment: keyed, so a retry records it once (ADR-0063).
    return this.writes
      .post<unknown>(`/api/bill-matches/claims/${encodeURIComponent(ask.occurrenceId)}/no`, {})
      .pipe(map(() => undefined));
  }

  /** Yes, record it: the bank's payment is logged on the debt. Its undo is that payment's delete. */
  recordHeld(ask: HeldAsk): Observable<string | null> {
    // Logs a debt payment: keyed, so a retry records it once (ADR-0063). Answers the payment, whose
    // delete is the undo.
    return this.writes
      .post<{
        paymentId?: string;
      } | null>(`/api/bill-matches/held/${encodeURIComponent(ask.occurrenceId)}/record`, {})
      .pipe(map((logged) => logged?.paymentId ?? null));
  }

  /** Undo of Yes, record it: the payment it logged is deleted. The date is not asked again. */
  deleteHeldPayment(ask: HeldAsk, paymentId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/debts/${encodeURIComponent(ask.debtId)}/payments/${encodeURIComponent(paymentId)}`,
    );
  }

  /** No, leave the debt as is: nothing is recorded, and the date is not asked about again. */
  leaveHeld(ask: HeldAsk): Observable<void> {
    return this.http.post<void>(
      `/api/bill-matches/held/${encodeURIComponent(ask.occurrenceId)}/leave`,
      {},
    );
  }

  notThisBill(id: string): Observable<void> {
    return this.http.post<void>(`/api/bill-matches/${encodeURIComponent(id)}/not-this-bill`, null);
  }

  reviewed(ids: string[]): Observable<void> {
    return this.http.post<void>('/api/bill-matches/reviewed', { ids });
  }
}

/** Whether two lists of names say the same thing, ignoring case and surrounding spaces. */
export function sameNames(
  a: readonly StatementNameDraft[],
  b: readonly StatementNameDraft[],
): boolean {
  const key = (one: StatementNameDraft) =>
    `${one.matchKind}|${one.matchText.trim().toLowerCase()}|${one.accountId ?? ''}`;
  const left = a.map(key).sort();
  const right = b.map(key).sort();
  return left.length === right.length && left.every((one, index) => one === right[index]);
}

/** Every question card the bill inbox puts on *Needs you*, one per card. */
export function billQuestionCount(inbox: BillMatchInbox): number {
  return (
    inbox.asksTotal +
    (inbox.cardExtras?.length ?? 0) +
    (inbox.cardPaymentAsks?.length ?? 0) +
    (inbox.claimAsks?.length ?? 0) +
    (inbox.heldAsks?.length ?? 0)
  );
}
