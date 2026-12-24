import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, settle } from '../../../testing/helpers';
import { CashBackReport } from '../../accounts/data/cash-back.models';
import { CashBackService } from '../../accounts/data/cash-back.service';
import { CashBackInsightComponent } from './cash-back-insight.component';

const REPORT: CashBackReport = {
  year: 2026,
  cards: [
    {
      accountId: 'acc-0003',
      name: 'Travel Card',
      lastFour: '8820',
      archived: false,
      currency: 'USD',
      thisYear: '142.5000',
      lastYear: '96.2500',
    },
    {
      accountId: 'acc-0005',
      name: 'Grocery Card',
      lastFour: null,
      archived: false,
      currency: 'USD',
      thisYear: '40.0000',
      lastYear: '0.0000',
    },
  ],
  totals: [{ currency: 'USD', thisYear: '182.5000', lastYear: '96.2500' }],
};

describe('CashBackInsightComponent', () => {
  const service = { report: vi.fn() };

  async function render(answer: unknown): Promise<ComponentFixture<CashBackInsightComponent>> {
    service.report.mockReset();
    service.report.mockReturnValue(answer);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: CashBackService, useValue: service }],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(CashBackInsightComponent);
    await settle(fixture);
    return fixture;
  }

  it('shows the total this year and last, and each card linked to its page', async () => {
    const fixture = await render(of(REPORT));
    const element = fixture.nativeElement as HTMLElement;
    const text = element.textContent ?? '';

    expect(text).toContain('Earned in 2026');
    expect(text).toContain('$182.50');
    expect(text).toContain('Earned in 2025');
    expect(text).toContain('Travel Card');
    expect(text).toContain('$96.25 in 2025');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/accounts/acc-0003/card');
  });

  it('draws nothing when no card has any, or the server has none', async () => {
    const none = await render(of({ ...REPORT, cards: [], totals: [] }));
    expect((none.nativeElement as HTMLElement).textContent?.trim()).toBe('');

    const older = await render(throwError(() => apiError(404)));
    expect((older.nativeElement as HTMLElement).textContent?.trim()).toBe('');
  });
});
