import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreateIncomeRequest,
  IncomeList,
  IncomeSource,
  Paycheck,
  ReceivePaycheckRequest,
  UpdateIncomeRequest,
} from './bills.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

const BASE = '/api/income';

/**
 * The household's income sources and their paychecks.
 *
 * No household id in any path or body (ADR-0017). A paycheck is addressed by its pay date, as a
 * bill occurrence is by its due date (ADR-0044): the month's income is worked out by the server.
 */
@Injectable({ providedIn: 'root' })
export class IncomeService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  /** @param period `YYYY-MM`. Each source comes back with that month's paychecks. */
  list(period: string, includeInactive = true): Observable<IncomeList> {
    return this.http.get<IncomeList>(BASE, { params: { period, includeInactive } });
  }

  get(id: string, period: string): Observable<IncomeSource> {
    return this.http.get<IncomeSource>(`${BASE}/${encodeURIComponent(id)}`, { params: { period } });
  }

  create(request: CreateIncomeRequest): Observable<IncomeSource> {
    return this.http.post<IncomeSource>(BASE, request);
  }

  update(id: string, request: UpdateIncomeRequest): Observable<IncomeSource> {
    return this.http.patch<IncomeSource>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /** `PUT`, so marking the same paycheck received twice is the same request twice. */
  receive(id: string, payDate: string, request: ReceivePaycheckRequest): Observable<Paycheck> {
    return this.writes.put<Paycheck>(this.paycheck(id, payDate), request);
  }

  /** Undo: the paycheck counts its plan figure again. */
  undo(id: string, payDate: string): Observable<void> {
    return this.http.delete<void>(this.paycheck(id, payDate));
  }

  private paycheck(id: string, payDate: string): string {
    return `${BASE}/${encodeURIComponent(id)}/paychecks/${encodeURIComponent(payDate)}`;
  }
}
