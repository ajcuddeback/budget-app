import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { IdempotentWrites } from '../../../core/idempotent-writes';
import { Page, SecurityPrices } from './asset.models';
import {
  CreatePositionRequest,
  EntryKind,
  Holdings,
  HoldingsRange,
  InvestmentEntry,
  Position,
  RecordedInvestmentEntry,
  UpdatePositionRequest,
} from './investment.models';

/**
 * An investment's positions, entries and typed prices (#99). No household id anywhere: the server
 * resolves it from the caller's verified membership (ADR-0017). **The browser never asks a price
 * provider**: closing prices come from this server, which fetched them itself, if the administrator
 * allowed it (ADR-0071).
 */
@Injectable({ providedIn: 'root' })
export class InvestmentsService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  private base(id: string): string {
    return `/api/assets/${encodeURIComponent(id)}/positions`;
  }

  holdings(id: string, range: HoldingsRange): Observable<Holdings> {
    return this.http.get<Holdings>(this.base(id), { params: { range } });
  }

  addPosition(id: string, request: CreatePositionRequest): Observable<Position> {
    return this.writes.post<Position>(this.base(id), request);
  }

  changePosition(
    id: string,
    positionId: string,
    request: UpdatePositionRequest,
  ): Observable<Position> {
    return this.http.patch<Position>(`${this.base(id)}/${encodeURIComponent(positionId)}`, request);
  }

  deletePosition(id: string, positionId: string): Observable<void> {
    return this.http.delete<void>(`${this.base(id)}/${encodeURIComponent(positionId)}`);
  }

  entries(id: string, positionId: string): Observable<Page<InvestmentEntry>> {
    return this.http.get<Page<InvestmentEntry>>(
      `${this.base(id)}/${encodeURIComponent(positionId)}/entries`,
      { params: { size: 200 } },
    );
  }

  addEntry(
    id: string,
    positionId: string,
    request: { kind: EntryKind; date: string; quantity: string },
  ): Observable<RecordedInvestmentEntry> {
    return this.writes.post<RecordedInvestmentEntry>(
      `${this.base(id)}/${encodeURIComponent(positionId)}/entries`,
      request,
    );
  }

  deleteEntry(id: string, positionId: string, entryId: string): Observable<void> {
    return this.http.delete<void>(
      `${this.base(id)}/${encodeURIComponent(positionId)}/entries/${encodeURIComponent(entryId)}`,
    );
  }

  addPrice(
    id: string,
    positionId: string,
    request: { date: string; price: string },
  ): Observable<Position> {
    return this.http.post<Position>(
      `${this.base(id)}/${encodeURIComponent(positionId)}/prices`,
      request,
    );
  }

  /** Whether the feed is on; the server says, and never names the key. */
  securityPrices(): Observable<SecurityPrices> {
    return this.http.get<SecurityPrices>('/api/security-prices');
  }
}
