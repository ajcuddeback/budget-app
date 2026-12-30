import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, throwError } from 'rxjs';
import { asApiError, isOldServer } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import { daysBetween, shiftDate } from '../../../core/period';
import {
  AttachRequest,
  RecordedCandidates,
  PlanCandidateQuery,
  PlanCandidates,
  PlanLink,
  TransactionCandidate,
} from './plan-link.models';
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
  private readonly auth = inject(AuthService);

  /**
   * `wider` (0.10.2): every paycheck over months either side, when nothing near is the one. A
   * server a release behind ignores it and answers the near list.
   */
  candidates(transactionId: string, wider = false): Observable<PlanCandidates> {
    return this.http.get<PlanCandidates>(
      `${BASE}/${encodeURIComponent(transactionId)}/plan-candidates`,
      wider ? { params: { wider: 'true' } } : {},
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
  ): Observable<RecordedCandidates> {
    const path = `/api/bills/${encodeURIComponent(billId)}/occurrences/${encodeURIComponent(dueDate)}/transaction-candidates`;
    return this.http.get<RecordedCandidates>(path, accountId ? { params: { accountId } } : {});
  }

  /**
   * Money in near a pay date that nothing owns, for "Use a deposit already recorded" (#115): the
   * server's own list, nearest first, with the one a rule or the payee's name points at flagged.
   *
   * A server a release behind has no such route; only then is the ledger read and narrowed here
   * instead. The server judges again on save, so a row shown here never decides anything.
   */
  deposits(
    paycheck: { incomeSourceId: string; payDate: string },
    accountId?: string | null,
  ): Observable<TransactionCandidate[]> {
    const path = `/api/income/${encodeURIComponent(paycheck.incomeSourceId)}/paychecks/${encodeURIComponent(paycheck.payDate)}/deposit-candidates`;
    return this.http.get<RecordedCandidates>(path, accountId ? { params: { accountId } } : {}).pipe(
      map((found) => found.transactions),
      catchError((thrown: unknown) =>
        isOldServer(asApiError(thrown))
          ? this.ledgerDeposits(paycheck.payDate, accountId)
          : throwError(() => thrown),
      ),
    );
  }

  /**
   * The older server's way: one ledger page in the window, less what could not be a deposit, kept
   * to the household's currency as the server's own list is.
   */
  private ledgerDeposits(
    payDate: string,
    accountId?: string | null,
  ): Observable<TransactionCandidate[]> {
    return this.transactions
      .list({
        from: shiftDate(payDate, -DEPOSIT_WINDOW_DAYS),
        to: shiftDate(payDate, DEPOSIT_WINDOW_DAYS),
        ...(accountId ? { accountId } : {}),
      })
      .pipe(
        map((ledger) => {
          const currency = this.auth.membership()?.baseCurrency;
          return ledger.content
            .filter(
              (row) =>
                (!currency || row.currency === currency) &&
                !row.amount.trimStart().startsWith('-') &&
                !row.transfer &&
                !row.bill &&
                !row.income,
            )
            .map((row) => ({
              id: row.id,
              accountId: row.accountId,
              accountName: row.accountName,
              date: row.date,
              amount: row.amount,
              currency: row.currency,
              payeeName: row.payeeName,
              daysFromDue: daysBetween(payDate, row.date),
              suggestedBy: null,
            }))
            .sort((a, b) => Math.abs(a.daysFromDue) - Math.abs(b.daysFromDue));
        }),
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
