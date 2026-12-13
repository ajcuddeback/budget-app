import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from './asset.models';
import {
  CreateMetalEntryRequest,
  MetalEntry,
  MetalHistory,
  MetalRange,
  RecordedMetalEntry,
} from './metal-history.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

const BASE = '/api/assets';

/**
 * What the household's metals were worth over time, and the Bought and Sold entries that make a
 * holding's quantity (docs/features/assets.md, *Value history*). No household id: the server
 * takes it from the session (ADR-0017). A server a release behind answers 404.
 */
@Injectable({ providedIn: 'root' })
export class MetalHistoryService {
  private readonly http = inject(HttpClient);
  private readonly writes = inject(IdempotentWrites);

  history(range: MetalRange): Observable<MetalHistory> {
    return this.http.get<MetalHistory>(`${BASE}/metals/history`, { params: { range } });
  }

  /** Newest first. At most 1,000 per holding; one page of 200 holds the recent ones. */
  entries(assetId: string): Observable<Page<MetalEntry>> {
    return this.http.get<Page<MetalEntry>>(this.entriesUrl(assetId), {
      params: { page: 0, size: 200 },
    });
  }

  add(assetId: string, request: CreateMetalEntryRequest): Observable<RecordedMetalEntry> {
    return this.writes.post<RecordedMetalEntry>(this.entriesUrl(assetId), request);
  }

  /** Says what was paid for the opening entry. Records the price only: no money moves. */
  setOpeningPrice(assetId: string, entryId: string, amount: string): Observable<MetalEntry> {
    return this.http.patch<MetalEntry>(
      `${this.entriesUrl(assetId)}/${encodeURIComponent(entryId)}`,
      { amount },
    );
  }

  remove(assetId: string, entryId: string): Observable<void> {
    return this.http.delete<void>(`${this.entriesUrl(assetId)}/${encodeURIComponent(entryId)}`);
  }

  private entriesUrl(assetId: string): string {
    return `${BASE}/${encodeURIComponent(assetId)}/metal-entries`;
  }
}
