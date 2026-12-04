import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { HistoryRange, NetWorthHistory } from './net-worth-history.models';

/**
 * Net worth over time. No household id: the server takes it from the session (ADR-0017). A server
 * a release behind answers 404; callers hide the history rather than show an error.
 */
@Injectable({ providedIn: 'root' })
export class NetWorthHistoryService {
  private readonly http = inject(HttpClient);

  history(range: HistoryRange): Observable<NetWorthHistory> {
    return this.http.get<NetWorthHistory>('/api/net-worth/history', { params: { range } });
  }
}
