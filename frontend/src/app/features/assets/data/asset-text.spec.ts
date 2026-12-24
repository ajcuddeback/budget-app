import { Asset } from './asset.models';
import {
  AssetFormValue,
  Formatters,
  buildUpdateAsset,
  homeIndexSaid,
  quarterSaid,
  valueSource,
} from './asset-text';

const F: Formatters = {
  money: (amount, currency) => `${currency} ${amount}`,
  month: (period) => period,
  date: (iso) => iso,
  duration: (seconds) => `${seconds}s`,
};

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
  it('names the area and the quarter of an estimate', () => {
    expect(valueSource(FOLLOWING, F, new Date('2026-12-24T00:00:00Z'))).toEqual({
      key: 'assets.index.estimated',
      params: { place: 'Ohio', period: '2026 Q3' },
    });
    expect(quarterSaid('2026-Q3')).toBe('2026 Q3');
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
