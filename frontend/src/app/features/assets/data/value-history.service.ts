import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from './asset.models';
import {
  AssetValueHistory,
  CreateValueEntryRequest,
  KindValueHistory,
  ValueEntry,
  ValueKind,
  ValueRange,
} from './value-history.models';

const BASE = '/api/assets';

/**
 * A non-metal asset's dated values, and their history per asset and per kind
 * (docs/features/assets.md, *Value history (#102)*). No household id: the server takes it from the
 * session (ADR-0017). A server a release behind answers 404 on every route here.
 */
@Injectable({ providedIn: 'root' })
export class ValueHistoryService {
  private readonly http = inject(HttpClient);

  /** Newest first. At most 1,000 per asset; one page of 200 holds the recent ones. */
  entries(assetId: string): Observable<Page<ValueEntry>> {
    return this.http.get<Page<ValueEntry>>(this.entriesUrl(assetId), {
      params: { page: 0, size: 200 },
    });
  }

  add(assetId: string, request: CreateValueEntryRequest): Observable<ValueEntry> {
    return this.http.post<ValueEntry>(this.entriesUrl(assetId), request);
  }

  remove(assetId: string, entryId: string): Observable<void> {
    return this.http.delete<void>(`${this.entriesUrl(assetId)}/${encodeURIComponent(entryId)}`);
  }

  assetHistory(assetId: string, range: ValueRange): Observable<AssetValueHistory> {
    return this.http.get<AssetValueHistory>(
      `${BASE}/${encodeURIComponent(assetId)}/value-history`,
      { params: { range } },
    );
  }

  kindHistory(kind: ValueKind, range: ValueRange): Observable<KindValueHistory> {
    return this.http.get<KindValueHistory>(`${BASE}/values/history`, { params: { kind, range } });
  }

  private entriesUrl(assetId: string): string {
    return `${BASE}/${encodeURIComponent(assetId)}/value-entries`;
  }
}
