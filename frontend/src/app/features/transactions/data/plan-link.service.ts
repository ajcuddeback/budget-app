import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import {
  AttachRequest,
  BillTransactionCandidates,
  PlanCandidateQuery,
  PlanCandidates,
  PlanLink,
} from './plan-link.models';
import { Transaction } from './transaction.models';
import { TransactionsService } from './transactions.service';

const BASE = '/api/transactions';

/**
 * Attaching a recorded transaction to the bill or paycheck it paid (#112).
 *
 * It links and writes no second transaction: the server marks the occurrence paid, or the paycheck
 * received, from the transaction as it stands (ADR-0045). No household id anywhere.
 */
@Injectable({ providedIn: 'root' })
export class PlanLinkService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);
  private readonly transactions = inject(TransactionsService);

  candidates(transactionId: string): Observable<PlanCandidates> {
    return this.http.get<PlanCandidates>(
      `${BASE}/${encodeURIComponent(transactionId)}/plan-candidates`,
    );
  }

  /**
   * The same list for a transaction not yet saved: the entry form's "Pays a bill" (#115).
   * Parameters are added only when set, so an empty payee is no payee at all.
   */
  formCandidates(query: PlanCandidateQuery): Observable<PlanCandidates> {
    const params: Record<string, string> = { date: query.date, direction: query.direction };
    for (const name of ['amount', 'accountId', 'payeeName', 'currency'] as const) {
      const value = query[name];
      if (value !== undefined && value !== '') {
        params[name] = value;
      }
    }
    return this.http.get<PlanCandidates>('/api/plan-candidates', { params });
  }

  /** The bill's side: unowned money out within 14 days of the due date, nearest first. */
  billTransactions(
    billId: string,
    dueDate: string,
    accountId?: string,
  ): Observable<BillTransactionCandidates> {
    const path = `/api/bills/${encodeURIComponent(billId)}/occurrences/${encodeURIComponent(dueDate)}/transaction-candidates`;
    return this.http.get<BillTransactionCandidates>(
      path,
      accountId ? { params: { accountId } } : {},
    );
  }

  /**
   * Money in near a pay date that nothing owns, for "Use a deposit already recorded" (#115).
   *
   * The ledger's own date filter does the narrowing; this only drops rows that could not be a
   * deposit for a paycheck (money out, a transfer, anything a bill or paycheck already owns). The
   * server judges again on save, so a row hidden or shown here never decides anything.
   */
  deposits(payDate: string, accountId?: string | null): Observable<Transaction[]> {
    return this.transactions
      .list({
        from: shiftDate(payDate, -DEPOSIT_WINDOW_DAYS),
        to: shiftDate(payDate, DEPOSIT_WINDOW_DAYS),
        ...(accountId ? { accountId } : {}),
      })
      .pipe(
        map((ledger) =>
          ledger.content.filter(
            (row) =>
              !row.amount.trimStart().startsWith('-') && !row.transfer && !row.bill && !row.income,
          ),
        ),
      );
  }

  attach(transactionId: string, request: AttachRequest): Observable<PlanLink> {
    return this.writes.post<PlanLink>(
      `${BASE}/${encodeURIComponent(transactionId)}/plan-link`,
      request,
    );
  }

  detach(transactionId: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(transactionId)}/plan-link`);
  }
}

/** How far either side of a pay date a deposit may sit and still be offered. */
const DEPOSIT_WINDOW_DAYS = 14;

/** `YYYY-MM-DD` shifted by whole days, in UTC so a daylight-saving change cannot move the date. */
export function shiftDate(date: string, days: number): string {
  const [year, month, day] = date.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, day + days)).toISOString().slice(0, 10);
}
