import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../core/auth.service';
import { I18nService } from '../../../core/i18n/i18n.service';
import { OWNER, OWNER_MEMBERSHIP, apiError, fakeAuth, settle } from '../../../testing/helpers';
import { NetWorth } from '../data/asset.models';
import { AssetsService } from '../data/assets.service';
import { NetWorthPage } from './net-worth.page';

const WORTH: NetWorth = {
  currency: 'USD',
  netWorth: '120515.7100',
  assets: '425292.1700',
  accounts: '8281.7100',
  debts: '313058.1700',
  assetsByKind: [
    { kind: 'PROPERTY', total: '410000.0000', count: 1 },
    { kind: 'PRECIOUS_METAL', total: '15292.1700', count: 2 },
  ],
  notInTotal: [
    {
      part: 'ACCOUNT',
      id: 'acc-0004',
      name: 'Berlin Savings',
      amount: '1200.0000',
      currency: 'EUR',
    },
  ],
  trend: [
    { month: '2026-09', asOf: '2026-09-30', assets: '419000.0000' },
    { month: '2026-10', asOf: '2026-10-31', assets: '421500.0000' },
    { month: '2026-11', asOf: '2026-11-30', assets: '425292.1700' },
  ],
  assetCount: 3,
};

describe('NetWorthPage', () => {
  const assetsService = { netWorth: vi.fn() };

  async function render(answer = of(WORTH)): Promise<ComponentFixture<NetWorthPage>> {
    assetsService.netWorth.mockReset();
    assetsService.netWorth.mockReturnValue(answer);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: fakeAuth({ ...OWNER, household: { ...OWNER_MEMBERSHIP, baseCurrency: 'USD' } }),
        },
        { provide: AssetsService, useValue: assetsService },
      ],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(NetWorthPage);
    await settle(fixture);
    return fixture;
  }

  const text = (fixture: ComponentFixture<NetWorthPage>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('states the server’s net worth and its three parts', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('$120,515.71');
    expect(text(fixture)).toContain('$425,292.17');
    expect(text(fixture)).toContain('$8,281.71');
    expect(text(fixture)).toContain('$313,058.17');
  });

  it('breaks assets down by kind and lists what another currency leaves out', async () => {
    const fixture = await render();

    expect(text(fixture)).toContain('Homes and property');
    expect(text(fixture)).toContain('Berlin Savings');
    expect(text(fixture)).toContain('€1,200.00');
  });

  it('draws the assets trend with its figures in a table and a sentence for the line', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('svg')).not.toBeNull();
    expect(root.querySelectorAll('.trend-table tbody tr')).toHaveLength(3);
    expect(text(fixture)).toContain(
      'Assets: $419,000.00 in September 2026 to $425,292.17 in November 2026',
    );
  });

  it('says when there is not yet a trend to draw', async () => {
    const fixture = await render(of({ ...WORTH, trend: [WORTH.trend[0]] }));

    expect(text(fixture)).toContain(
      'A line appears once your assets have values in two different months.',
    );
  });

  it('shows a failure with a way to try again', async () => {
    const fixture = await render(throwError(() => apiError(500, 'internal-error')));

    expect(text(fixture)).toContain('Try again');
  });
});
