import { Injectable, signal } from '@angular/core';
import { AssetKind } from './asset.models';

/** The tabs of `/assets` (#101), in their order: one per kind the household holds. */
export type AssetsTab = 'metals' | 'property' | 'vehicles' | 'investments' | 'other';

export const ASSETS_TABS: readonly AssetsTab[] = [
  'metals',
  'property',
  'vehicles',
  'investments',
  'other',
];

export const TAB_KIND: Readonly<Record<AssetsTab, AssetKind>> = {
  metals: 'PRECIOUS_METAL',
  property: 'PROPERTY',
  vehicles: 'VEHICLE',
  investments: 'INVESTMENT',
  other: 'OTHER',
};

export function isAssetsTab(candidate: string | null): candidate is AssetsTab {
  return candidate !== null && (ASSETS_TABS as readonly string[]).includes(candidate);
}

/**
 * The tab last chosen on `/assets`, kept in memory for the app's lifetime, like the debt page's.
 * Used only when the URL carries no `tab`; the URL always wins. Nothing is persisted.
 */
@Injectable({ providedIn: 'root' })
export class AssetsTabService {
  readonly last = signal<AssetsTab | null>(null);
}
