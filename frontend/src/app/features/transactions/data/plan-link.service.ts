import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import {
  AttachRequest,
  BillTransactionCandidates,
  PlanCandidates,
  PlanLink,
} from './plan-link.models';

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

  candidates(transactionId: string): Observable<PlanCandidates> {
    return this.http.get<PlanCandidates>(
      `${BASE}/${encodeURIComponent(transactionId)}/plan-candidates`,
    );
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
