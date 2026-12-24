import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Asset,
  AssetStatus,
  CreateAssetRequest,
  HousePriceIndex,
  MetalPrices,
  NetWorth,
  Page,
  Sale,
  SellRequest,
  UpdateAssetRequest,
} from './asset.models';
import { IdempotentWrites } from '../../../core/idempotent-writes';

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
  private readonly writes = inject(IdempotentWrites);

  /**
   * At most 100 assets per household, so one page of 200 holds them all. With no `status` the
   * server answers ALL (active and sold), which is what the holding and value pages want; the
   * list names ACTIVE or SOLD.
   */
  list(status?: AssetStatus): Observable<Page<Asset>> {
    return this.http.get<Page<Asset>>(BASE, {
      params: status ? { page: 0, size: 200, status } : { page: 0, size: 200 },
    });
  }

  /** Sell an asset, or part of a metal holding. No account named: the sale alone, no money moves. */
  sell(id: string, request: SellRequest): Observable<Sale> {
    return this.writes.post<Sale>(`${BASE}/${encodeURIComponent(id)}/sale`, request);
  }

  /** Undo the whole sale of a non-metal asset, and what the sale recorded. */
  undoSale(id: string): Observable<void> {
    return this.http.delete<void>(`${BASE}/${encodeURIComponent(id)}/sale`);
  }

  /** The asset securing one debt, if any. */
  securing(debtId: string): Observable<Page<Asset>> {
    return this.http.get<Page<Asset>>(BASE, { params: { debtId } });
  }

  create(request: CreateAssetRequest): Observable<Asset> {
    return this.writes.post<Asset>(BASE, request);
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

  /** Whether the house price index is on, and the areas a home may follow (#150). */
  houseIndex(): Observable<HousePriceIndex> {
    return this.http.get<HousePriceIndex>('/api/house-price-index');
  }
}
