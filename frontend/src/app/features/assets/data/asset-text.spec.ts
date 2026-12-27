import { Asset } from './asset.models';
import {
  AssetFormValue,
  buildUpdateAsset,
  debtLines,
  homeIndexSaid,
  metaLine,
  sourceLine,
  sourceNotes,
} from './asset-text';

/** A home following the house price index for Ohio, valued from 2026 Q3. */
const FOLLOWING: Asset = {
  id: 'h1',
  name: 'Home',
  kind: 'PROPERTY',
  currency: 'USD',
  valuation: 'MANUAL',
  value: '391172.6000',
  valueAsOf: '2026-09-30',
  metal: null,
  quantity: null,
  unit: null,
  purity: null,
  price: null,
  debtId: null,
  debtName: null,
  debtBalance: null,
  debtCurrency: null,
  equity: null,
  equityReason: 'no-debt',
  note: null,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-12-01T00:00:00Z',
  version: 4,
  valueSource: 'INDEX',
  estimate: 'HOUSE_PRICE_INDEX',
  homeIndex: {
    area: 'STATE',
    placeId: 'OH',
    placeName: 'Ohio',
    series: 'PURCHASE_ONLY',
    period: '2026-Q3',
    heldBack: false,
  },
};

/** The form as the dialog fills it for {@link FOLLOWING}, untouched. */
function formFor(asset: Asset, changes: Partial<AssetFormValue> = {}): AssetFormValue {
  return {
    name: asset.name,
    kind: asset.kind,
    valuation: asset.valuation,
    value: '391172.6',
    valueAsOf: asset.valueAsOf ?? '',
    currency: asset.currency,
    metal: '',
    quantity: '',
    unit: 'TROY_OUNCE',
    purity: '',
    debtId: '',
    note: '',
    paid: '',
    paidFrom: '',
    followIndex: asset.estimate === 'HOUSE_PRICE_INDEX',
    indexArea: asset.homeIndex?.area ?? 'STATE',
    indexPlaceId: asset.homeIndex?.placeId ?? '',
    ...changes,
  };
}

describe('the house price index in the asset form (#150)', () => {
  it('a rename of a home that follows the index never mentions the estimate', () => {
    const request = buildUpdateAsset(FOLLOWING, formFor(FOLLOWING, { name: 'Our house' }));

    expect(request).toEqual({ name: 'Our house', version: 4 });
    expect('estimate' in request).toBe(false);
  });

  it('a rename of a home that never followed it does not mention it either', () => {
    const typed: Asset = { ...FOLLOWING, estimate: null, homeIndex: null, valueSource: 'MANUAL' };

    const request = buildUpdateAsset(typed, formFor(typed, { name: 'Our house' }));

    expect(request).toEqual({ name: 'Our house', version: 4 });
  });

  it('ticking the box starts it, with the area chosen', () => {
    const typed: Asset = { ...FOLLOWING, estimate: null, homeIndex: null, valueSource: 'MANUAL' };

    const request = buildUpdateAsset(
      typed,
      formFor(typed, { followIndex: true, indexArea: 'METRO', indexPlaceId: '18140' }),
    );

    expect(request).toEqual({
      estimate: 'HOUSE_PRICE_INDEX',
      indexArea: 'METRO',
      indexPlaceId: '18140',
      version: 4,
    });
  });

  it('a start with a value typed carries both, so it follows from that value', () => {
    const typed: Asset = { ...FOLLOWING, estimate: null, homeIndex: null, valueSource: 'MANUAL' };

    const request = buildUpdateAsset(
      typed,
      formFor(typed, {
        value: '200000.00',
        valueAsOf: '2015-02-14',
        followIndex: true,
        indexArea: 'STATE',
        indexPlaceId: 'OH',
      }),
    );

    expect(request).toEqual({
      value: '200000.00',
      valueAsOf: '2015-02-14',
      estimate: 'HOUSE_PRICE_INDEX',
      indexArea: 'STATE',
      indexPlaceId: 'OH',
      version: 4,
    });
  });

  it('unticking it stops it with an explicit null', () => {
    const request = buildUpdateAsset(FOLLOWING, formFor(FOLLOWING, { followIndex: false }));

    expect(request).toEqual({ estimate: null, version: 4 });
  });

  it('a value typed with the box cleared is only the value: the server stops the estimate', () => {
    const request = buildUpdateAsset(
      FOLLOWING,
      formFor(FOLLOWING, { value: '450000', valueAsOf: '2026-11-01', followIndex: false }),
    );

    expect(request).toEqual({ value: '450000', valueAsOf: '2026-11-01', version: 4 });
  });

  it('a value typed with the box ticked again follows on from it', () => {
    const request = buildUpdateAsset(
      FOLLOWING,
      formFor(FOLLOWING, { value: '450000', valueAsOf: '2026-11-01' }),
    );

    expect(request).toEqual({
      value: '450000',
      valueAsOf: '2026-11-01',
      estimate: 'HOUSE_PRICE_INDEX',
      indexArea: 'STATE',
      indexPlaceId: 'OH',
      version: 4,
    });
  });

  it('a car never sends the estimate', () => {
    const car: Asset = { ...FOLLOWING, kind: 'VEHICLE', estimate: null, homeIndex: null };

    expect(buildUpdateAsset(car, formFor(car, { followIndex: true, indexPlaceId: 'OH' }))).toEqual({
      version: 4,
    });
  });
});

describe('how a home that follows the index is said (#150)', () => {
  it('says an estimate from the index as one, with its day', () => {
    expect(sourceLine(FOLLOWING, DAY, new Date('2026-12-24T00:00:00Z'))).toEqual({
      key: 'assets.source.estimate',
      params: { date: 'day 2026-09-30' },
      estimate: true,
    });
  });

  it('says it is waiting when the value is the typed start, and nothing more once estimated', () => {
    const waiting: Asset = {
      ...FOLLOWING,
      valueSource: 'MANUAL',
      homeIndex: { ...FOLLOWING.homeIndex!, period: null },
    };

    expect(homeIndexSaid(waiting)).toEqual({
      key: 'assets.index.waiting',
      params: { place: 'Ohio' },
    });
    expect(homeIndexSaid(FOLLOWING)).toBeNull();
  });

  it('says when a refresh was held back', () => {
    const held: Asset = { ...FOLLOWING, homeIndex: { ...FOLLOWING.homeIndex!, heldBack: true } };

    expect(homeIndexSaid(held)).toEqual({ key: 'assets.index.heldBack' });
  });

  it('says nothing for a home that stopped following, though its area is kept', () => {
    expect(homeIndexSaid({ ...FOLLOWING, estimate: null })).toBeNull();
  });
});

const DAY = { day: (iso: string) => `day ${iso}`, time: (iso: string) => `time ${iso}` };
const NOW = new Date('2026-12-27T12:00:00Z');

describe('the source line (#180)', () => {
  const typed: Asset = { ...FOLLOWING, valueSource: 'MANUAL', estimate: null };

  it('says a typed value is yours, an estimate is one, and a bank’s figure the bank’s', () => {
    expect(sourceLine(typed, DAY, NOW)).toEqual({
      key: 'assets.source.yours',
      params: { date: 'day 2026-09-30' },
      estimate: false,
    });
    expect(sourceLine({ ...typed, valueSource: 'ESTIMATE' }, DAY, NOW)).toMatchObject({
      key: 'assets.source.estimate',
      estimate: true,
    });
    expect(sourceLine({ ...typed, valueSource: 'BANK' }, DAY, NOW)).toEqual({
      key: 'assets.source.bank',
      params: { date: 'day 2026-09-30' },
      estimate: false,
    });
  });

  it('says a live price with its time, its day once a day old, and none yet', () => {
    const live: Asset = {
      ...typed,
      valuation: 'LIVE_PRICE',
      valueAsOf: null,
      price: { price: '1.0000', currency: 'USD', takenAt: '2026-12-27T09:00:00Z' },
    };

    expect(sourceLine(live, DAY, NOW)).toMatchObject({
      key: 'assets.source.live',
      params: { when: 'time 2026-12-27T09:00:00Z' },
    });
    expect(
      sourceLine({ ...live, price: { ...live.price!, takenAt: '2026-12-25T09:00:00Z' } }, DAY, NOW),
    ).toMatchObject({ params: { when: 'day 2026-12-25T09:00:00Z' } });
    expect(sourceLine({ ...live, price: null }, DAY, NOW).key).toBe('assets.noPriceYet');
  });

  it('says what an investment valued from its holdings is waiting for', () => {
    const held: Asset = { ...typed, valuation: 'HOLDINGS', valueAsOf: null, unpricedPositions: 2 };

    expect(sourceLine(held, DAY, NOW)).toMatchObject({
      key: 'assets.invest.unpriced',
      params: { count: 2 },
    });
    expect(sourceLine({ ...held, unpricedPositions: 0 }, DAY, NOW).key).toBe(
      'assets.invest.fromHoldings',
    );
  });

  it('says there is no value yet rather than a date', () => {
    expect(sourceLine({ ...typed, valueAsOf: null, value: null }, DAY, NOW).key).toBe(
      'assets.noValue',
    );
  });

  it('notes a bank that cannot be reached, and a home waiting for the index', () => {
    const failing: Asset = {
      ...typed,
      valueSource: 'BANK',
      bankCheck: { checkedAt: '2026-12-01T09:00:00Z', failing: true },
    };
    expect(sourceNotes(failing, { date: (iso) => iso })).toEqual([
      { key: 'bank.check.failing', params: { date: '2026-12-01T09:00:00Z' } },
    ]);
    expect(sourceNotes({ ...FOLLOWING, valueSource: 'MANUAL' }, { date: (iso) => iso })).toEqual([
      { key: 'assets.index.waiting', params: { place: 'Ohio' } },
    ]);
    expect(sourceNotes(typed, { date: (iso) => iso })).toEqual([]);
  });
});

describe('the meta line and the debt lines (#180)', () => {
  const t = (key: string, params?: Readonly<Record<string, string>>) =>
    params ? `${key} ${JSON.stringify(params)}` : key;

  it('says a metal holding’s weight and metal, and what anything else is and is tied to', () => {
    const metal: Asset = {
      ...FOLLOWING,
      kind: 'PRECIOUS_METAL',
      metal: 'GOLD',
      quantity: '79.880000',
      unit: 'GRAM',
    };
    expect(metaLine(metal, t)).toBe(
      'assets.meta.grams {"quantity":"79.88","metal":"assets.metalName.GOLD"}',
    );
    expect(metaLine({ ...metal, unit: 'TROY_OUNCE', quantity: '20' }, t)).toBe(
      'assets.meta.ounces {"quantity":"20","metal":"assets.metalName.GOLD"}',
    );
    expect(metaLine({ ...FOLLOWING, kind: 'VEHICLE', debtId: 'd', debtName: 'Car loan' }, t)).toBe(
      'assets.meta.tied {"kind":"assets.noun.VEHICLE","debt":"Car loan"}',
    );
    expect(metaLine({ ...FOLLOWING, kind: 'OTHER' }, t)).toBe('assets.noun.OTHER');
  });

  it('says the debt still owed with its minus and the server’s equity, or why there is none', () => {
    const secured: Asset = {
      ...FOLLOWING,
      debtId: 'd',
      debtName: 'Car loan',
      debtBalance: '10650.0000',
      debtCurrency: 'USD',
      equity: '5850.0000',
      equityReason: null,
    };

    expect(debtLines(FOLLOWING)).toBeNull();
    expect(debtLines(secured)).toEqual({
      owedLabel: { key: 'assets.debt.owed', params: { debt: 'Car loan' } },
      owed: { amount: '-10650.0000', currency: 'USD' },
      outright: { amount: '5850.0000', currency: 'USD' },
      why: null,
    });
    expect(debtLines({ ...secured, equity: null, equityReason: 'currency-differs' })).toMatchObject(
      {
        outright: null,
        why: { key: 'assets.debt.otherCurrency' },
      },
    );
    expect(debtLines({ ...secured, equity: null, equityReason: 'no-value' })?.why).toEqual({
      key: 'assets.debt.noValue',
    });
  });
});
