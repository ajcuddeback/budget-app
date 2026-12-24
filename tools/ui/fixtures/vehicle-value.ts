/**
 * A car's details and its estimated value (#151), for the UI harness, written by hand.
 *
 * A *shape* fixture, as `asset-values.ts` is: nothing here is a claim about the server's curve.
 * The generated assets list (`asset-api.generated.ts`) carries the Subaru with empty details and no
 * estimate; this adds what a household that filled them in would see, and answers the vehicle
 * save and the VIN lookup so the forms can be driven. **Nothing here reaches NHTSA.**
 */

/** The car the generated household owns. */
export const DEMO_CAR_ID = 'ast-0001';

export interface DemoVehicle {
  modelYear: number | null;
  make: string | null;
  model: string | null;
  trim: string | null;
  vinEnding: string | null;
  purchasePrice: string | null;
  purchaseDate: string | null;
  boughtNew: boolean | null;
  newCarFirstYear: boolean;
  estimateRate: string | null;
  estimateFrom: 'PURCHASE' | 'VALUE' | null;
  estimateStartValue: string | null;
  estimateStartDate: string | null;
  estimateShowsFrom: string | null;
}

const EMPTY: DemoVehicle = {
  modelYear: null,
  make: null,
  model: null,
  trim: null,
  vinEnding: null,
  purchasePrice: null,
  purchaseDate: null,
  boughtNew: null,
  newCarFirstYear: false,
  estimateRate: null,
  estimateFrom: null,
  estimateStartValue: null,
  estimateStartDate: null,
  estimateShowsFrom: null,
};

const FILLED: DemoVehicle = {
  modelYear: 2021,
  make: 'Subaru',
  model: 'Outback',
  trim: 'Premium',
  vinEnding: '123456',
  purchasePrice: '32000.0000',
  purchaseDate: '2023-03-15',
  boughtNew: false,
  newCarFirstYear: false,
  estimateRate: '15.0',
  estimateFrom: 'PURCHASE',
  estimateStartValue: '32000.0000',
  estimateStartDate: '2023-03-15',
  estimateShowsFrom: null,
};

/**
 * The day the estimate takes over in `waiting`: the generated value was typed on the purchase's
 * anniversary in August, so the next point is September's.
 */
const SHOWS_FROM = '2026-09-15';

/** The estimated figure the shape shows while the estimate is on, and the day it is for. */
const ESTIMATED = { value: '23214.0000', valueAsOf: '2026-08-15' };

/** What `POST /api/vin-lookup` answers: a decode of the demo car, the trim unknown. */
export const DEMO_VIN_DECODED = { modelYear: 2021, make: 'SUBARU', model: 'Outback', trim: null };

/**
 * The car's details as the harness holds them. `filled` starts with what a household entered and
 * the estimate on; `waiting` is the same just turned on, still showing the typed value until the
 * estimate takes over; `empty` (the default) is the generated car as it is.
 */
export function demoVehicle(start: 'empty' | 'filled' | 'waiting') {
  let details: DemoVehicle =
    start === 'empty'
      ? { ...EMPTY }
      : { ...FILLED, estimateShowsFrom: start === 'waiting' ? SHOWS_FROM : null };
  let estimated = start !== 'empty';
  let version = 0;

  return {
    /** The car as `GET /api/assets` lists it: details, estimate, and the estimate's figure. */
    decorate<T extends Record<string, unknown>>(asset: T): T {
      if (asset['id'] !== DEMO_CAR_ID) return asset;
      return {
        ...asset,
        version: Number(asset['version'] ?? 0) + version,
        estimate: estimated ? 'DEPRECIATION' : null,
        vehicle: { ...details },
        ...(estimated && details.estimateShowsFrom === null
          ? { ...ESTIMATED, valueSource: 'ESTIMATE' }
          : {}),
      };
    },

    /** `PUT /api/assets/{id}/vehicle`, as far as the screens need: what was sent is kept. */
    save(body: Record<string, unknown>): void {
      const text = (key: string) => (typeof body[key] === 'string' ? (body[key] as string) : null);
      const vin = body['vin'];
      details = {
        ...details,
        modelYear: typeof body['modelYear'] === 'number' ? (body['modelYear'] as number) : null,
        make: text('make'),
        model: text('model'),
        trim: text('trim'),
        vinEnding:
          vin === undefined ? details.vinEnding : typeof vin === 'string' ? vin.slice(-6) : null,
        purchasePrice: text('purchasePrice'),
        purchaseDate: text('purchaseDate'),
        boughtNew: typeof body['boughtNew'] === 'boolean' ? (body['boughtNew'] as boolean) : null,
        estimateRate: text('yearlyRate') ?? details.estimateRate,
      };
      if (Object.hasOwn(body, 'estimate')) estimated = body['estimate'] === 'DEPRECIATION';
      if (estimated) {
        const from = text('startFrom') === 'VALUE' ? 'VALUE' : 'PURCHASE';
        details = {
          ...details,
          estimateFrom: from,
          estimateRate: details.estimateRate ?? '15.0',
          estimateStartValue: from === 'VALUE' ? '16500.0000' : details.purchasePrice,
          estimateStartDate: from === 'VALUE' ? '2026-08-15' : details.purchaseDate,
        };
      }
      version += 1;
    },
  };
}
