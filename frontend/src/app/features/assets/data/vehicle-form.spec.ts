import { FormControl } from '@angular/forms';
import { describe, expect, it } from 'vitest';
import { Asset, VehicleDetails } from './asset.models';
import { Formatters, estimateSaid, sourceLine } from './asset-text';
import {
  applyDecoded,
  buildVehicleRequest,
  isVin,
  modelYearValidator,
  vehicleFormFrom,
  vehicleTitle,
  vinValidator,
  yearlyRateValidator,
} from './vehicle-form';

const DETAILS: VehicleDetails = {
  modelYear: 2021,
  make: 'Honda',
  model: 'Civic',
  trim: 'EX',
  vinEnding: '000000',
  purchasePrice: '32000.0000',
  purchaseDate: '2023-03-15',
  boughtNew: false,
  newCarFirstYear: false,
  estimateRate: '15.0',
  estimateFrom: 'PURCHASE',
  estimateStartValue: '32000.0000',
  estimateStartDate: '2023-03-15',
};

function car(overrides: Partial<Asset> = {}): Asset {
  return {
    id: 'car-1',
    name: 'Civic',
    kind: 'VEHICLE',
    currency: 'USD',
    valuation: 'MANUAL',
    value: '26520.0000',
    valueAsOf: '2024-05-15',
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
    createdAt: '2024-01-01T00:00:00Z',
    updatedAt: '2024-01-01T00:00:00Z',
    version: 3,
    valueSource: 'ESTIMATE',
    estimate: 'DEPRECIATION',
    vehicle: DETAILS,
    ...overrides,
  };
}

const F: Formatters = {
  money: (amount, currency) => `${currency} ${amount}`,
  month: (period) => `month ${period}`,
  date: (iso) => `day ${iso}`,
  duration: () => '',
};

const DAY = { day: (iso: string) => `day ${iso}`, time: (iso: string) => `time ${iso}` };

const valid = (validator: (c: FormControl) => unknown, value: string) =>
  validator(new FormControl(value)) === null;

describe('the VIN, year and rate rules', () => {
  it('takes 17 letters and digits without I, O or Q, in any case, with spaces round it', () => {
    expect(valid(vinValidator, ' 19xfc1f35me000000 ')).toBe(true);
    expect(isVin('19XFC1F35ME000000')).toBe(true);
    for (const bad of [
      '19XFC1F35ME00000',
      '19XFC1F35ME00000O',
      '19XFC1F35ME00000I',
      'Q'.repeat(17),
    ]) {
      expect(valid(vinValidator, bad)).toBe(false);
      expect(isVin(bad)).toBe(false);
    }
    // Empty keeps the saved one.
    expect(valid(vinValidator, '')).toBe(true);
  });

  it('takes a model year from 1900 to 2100', () => {
    expect(valid(modelYearValidator, '2021')).toBe(true);
    expect(valid(modelYearValidator, '')).toBe(true);
    for (const bad of ['1899', '2101', '21', '20x1', '2021.0']) {
      expect(valid(modelYearValidator, bad)).toBe(false);
    }
  });

  it('takes a yearly rate from 5 to 40 with at most one decimal, compared as text', () => {
    for (const good of ['5', '15', '12.5', '40', '40.0']) {
      expect(valid(yearlyRateValidator, good)).toBe(true);
    }
    for (const bad of ['4.9', '40.1', '0', '15.25', '-5', '1e1', '100']) {
      expect(valid(yearlyRateValidator, bad)).toBe(false);
    }
  });
});

describe('the form', () => {
  it('starts from the car as saved, with an empty VIN that keeps the saved one', () => {
    expect(vehicleFormFrom(car())).toEqual({
      vin: '',
      forgetVin: false,
      modelYear: '2021',
      make: 'Honda',
      model: 'Civic',
      trim: 'EX',
      purchasePrice: '32000',
      purchaseDate: '2023-03-15',
      condition: 'used',
      estimate: true,
      yearlyRate: '15',
      startFrom: 'PURCHASE',
    });
  });

  it('offers the default rate, and starts from a typed value newer than the purchase', () => {
    const form = vehicleFormFrom(
      car({
        estimate: null,
        valueSource: 'MANUAL',
        valueAsOf: '2026-06-01',
        vehicle: { ...DETAILS, estimateRate: null, estimateFrom: null, boughtNew: null },
      }),
    );

    expect(form.yearlyRate).toBe('15');
    expect(form.startFrom).toBe('VALUE');
    expect(form.condition).toBe('unknown');
    expect(form.estimate).toBe(false);
  });

  it('reads a car from a server a release behind as empty', () => {
    const form = vehicleFormFrom(car({ vehicle: undefined, estimate: undefined }));

    expect(form.make).toBe('');
    expect(form.purchasePrice).toBe('');
    expect(form.estimate).toBe(false);
  });
});

describe('the request', () => {
  it('replaces the details, keeps the VIN when the field is empty, and says the estimate is on', () => {
    const request = buildVehicleRequest(car(), vehicleFormFrom(car()));

    expect(request).toEqual({
      modelYear: 2021,
      make: 'Honda',
      model: 'Civic',
      trim: 'EX',
      purchasePrice: '32000',
      purchaseDate: '2023-03-15',
      boughtNew: false,
      yearlyRate: '15',
      estimate: 'DEPRECIATION',
      startFrom: 'PURCHASE',
      version: 3,
    });
    expect('vin' in request).toBe(false);
  });

  it('sends a typed VIN upper-cased, and forgets one only when asked', () => {
    const form = vehicleFormFrom(car());

    expect(buildVehicleRequest(car(), { ...form, vin: ' 19xfc1f35me000000 ' }).vin).toBe(
      '19XFC1F35ME000000',
    );
    expect(buildVehicleRequest(car(), { ...form, forgetVin: true, vin: 'x' }).vin).toBeNull();
  });

  it('turns the estimate off with an explicit null, and says nothing when it was never on', () => {
    const form = { ...vehicleFormFrom(car()), estimate: false };

    expect(buildVehicleRequest(car(), form).estimate).toBeNull();
    expect('estimate' in buildVehicleRequest(car({ estimate: null }), form)).toBe(false);
    expect('startFrom' in buildVehicleRequest(car({ estimate: null }), form)).toBe(false);
  });

  it('clears an emptied detail', () => {
    const form = { ...vehicleFormFrom(car()), estimate: false, trim: '  ', modelYear: '' };
    const request = buildVehicleRequest(car(), form);

    expect(request.trim).toBeNull();
    expect(request.modelYear).toBeNull();
  });
});

describe('a lookup', () => {
  it('fills only what the decoder knew', () => {
    const form = { ...vehicleFormFrom(car()), trim: 'Sport' };

    expect(applyDecoded(form, { modelYear: 2022, make: 'HONDA', model: null, trim: null })).toEqual(
      {
        ...form,
        modelYear: '2022',
        make: 'HONDA',
      },
    );
  });
});

describe('what the car says', () => {
  it('names the car from its details', () => {
    expect(vehicleTitle(car())).toBe('2021 Honda Civic EX');
    expect(vehicleTitle(car({ vehicle: { ...DETAILS, modelYear: null, trim: null } }))).toBe(
      'Honda Civic',
    );
    expect(vehicleTitle(car({ vehicle: null }))).toBeNull();
  });

  it('says the estimate in place of when it was updated', () => {
    expect(estimateSaid(car(), F)).toEqual({
      key: 'assets.estimated.purchase',
      params: { price: 'USD 32000.0000', month: 'month 2023-03', rate: '15' },
    });
    expect(sourceLine(car(), DAY, new Date())).toMatchObject({
      key: 'assets.source.estimate',
      estimate: true,
    });
    expect(
      estimateSaid(
        car({ vehicle: { ...DETAILS, estimateFrom: 'VALUE', estimateRate: '12.5' } }),
        F,
      ),
    ).toMatchObject({ key: 'assets.estimated.value', params: { rate: '12.5' } });
  });

  it('says the value is yours once the estimate is off', () => {
    const off = car({ estimate: null, valueSource: 'MANUAL' });

    expect(estimateSaid(off, F)).toBeNull();
    expect(sourceLine(off, DAY, new Date())).toMatchObject({
      key: 'assets.source.yours',
      estimate: false,
    });
  });
});
