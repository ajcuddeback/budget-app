import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Debt } from '../../debt/data/debt.models';
import { Transaction } from '../../transactions/data/transaction.models';
import { CardPaymentsRequest, CardPaymentsResponse, PaidCard } from './card-payment.models';
import { AddCardToPlanRequest, Card, CardChargeRequest, PayCardRequest } from './card.models';

const BASE = '/api/accounts';

/**
 * A card's page and its writes. Undoing a payment is deleting its transfer, which
 * `TransfersService.remove` does. No household id anywhere: the server resolves it (ADR-0017), and
 * refuses a `VIEWER` every write whatever this client offered.
 */
@Injectable({ providedIn: 'root' })
export class CardsService {
  private readonly http = inject(HttpClient);

  get(accountId: string): Observable<Card> {
    return this.http.get<Card>(`${BASE}/${encodeURIComponent(accountId)}/card`);
  }

  /** **Pay from**: one transfer into the card, paying the ticked items. */
  pay(accountId: string, request: PayCardRequest): Observable<PaidCard> {
    return this.http.post<PaidCard>(
      `${BASE}/${encodeURIComponent(accountId)}/card-payments`,
      request,
    );
  }

  /**
   * **Pay a card** (#66): one account's money into one to five cards, all or nothing. Nothing is
   * ticked: each card's amount pays its unpaid items oldest first.
   */
  payCards(request: CardPaymentsRequest): Observable<CardPaymentsResponse> {
    return this.http.post<CardPaymentsResponse>('/api/card-payments', request);
  }

  /** **Log interest** or **Log the annual fee**. */
  charge(accountId: string, request: CardChargeRequest): Observable<Transaction> {
    return this.http.post<Transaction>(
      `${BASE}/${encodeURIComponent(accountId)}/card-charges`,
      request,
    );
  }

  /** **Add to debt plan**: answered with the debt, as creating one is. */
  addToPlan(accountId: string, request: AddCardToPlanRequest): Observable<{ debt: Debt }> {
    return this.http.post<{ debt: Debt }>(`${BASE}/${encodeURIComponent(accountId)}/debt`, request);
  }
}
