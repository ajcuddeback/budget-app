import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/**
 * `GET /api/needs-you/summary` (`bank-connections.md`, *Needs you summary*): how many of each kind of
 * question wait, counts only. Kind 5, *Kept by hand*, is not in it: the client works that out from
 * its own date and its own *Not yet*. A server a release behind answers 404.
 */
export interface NeedsYouSummary {
  billAsks: number;
  cardExtraAsks: number;
  cardPaymentAsks: number;
  claimAsks: number;
  heldAsks: number;
  sameOne: number;
  pairQuestions: number;
  paidFromOutside: number;
  billSuggestions: number;
  uncategorised: number;
  total: number;
}

@Injectable({ providedIn: 'root' })
export class NeedsYouService {
  private readonly http = inject(HttpClient);

  /** With the device's date, so the bill suggestions counted are the ones the page lists. */
  summary(today: string): Observable<NeedsYouSummary> {
    return this.http.get<NeedsYouSummary>('/api/needs-you/summary', { params: { today } });
  }
}
