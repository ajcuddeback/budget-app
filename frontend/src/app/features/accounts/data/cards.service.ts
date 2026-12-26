import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Debt } from '../../debt/data/debt.models';
import { Transaction } from '../../transactions/data/transaction.models';
import { CardPaymentsRequest, CardPaymentsResponse, PaidCard } from './card-payment.models';
import { AddCardToPlanRequest, Card, CardChargeRequest, PayCardRequest } from './card.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import { HouseholdCardUsage, UsageThresholds } from '../../../shared/credit-usage';

const BASE = '/api/accounts';

/**
 * A card's page and its writes. Undoing a payment is deleting its transfer, which
 * `TransfersService.remove` does. No household id anywhere: the server resolves it (ADR-0017), and
 * refuses a `VIEWER` every write whatever this client offered.
 */
@Injectable({ providedIn: 'root' })
export class CardsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  get(accountId: string): Observable<Card> {
    return this.http.get<Card>(`${BASE}/${encodeURIComponent(accountId)}/card`);
  }

  /** **Pay from**: one transfer into the card, paying the ticked items. */
  pay(accountId: string, request: PayCardRequest): Observable<PaidCard> {
    return this.writes.post<PaidCard>(
      `${BASE}/${encodeURIComponent(accountId)}/card-payments`,
      request,
    );
  }

  /**
   * **Pay a card** (#66): one account's money into one to five cards, all or nothing. Nothing is
   * ticked: each card's amount pays its unpaid items oldest first.
   */
  /**
   * Stop counting this (#172): the card payment no longer counts toward a planned extra. A planning
   * figure; no money moves.
   */
  stopCountingExtra(transferGroupId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/card-payments/${encodeURIComponent(transferGroupId)}/count-extra`,
    );
  }

  payCards(request: CardPaymentsRequest): Observable<CardPaymentsResponse> {
    return this.writes.post<CardPaymentsResponse>('/api/card-payments', request);
  }

  /** **Log interest** or **Log the annual fee**. */
  charge(accountId: string, request: CardChargeRequest): Observable<Transaction> {
    return this.writes.post<Transaction>(
      `${BASE}/${encodeURIComponent(accountId)}/card-charges`,
      request,
    );
  }

  /**
   * Every card with a limit, the per-currency totals and the household's thresholds (#64, #31).
   * A server a release behind answers 404; callers treat any failure as "nothing to show".
   */
  usage(): Observable<HouseholdCardUsage> {
    return this.http.get<HouseholdCardUsage>('/api/card-usage');
  }

  /** Moves the thresholds for everyone in the household. `OWNER` or `MEMBER`. */
  setThresholds(thresholds: UsageThresholds): Observable<UsageThresholds> {
    return this.http.put<UsageThresholds>('/api/card-usage/thresholds', thresholds);
  }

  /** **Add to debt plan**: answered with the debt, as creating one is. */
  addToPlan(accountId: string, request: AddCardToPlanRequest): Observable<{ debt: Debt }> {
    return this.writes.post<{ debt: Debt }>(
      `${BASE}/${encodeURIComponent(accountId)}/debt`,
      request,
    );
  }
}
