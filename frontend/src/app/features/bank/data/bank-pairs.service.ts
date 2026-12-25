import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import { BankPairAnswer, BankPairAnswered, BankPairOverview } from './bank-pairs.models';

const BASE = '/api/bank-pairs';

/** Matched card payments and transfers (ADR-0082). Any member reads; owners and members write. */
@Injectable({ providedIn: 'root' })
export class BankPairsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  overview(): Observable<BankPairOverview> {
    return this.http.get<BankPairOverview>(BASE);
  }

  /** Pairs with the chosen account, or remembers None of these / paid from outside. */
  answer(
    transactionId: string,
    answer: BankPairAnswer,
    withTransactionId: string | null = null,
  ): Observable<BankPairAnswered> {
    return this.writes.post<BankPairAnswered>(
      `${BASE}/rows/${encodeURIComponent(transactionId)}/answer`,
      { answer, withTransactionId },
    );
  }

  /** Takes back None of these / paid from outside. */
  forget(transactionId: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/rows/${encodeURIComponent(transactionId)}/answer`);
  }

  undo(id: string): Observable<void> {
    return this.writes.post<void>(`${BASE}/${encodeURIComponent(id)}/undo`, {});
  }

  /** Hides the "matched" line for these pairs. The pairs stand. */
  dismiss(ids: readonly string[]): Observable<void> {
    return this.http.post<void>(`${BASE}/dismiss`, { ids });
  }
}
