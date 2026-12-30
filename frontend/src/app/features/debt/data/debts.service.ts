import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  ConfirmBalanceRequest,
  CorrectPaymentRequest,
  CreateDebtRequest,
  DebtDetail,
  FollowCardRequest,
  DebtList,
  DebtPayment,
  DebtPaymentPage,
  LogPaymentRequest,
  PaymentPreview,
  PreviewPaymentRequest,
  Schedule,
  UpdateDebtRequest,
} from './debt.models';
import {
  DebtTermsRow,
  KeptBalance,
  KeptBalancePage,
  PastBalanceRequest,
} from './debt-history.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

const BASE = '/api/debts';

/**
 * The household's debts, their terms and their payments.
 *
 * No household id in any path or body: the server resolves it from the caller's verified
 * membership (ADR-0017). An id in a path is a lookup key — another household's answers `404`, so
 * there is no oracle to build.
 *
 * `withCredentials` is set once in `core/http.interceptors.ts` (ADR-0004), never here.
 */
@Injectable({ providedIn: 'root' })
export class DebtsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  /**
   * Every debt, with its derived balance, its rung, what it is paying and when it clears.
   *
   * @param includeArchived an archived debt leaves the list and the ladder; each row carries
   *   `archived` so a caller that asks for them can tell which is which.
   */
  list(includeArchived = false): Observable<DebtList> {
    return this.http.get<DebtList>(BASE, { params: { includeArchived } });
  }

  get(id: string): Observable<DebtDetail> {
    return this.http.get<DebtDetail>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /** The amortization schedule, by year. A `VIEWER` may read it. */
  schedule(id: string): Observable<Schedule> {
    return this.http.get<Schedule>(`${BASE}/${encodeURIComponent(id)}/schedule`);
  }

  create(request: CreateDebtRequest): Observable<DebtDetail> {
    return this.writes.post<DebtDetail>(BASE, request);
  }

  /**
   * The terms editor.
   *
   * The body carries the entered set **explicitly** — see {@link UpdateDebtRequest}. This method
   * sends what it is given and builds nothing, so the three-way decision is made once, in
   * `debt-patch.ts`, where it can be tested.
   */
  update(id: string, request: UpdateDebtRequest): Observable<DebtDetail> {
    return this.http.patch<DebtDetail>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  /** Takes the debt and its own payment history. No transactions, ever (ADR-0035). */
  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /** Retiring a debt is a different act from editing it, so it is its own sub-resource. */
  archive(id: string): Observable<DebtDetail> {
    return this.http.post<DebtDetail>(`${BASE}/${encodeURIComponent(id)}/archive`, {});
  }

  unarchive(id: string): Observable<DebtDetail> {
    return this.http.post<DebtDetail>(`${BASE}/${encodeURIComponent(id)}/unarchive`, {});
  }

  /**
   * **Follow the linked card** (ADR-0092): archives this hand-kept card debt and answers with the
   * card-backed debt that takes its place. Its history stays on the archived one.
   */
  followCard(id: string, request: FollowCardRequest): Observable<DebtDetail> {
    return this.writes.post<DebtDetail>(`${BASE}/${encodeURIComponent(id)}/follow-card`, request);
  }

  /**
   * Confirms or corrects the balance from a statement.
   *
   * Writes the anchor, and a `STATEMENT_CORRECTION` row where the figure disagrees with the
   * arithmetic. History is never silently adjusted to agree with the present.
   */
  confirmBalance(id: string, request: ConfirmBalanceRequest): Observable<DebtDetail> {
    return this.http.post<DebtDetail>(`${BASE}/${encodeURIComponent(id)}/balance`, request);
  }

  /** The history, **paginated** — a household with years of records has more than one response. */
  payments(id: string, page = 0, size = 50): Observable<DebtPaymentPage> {
    return this.http.get<DebtPaymentPage>(`${BASE}/${encodeURIComponent(id)}/payments`, {
      params: { page, size },
    });
  }

  /**
   * What logging a payment would record, **without recording it**.
   *
   * A `POST` although it writes nothing: the amount is somebody's money, and a URL is the one part
   * of a request every layer logs. It needs write access for the same reason — a `VIEWER` never
   * sees the sheet it serves.
   */
  previewPayment(id: string, request: PreviewPaymentRequest): Observable<PaymentPreview> {
    return this.http.post<PaymentPreview>(
      `${BASE}/${encodeURIComponent(id)}/payments/preview`,
      request,
    );
  }

  /** Logs a payment. **Writes no transaction and moves no account balance** (ADR-0035). */
  logPayment(id: string, request: LogPaymentRequest): Observable<DebtPayment> {
    return this.writes.post<DebtPayment>(`${BASE}/${encodeURIComponent(id)}/payments`, request);
  }

  /** Corrects a payment. The interest that was true on the day is kept by the server. */
  correctPayment(
    id: string,
    paymentId: string,
    request: CorrectPaymentRequest,
  ): Observable<DebtPayment> {
    return this.http.patch<DebtPayment>(
      `${BASE}/${encodeURIComponent(id)}/payments/${encodeURIComponent(paymentId)}`,
      request,
    );
  }

  /** Removes a payment. The balance moves back; nothing in the ledger is touched. */
  removePayment(id: string, paymentId: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(id)}/payments/${encodeURIComponent(paymentId)}`,
    );
  }

  /**
   * The balances kept for a debt, newest date first: the one it started with, each confirmation
   * and its old statements. Any member may read.
   */
  keptBalances(id: string, page = 0, size = 50): Observable<KeptBalancePage> {
    return this.http.get<KeptBalancePage>(`${BASE}/${encodeURIComponent(id)}/balances`, {
      params: { page, size },
    });
  }

  /**
   * Adds an old statement: what the debt owed on an earlier date. **It never changes today's
   * balance or the plan** — only how far back the history reaches. The server refuses a date that
   * is not before the current balance's, a card-ledger debt (`409 debt-balance-from-account`) and a
   * debt past its limit (`409 past-balance-limit-reached`).
   */
  addPastBalance(id: string, request: PastBalanceRequest): Observable<KeptBalance> {
    return this.writes.post<KeptBalance>(
      `${BASE}/${encodeURIComponent(id)}/past-balances`,
      request,
    );
  }

  /** Removes a kept balance. Only one the server marked `removable`; anything else is `409`. */
  removePastBalance(id: string, anchorId: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(id)}/past-balances/${encodeURIComponent(anchorId)}`,
    );
  }

  /**
   * The rows this debt's terms have had, **oldest first** (ADR-0056). Any member may read. A server
   * a release behind answers `404`, and the caller shows no history rather than an error.
   */
  termsHistory(id: string): Observable<DebtTermsRow[]> {
    return this.http.get<DebtTermsRow[]>(`${BASE}/${encodeURIComponent(id)}/terms`);
  }

  /**
   * Removes a row; the terms fall back to the row before it. The first row stays
   * (`409 terms-first-row-required`) and a paid-off debt's terms are left alone
   * (`409 debt-paid-off`).
   */
  removeTerms(id: string, termsId: string): Observable<void> {
    return this.http.delete<void>(
      `${BASE}/${encodeURIComponent(id)}/terms/${encodeURIComponent(termsId)}`,
    );
  }
}
