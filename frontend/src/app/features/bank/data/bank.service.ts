import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { Page } from '../../../core/auth.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import {
  BankAnswer,
  BankAnswered,
  BankConnection,
  BankGap,
  BankLeg,
  BankPending,
  BankRowOffers,
  BankQuestion,
  BankStatus,
  LinkChoice,
  ProviderList,
  SavedLinks,
} from './bank.models';

const BASE = '/api/bank-connections';

/** The version of the notice this client shows. The server refuses any other. */
export const NOTICE_VERSION = 1;

const PAGE = { page: 0, size: 100 };

/**
 * Bank connections (docs/features/bank-connections.md).
 *
 * The setup token goes through plain `HttpClient.post`, never through {@link IdempotentWrites}:
 * that keeps the body of an unanswered write in memory, and a credential must not be kept.
 */
@Injectable({ providedIn: 'root' })
export class BankService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  status(): Observable<BankStatus> {
    return this.http.get<BankStatus>(`${BASE}/status`);
  }

  acknowledge(): Observable<BankStatus> {
    return this.http.post<BankStatus>(`${BASE}/acknowledgement`, { textVersion: NOTICE_VERSION });
  }

  connections(): Observable<Page<BankConnection>> {
    return this.http.get<Page<BankConnection>>(BASE, { params: PAGE });
  }

  connect(setupToken: string): Observable<BankConnection> {
    return this.http.post<BankConnection>(BASE, { setupToken });
  }

  reconnect(id: string, setupToken: string): Observable<BankConnection> {
    return this.http.put<BankConnection>(`${BASE}/${encodeURIComponent(id)}/credential`, {
      setupToken,
    });
  }

  resume(id: string): Observable<BankConnection> {
    return this.http.post<BankConnection>(`${BASE}/${encodeURIComponent(id)}/resume`, null);
  }

  sync(id: string): Observable<BankConnection> {
    return this.http.post<BankConnection>(`${BASE}/${encodeURIComponent(id)}/sync`, null);
  }

  disconnect(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  /**
   * Whether the household has any bank connection. Rows synced before an unlink are still in the
   * ledger, so a linked account is not what decides. No answer (an older server) is no.
   */
  async hasConnection(): Promise<boolean> {
    try {
      return (await firstValueFrom(this.connections())).totalElements > 0;
    } catch {
      return false;
    }
  }

  /** The synced rows an action could use instead of recording one (rule 30). Writes nothing. */
  candidates(legs: readonly BankLeg[]): Observable<BankRowOffers> {
    return this.http.post<BankRowOffers>('/api/bank-candidates', {
      legs: legs.map(({ accountId, amount, date }) => ({ accountId, amount, date })),
    });
  }

  /**
   * The bank's accounts. A list SimpleFIN gave in the last 15 minutes is shown again for free;
   * `refresh` asks SimpleFIN anyway, which spends one of the day's requests (rule 15c).
   */
  providerAccounts(id: string, refresh = false): Observable<ProviderList> {
    return this.http.post<ProviderList>(
      `${BASE}/${encodeURIComponent(id)}/provider-accounts${refresh ? '?refresh=true' : ''}`,
      null,
    );
  }

  saveLinks(id: string, links: readonly LinkChoice[]): Observable<SavedLinks> {
    return this.http.put<SavedLinks>(`${BASE}/${encodeURIComponent(id)}/links`, { links });
  }

  /** Stop tracking a bank account as an investment (#99); its values and holdings stay. */
  untrackInvestment(linkId: string): Observable<void> {
    return this.http.delete<void>(`/api/bank-investment-links/${encodeURIComponent(linkId)}`);
  }

  dismissUnreadable(linkId: string): Observable<void> {
    return this.http.delete<void>(
      `/api/bank-account-links/${encodeURIComponent(linkId)}/unreadable-rows`,
    );
  }

  /** Why a linked account differs from the bank (rule 32b). Reads only; any member. */
  gap(accountId: string): Observable<BankGap> {
    return this.http.get<BankGap>(`/api/accounts/${encodeURIComponent(accountId)}/bank-gap`);
  }

  /** Charges the account's bank holds as pending (rule 18d). Reads only; any member. */
  pending(accountId: string): Observable<BankPending> {
    return this.http.get<BankPending>('/api/bank-pending', { params: { accountId } });
  }

  /**
   * Moves the caller's own New mark forward to `through` (rule 33d). Any member, a viewer
   * included: it is their own place, not household data. The server never moves it back.
   */
  markRowsSeen(through: string): Observable<void> {
    return this.http.put<void>('/api/bank-rows/seen', { through });
  }

  questions(): Observable<Page<BankQuestion>> {
    return this.http.get<Page<BankQuestion>>('/api/bank-matches', { params: PAGE });
  }

  answer(id: string, answer: BankAnswer, matchToken: string): Observable<BankAnswered> {
    return this.writes.post<BankAnswered>(`/api/bank-matches/${encodeURIComponent(id)}/answer`, {
      answer,
      matchToken,
    });
  }
}
