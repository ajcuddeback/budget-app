import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import {
  CashBack,
  CashBackReport,
  CashBackSummary,
  RecordCashBackRequest,
} from './cash-back.models';

const BASE = '/api/accounts';

/**
 * A card's cash back (#148). No household id anywhere: the server resolves it (ADR-0017), and
 * refuses a `VIEWER` every write whatever this client offered.
 */
@Injectable({ providedIn: 'root' })
export class CashBackService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  summary(cardId: string): Observable<CashBackSummary> {
    return this.http.get<CashBackSummary>(`${BASE}/${encodeURIComponent(cardId)}/cash-back`);
  }

  /** Records money: sent with an Idempotency-Key, one per action (ADR-0063). */
  record(cardId: string, request: RecordCashBackRequest): Observable<CashBack> {
    return this.writes.post<CashBack>(`${BASE}/${encodeURIComponent(cardId)}/cash-back`, request);
  }

  /** **Undo**: a row it recorded goes with it; the bank's row stays. */
  remove(cardId: string, cashBackId: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(cardId)}/cash-back/${encodeURIComponent(cashBackId)}`,
    );
  }

  /** Sets or clears (`null`) the reward rate. Moves no money. */
  rate(cardId: string, rate: string | null): Observable<CashBackSummary> {
    return this.http.put<CashBackSummary>(`${BASE}/${encodeURIComponent(cardId)}/cash-back-rate`, {
      rate,
    });
  }

  report(): Observable<CashBackReport> {
    return this.http.get<CashBackReport>('/api/reports/cash-back');
  }
}
