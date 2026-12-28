import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { DuplicateCheck, DuplicateQuery } from './plan-link.models';
import {
  CreateTransactionRequest,
  Ledger,
  LedgerQuery,
  PayeeChoice,
  Transaction,
  UpdateTransactionRequest,
} from './transaction.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

const BASE = '/api/transactions';

/** A ledger page. Large enough to feel like a list, small enough to stay quick. */
export const LEDGER_PAGE_SIZE = 50;

/** How many of a payee's rows are read for the categories it was filed under before. */
export const PAYEE_HISTORY_SIZE = 20;

/**
 * The household's transactions.
 *
 * No household id in any path or body: the server resolves it from the caller's verified
 * membership (ADR-0017).
 */
@Injectable({ providedIn: 'root' })
export class TransactionsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  /**
   * One page of the ledger, newest first.
   *
   * Filters are built as explicit query parameters and **only when set**: an empty string would be
   * a filter that matches nothing rather than no filter at all.
   */
  list(query: LedgerQuery = {}): Observable<Ledger> {
    let params = new HttpParams()
      .set('page', String(query.page ?? 0))
      .set('size', String(LEDGER_PAGE_SIZE));

    if (query.accountId) {
      params = params.set('accountId', query.accountId);
    }
    if (query.categoryId) {
      params = params.set('categoryId', query.categoryId);
    }
    if (query.uncategorised) {
      params = params.set('uncategorised', 'true');
    }
    if (query.from) {
      params = params.set('from', query.from);
    }
    if (query.to) {
      params = params.set('to', query.to);
    }
    if (query.search && query.search.trim() !== '') {
      params = params.set('search', query.search.trim());
    }
    if (query.tagId) {
      params = params.set('tagId', query.tagId);
    }
    if (query.source) {
      params = params.set('source', query.source);
    }
    if (query.payeeId) {
      params = params.set('payeeId', query.payeeId);
    }
    if (query.newFromBank) {
      params = params.set('newFromBank', 'true');
    }

    return this.http.get<Ledger>(BASE, { params });
  }

  /**
   * A payee's latest rows, newest first, for the categories it was filed under before (the panel's
   * *What was it?* chips). The same ledger read, narrowed by `payeeId`.
   */
  payeeHistory(payeeId: string): Observable<Ledger> {
    const params = new HttpParams()
      .set('page', '0')
      .set('size', String(PAYEE_HISTORY_SIZE))
      .set('payeeId', payeeId);
    return this.http.get<Ledger>(BASE, { params });
  }

  get(id: string): Observable<Transaction> {
    return this.http.get<Transaction>(`${BASE}/${encodeURIComponent(id)}`);
  }

  create(request: CreateTransactionRequest): Observable<Transaction> {
    return this.writes.post<Transaction>(BASE, request);
  }

  /** Partial. `request.version` is what makes a concurrent edit a `409` instead of a silent loss. */
  update(id: string, request: UpdateTransactionRequest): Observable<Transaction> {
    return this.http.patch<Transaction>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  /**
   * "Already recorded?" (#115): rows in the same account, of the same amount and payee, within a
   * few days. Advisory: a caller treats any failure as "no matches" and saves.
   */
  duplicates(query: DuplicateQuery): Observable<DuplicateCheck> {
    const params: Record<string, string> = {
      accountId: query.accountId,
      amount: query.amount,
      date: query.date,
    };
    if (query.payeeName && query.payeeName.trim() !== '') {
      params['payeeName'] = query.payeeName.trim();
    }
    return this.http.get<DuplicateCheck>(`${BASE}/duplicates`, { params });
  }

  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /**
   * Payee names starting with what has been typed, for the entry form.
   *
   * Names only — the server resolves the id when the transaction is saved, so the form never has to
   * hold one, and a new payee is simply a name it has not seen before.
   */
  suggestPayees(typed: string): Observable<string[]> {
    return this.http.get<string[]>(`${BASE}/payee-suggestions`, { params: { typed } });
  }

  /**
   * The same payees with their ids, for the jump bar: Transactions opens on one by `?payeeId=`, so a
   * payee's name never sits in an address or a browser's history.
   */
  payeeChoices(typed: string): Observable<PayeeChoice[]> {
    return this.http.get<PayeeChoice[]>(`${BASE}/payee-choices`, { params: { typed } });
  }
}
