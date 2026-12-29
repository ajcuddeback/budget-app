import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, buttonNamed, settle, type } from '../../../testing/helpers';
import { Asset, VinLookupStatus } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { VehicleCardComponent } from './vehicle-card.component';

const CAR: Asset = {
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
  vehicle: {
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
    estimateShowsFrom: null,
  },
};

const BARE: Asset = {
  ...CAR,
  estimate: null,
  valueSource: 'MANUAL',
  vehicle: {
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
  },
};

const ON: VinLookupStatus = { enabled: true, source: 'vpic.nhtsa.dot.gov' };

describe('VehicleCardComponent', () => {
  const assets = { updateVehicle: vi.fn(), lookUpVin: vi.fn() };

  async function render(
    options: {
      asset?: Asset;
      canWrite?: boolean;
      lookup?: VinLookupStatus | null;
      openWith?: string;
    } = {},
  ): Promise<ComponentFixture<VehicleCardComponent>> {
    assets.updateVehicle.mockReset();
    assets.lookUpVin.mockReset();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [{ provide: AssetsService, useValue: assets }] });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(VehicleCardComponent);
    fixture.componentRef.setInput('asset', options.asset ?? CAR);
    fixture.componentRef.setInput('canWrite', options.canWrite ?? true);
    fixture.componentRef.setInput('lookup', options.lookup ?? null);
    fixture.componentRef.setInput('openWith', options.openWith);
    await settle(fixture);
    return fixture;
  }

  const root = (fixture: ComponentFixture<VehicleCardComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;
  const text = (fixture: ComponentFixture<VehicleCardComponent>): string =>
    (root(fixture).textContent ?? '').replace(/\s+/g, ' ');

  async function edit(fixture: ComponentFixture<VehicleCardComponent>): Promise<void> {
    buttonNamed(root(fixture), 'Edit details').click();
    await settle(fixture);
  }

  function check(fixture: ComponentFixture<VehicleCardComponent>, selector: string, on: boolean) {
    const box = root(fixture).querySelector<HTMLInputElement>(selector)!;
    box.checked = on;
    box.dispatchEvent(new Event('change', { bubbles: true }));
  }

  it('says what the car is, the end of its VIN, what was paid, and the estimate', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('2021 Honda Civic EX');
    expect(text(fixture)).toContain('VIN ends in 000000');
    expect(text(fixture)).toContain('Bought for $32,000.00 on');
    expect(text(fixture)).toContain('Bought used');
    expect(root(fixture).querySelector('[data-testid="vehicle-estimate"]')?.textContent).toContain(
      'Estimated: bought for $32,000.00 in March 2023, about 15% a year',
    );
  });

  it('says when the estimate takes over from a value typed after the curve, and only then', async () => {
    const waiting: Asset = {
      ...CAR,
      valueSource: 'MANUAL',
      vehicle: { ...CAR.vehicle!, estimateShowsFrom: '2027-01-14' },
    };
    const line = (fixture: ComponentFixture<VehicleCardComponent>) =>
      root(fixture).querySelector('[data-testid="vehicle-shows-from"]');

    const fixture = await render({ asset: waiting });
    expect(line(fixture)?.textContent).toContain(
      'Showing the value you entered until the estimate takes over on',
    );
    expect(line(fixture)?.textContent).toContain('2027');

    // Already showing the estimate, turned off, or a server a release behind: no line.
    expect(line(await render())).toBeNull();
    expect(line(await render({ asset: { ...waiting, estimate: null } }))).toBeNull();
    const older = { ...CAR.vehicle! } as Partial<typeof CAR.vehicle>;
    delete older!.estimateShowsFrom;
    expect(
      line(await render({ asset: { ...CAR, vehicle: older as typeof CAR.vehicle } })),
    ).toBeNull();
  });

  it('says a car with nothing filled in is not estimated', async () => {
    const fixture = await render({ asset: BARE });

    expect(text(fixture)).toContain('No details yet.');
    expect(text(fixture)).toContain('Not estimated. Its value is what you enter.');
  });

  it('offers a viewer no edit', async () => {
    const fixture = await render({ canWrite: false });

    expect(root(fixture).querySelector('button')).toBeNull();
  });

  it('offers Fill in from the VIN only while the administrator has it on, saying what it sends', async () => {
    const off = await render({ lookup: { enabled: false, source: 'vpic.nhtsa.dot.gov' } });
    await edit(off);
    expect(root(off).querySelector('[data-testid="vin-lookup"]')).toBeNull();

    const on = await render({ lookup: ON });
    await edit(on);
    expect(root(on).querySelector('[data-testid="vin-lookup"]')).not.toBeNull();
    expect(root(on).querySelector('[data-testid="vin-lookup"]')?.textContent?.trim()).toBe(
      'Fill in from the VIN',
    );
    expect(root(on).querySelector('[data-testid="vin-lookup-note"]')?.textContent?.trim()).toBe(
      "Sends only the VIN, to the US government's free decoder.",
    );
    // The saved VIN is never shown whole; the field starts empty and says how it ends.
    expect(root(on).querySelector<HTMLInputElement>('#vehicle-vin')!.value).toBe('');
    expect(text(on)).toContain('The saved VIN ends in 000000');
  });

  it('sends nothing for a VIN that is not one, and fills what a lookup knew', async () => {
    const fixture = await render({ asset: BARE, lookup: ON });
    await edit(fixture);

    type(root(fixture), '#vehicle-vin', '19XFC1F35ME00000O');
    buttonNamed(root(fixture), 'Fill in from the VIN').click();
    await settle(fixture);
    expect(assets.lookUpVin).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('A VIN is 17 letters and digits');

    assets.lookUpVin.mockReturnValue(
      of({ modelYear: 2021, make: 'HONDA', model: 'Civic', trim: null }),
    );
    type(root(fixture), '#vehicle-vin', '19xfc1f35me000000');
    buttonNamed(root(fixture), 'Fill in from the VIN').click();
    await settle(fixture);

    expect(assets.lookUpVin).toHaveBeenCalledWith('19xfc1f35me000000');
    expect(root(fixture).querySelector<HTMLInputElement>('#vehicle-make')!.value).toBe('HONDA');
    expect(root(fixture).querySelector<HTMLInputElement>('#vehicle-year')!.value).toBe('2021');
    expect(text(fixture)).toContain('Filled in from the VIN. Check it, then save.');
    expect(assets.updateVehicle).not.toHaveBeenCalled();
  });

  it('says so when the lookup fails', async () => {
    const fixture = await render({ asset: BARE, lookup: ON });
    await edit(fixture);
    assets.lookUpVin.mockReturnValue(throwError(() => apiError(502, 'vin-lookup-unavailable')));

    type(root(fixture), '#vehicle-vin', '19XFC1F35ME000000');
    buttonNamed(root(fixture), 'Fill in from the VIN').click();
    await settle(fixture);

    expect(text(fixture)).toContain('The VIN lookup didn’t answer');
  });

  it('turns the estimate on with what was paid and saves the details together', async () => {
    const fixture = await render({ asset: BARE });
    await edit(fixture);
    assets.updateVehicle.mockReturnValue(of(CAR));
    const saved = vi.fn();
    fixture.componentInstance.saved.subscribe(saved);

    type(root(fixture), '#vehicle-make', 'Honda');
    type(root(fixture), '#vehicle-price', '32000');
    type(root(fixture), '#vehicle-date', '2023-03-15');
    check(fixture, '#vehicle-estimate', true);
    await settle(fixture);
    expect(root(fixture).querySelector('[data-testid="estimate-settings"]')).not.toBeNull();
    buttonNamed(root(fixture), 'Save details').click();
    await settle(fixture);

    expect(assets.updateVehicle).toHaveBeenCalledWith('car-1', {
      modelYear: null,
      make: 'Honda',
      model: null,
      trim: null,
      purchasePrice: '32000',
      purchaseDate: '2023-03-15',
      boughtNew: null,
      yearlyRate: '15',
      estimate: 'DEPRECIATION',
      startFrom: 'PURCHASE',
      version: 3,
    });
    expect(saved).toHaveBeenCalledWith(CAR);
    expect(text(fixture)).toContain('Details saved.');
  });

  it('opens the form with Estimate its value ticked, arriving from the Assets list (#173)', async () => {
    const fixture = await render({ asset: BARE, openWith: 'estimate' });

    expect(root(fixture).querySelector<HTMLInputElement>('#vehicle-estimate')?.checked).toBe(true);
    expect(root(fixture).querySelector('#vehicle-vin')).not.toBeNull();
  });

  it('opens the form unticked from Edit, and never for a viewer (#173)', async () => {
    const fixture = await render({ asset: BARE, openWith: 'edit' });
    expect(root(fixture).querySelector<HTMLInputElement>('#vehicle-estimate')?.checked).toBe(false);

    const viewer = await render({ asset: BARE, openWith: 'estimate', canWrite: false });
    expect(root(viewer).querySelector('#vehicle-vin')).toBeNull();
  });

  it('needs what was paid and when before it will estimate', async () => {
    const fixture = await render({ asset: BARE });
    await edit(fixture);

    check(fixture, '#vehicle-estimate', true);
    await settle(fixture);
    buttonNamed(root(fixture), 'Save details').click();
    await settle(fixture);

    expect(assets.updateVehicle).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('This field is required.');
  });

  it('turns the estimate off with an explicit null', async () => {
    const fixture = await render();
    await edit(fixture);
    assets.updateVehicle.mockReturnValue(of(BARE));

    check(fixture, '#vehicle-estimate', false);
    await settle(fixture);
    buttonNamed(root(fixture), 'Save details').click();
    await settle(fixture);

    expect(assets.updateVehicle.mock.calls[0][1]).toMatchObject({ estimate: null });
  });

  it('refuses a rate outside 5 to 40 before anything is sent', async () => {
    const fixture = await render();
    await edit(fixture);

    type(root(fixture), '#vehicle-rate', '41');
    buttonNamed(root(fixture), 'Save details').click();
    await settle(fixture);

    expect(assets.updateVehicle).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('Enter a number from 5 to 40');
  });
});
