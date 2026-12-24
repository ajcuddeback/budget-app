import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { MoneyAdvice } from './advice.models';

/**
 * Over by and tips (docs/features/money-flow.md). Reading is open to every member; dismissing is a
 * write the server refuses to a `VIEWER`. Neither moves money.
 */
@Injectable({ providedIn: 'root' })
export class AdviceService {
  private readonly http = inject(HttpClient);

  /** @param period `YYYY-MM`. A malformed one is a `400` at the edge. */
  get(period: string): Observable<MoneyAdvice> {
    return this.http.get<MoneyAdvice>(`/api/periods/${encodeURIComponent(period)}/advice`);
  }

  /** Hides the tip for the whole household. Only a tip offered now can be dismissed. */
  dismiss(key: string): Observable<void> {
    return this.http.post<void>('/api/tips/dismissals', { key });
  }
}
