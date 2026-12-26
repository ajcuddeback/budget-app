import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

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

export interface BillMatchInbox {
  marked: BillMark[];
  asks: BillAsk[];
  asksTotal: number;
  currency: string;
  /** Absent from a server a release behind (#172). */
  cardExtras?: CardExtraAsk[];
}

export type Decided = 'NONE' | 'MARKED' | 'ASKED';

@Injectable({ providedIn: 'root' })
export class StatementNamesService {
  private readonly http = inject(HttpClient);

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
