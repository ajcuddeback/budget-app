import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Asset,
  CreateAssetRequest,
  MetalPrices,
  NetWorth,
  Page,
  UpdateAssetRequest,
} from './asset.models';

const BASE = '/api/assets';

/**
 * Assets, net worth and the stored metal prices.
 *
 * No household id anywhere: the server resolves it from the caller's verified membership
 * (ADR-0017). **The browser never asks a price provider**: spot prices come from this server,
 * which fetched them itself, if the administrator allowed it (ADR-0050).
 */
@Injectable({ providedIn: 'root' })
export class AssetsService {
  private readonly http = inject(HttpClient);

  /** Every asset; at most 100 per household, so one page of 200 holds them all. */
  list(): Observable<Page<Asset>> {
    return this.http.get<Page<Asset>>(BASE, { params: { page: 0, size: 200 } });
  }

  /** The asset securing one debt, if any. */
  securing(debtId: string): Observable<Page<Asset>> {
    return this.http.get<Page<Asset>>(BASE, { params: { debtId } });
  }

  create(request: CreateAssetRequest): Observable<Asset> {
    return this.http.post<Asset>(BASE, request);
  }

  update(id: string, request: UpdateAssetRequest): Observable<Asset> {
    return this.http.patch<Asset>(`${BASE}/${encodeURIComponent(id)}`, request);
  }

  /** Takes the asset's value history with it; the debt it secured is untouched. */
  remove(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}`);
  }

  netWorth(): Observable<NetWorth> {
    return this.http.get<NetWorth>('/api/net-worth');
  }

  metalPrices(): Observable<MetalPrices> {
    return this.http.get<MetalPrices>('/api/metal-prices');
  }
}
