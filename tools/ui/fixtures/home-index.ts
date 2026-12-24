/**
 * The house price index for the UI harness (#150, ADR-0072), written by hand.
 *
 * Like `asset-values.ts` this is a *shape* fixture: nothing here is a claim about the
 * application's arithmetic. The estimate is the server's rule worked by hand once, for the demo's
 * Maple Street house (`DEMO_HOME`): $372,000.00 on 1 June 2025, in Ohio, where the index went from
 * 412.66 in 2025 Q2 to 431.17 in 2026 Q3 (the quarters of `hpi_master_sample.csv`), so
 * 372000 × 431.17 ÷ 412.66, rounded to the cent, and the same for each quarter between.
 */

import { DEMO_HOME } from './asset-values.js';

/** `GET /api/house-price-index` with the index on and downloaded: a few areas, not all of them. */
export const DEMO_HOUSE_PRICE_INDEX = {
  enabled: true,
  source: 'www.fhfa.gov',
  loadedAt: '2026-12-01T03:12:00Z',
  latest: '2026-Q3',
  states: [
    { placeId: 'IN', name: 'Indiana' },
    { placeId: 'MI', name: 'Michigan' },
    { placeId: 'OH', name: 'Ohio' },
    { placeId: 'PA', name: 'Pennsylvania' },
  ],
  metros: [
    { placeId: '17460', name: 'Cleveland-Elyria, OH' },
    { placeId: '18140', name: 'Columbus, OH' },
    { placeId: '19380', name: 'Dayton-Kettering-Beavercreek, OH' },
  ],
};

/** The same with the switch off: what an instance that never turned it on answers. */
export const DEMO_HOUSE_PRICE_INDEX_OFF = {
  enabled: false,
  source: 'www.fhfa.gov',
  loadedAt: null,
  latest: null,
  states: [],
  metros: [],
};

const PLACES: Record<string, string> = Object.fromEntries(
  [...DEMO_HOUSE_PRICE_INDEX.states, ...DEMO_HOUSE_PRICE_INDEX.metros].map((place) => [
    place.placeId,
    place.name,
  ]),
);

/** The Maple Street house before it follows the index: what was paid, and when. */
export function purchasedHome(homeIndex: Record<string, unknown> | null = null) {
  return {
    ...DEMO_HOME,
    value: '372000.0000',
    valueAsOf: '2025-06-01',
    valueSource: 'MANUAL',
    estimate: null,
    homeIndex,
  };
}

/** The Maple Street house following the index for a place, valued from 2026 Q3. */
export function followingHome(area: 'STATE' | 'METRO' = 'STATE', placeId = 'OH') {
  return {
    ...DEMO_HOME,
    value: '388686.1800',
    valueAsOf: '2026-09-30',
    valueSource: 'INDEX',
    estimate: 'HOUSE_PRICE_INDEX',
    homeIndex: {
      area,
      placeId,
      placeName: PLACES[placeId] ?? null,
      series: 'PURCHASE_ONLY',
      period: '2026-Q3',
      heldBack: false,
    },
    version: DEMO_HOME.version + 1,
  };
}

/** The house's typed start, and the estimate of each quarter after it (`source` INDEX). */
export function homeIndexEntries(following: boolean) {
  const entry = (id: string, date: string, value: string, source: string) => ({
    id,
    value,
    currency: 'USD',
    date,
    source,
    createdAt: `${date}T09:00:00Z`,
  });
  const start = entry('val-0551', '2025-06-01', '372000.0000', 'MANUAL');
  if (!following) {
    return [start];
  }
  return [
    start,
    entry('val-0552', '2025-09-30', '374127.4700', 'INDEX'),
    entry('val-0553', '2025-12-31', '373568.5600', 'INDEX'),
    entry('val-0554', '2026-03-31', '377670.2400', 'INDEX'),
    entry('val-0555', '2026-06-30', '386098.9700', 'INDEX'),
    entry('val-0556', '2026-09-30', '388686.1800', 'INDEX'),
  ];
}
