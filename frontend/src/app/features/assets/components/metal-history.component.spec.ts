import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { apiError, buttonNamed } from '../../../testing/helpers';
import { MetalHistory, MetalRange } from '../data/metal-history.models';
import { MetalHistoryComponent } from './metal-history.component';

const HISTORY: MetalHistory = {
  resolution: 'daily',
  livePrices: true,
  currency: 'USD',
  series: [
    {
      metal: 'GOLD',
      points: [
        { at: '2026-11-03T20:00:00Z', value: '5400.10' },
        { at: '2026-11-20T20:00:00Z', value: '5450.00' },
        { at: '2026-12-03T20:00:00Z', value: '5511.58' },
      ],
    },
    {
      metal: 'SILVER',
      points: [
        { at: '2026-11-03T20:00:00Z', value: '580.00' },
        { at: '2026-12-03T20:00:00Z', value: '571.83' },
      ],
    },
    { metal: 'PLATINUM', points: [] },
  ],
};

describe('MetalHistoryComponent', () => {
  async function render(
    history: MetalHistory | null,
    options: { range?: MetalRange; failure?: ReturnType<typeof apiError> } = {},
  ): Promise<{ fixture: ComponentFixture<MetalHistoryComponent>; root: HTMLElement }> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(MetalHistoryComponent);
    fixture.componentRef.setInput('history', history);
    fixture.componentRef.setInput('range', options.range ?? '1m');
    fixture.componentRef.setInput('failure', options.failure ?? null);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  it('draws one line per metal with a price, and says the rest in the table', async () => {
    const { root } = await render(HISTORY);

    expect(root.querySelectorAll('polyline.chart-line')).toHaveLength(2);
    // Small multiples: a chart each, on its own scale, headed by name, value now and change.
    expect(root.querySelectorAll('app-line-chart')).toHaveLength(2);
    const heads = Array.from(root.querySelectorAll('.panel-head')).map((head) =>
      head.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(heads).toEqual(['Gold $5,511.58+$111.48', 'Silver $571.83-$8.17']);
    expect(root.querySelector('svg')?.getAttribute('aria-label')).toBe('Gold value over time');
    const rows = Array.from(root.querySelectorAll('tbody tr')).map((row) => row.textContent);
    expect(rows[0]).toContain('Gold');
    expect(rows[0]).toContain('$5,511.58');
    expect(rows[0]).toContain('+$111.48');
    expect(rows[1]).toContain('-$8.17');
    expect(rows[2]).toContain('Platinum');
    expect(rows[2]).toContain('No price yet');
    expect(root.querySelector('tfoot')?.textContent).toContain('+$103.31');
    expect(root.querySelector('tfoot')?.textContent).toContain('$6,083.41');
  });

  it('says the resolution and the currency, and the chart is readable without seeing it', async () => {
    const { root } = await render({ ...HISTORY, resolution: 'weekly' });

    expect(root.querySelector('[data-testid="metal-history-meta"]')?.textContent).toContain(
      'One point a week · Values in USD',
    );
    expect(root.querySelector('svg')?.getAttribute('role')).toBe('img');
    expect(root.textContent).toContain('Gold: $5,400.10 on');
  });

  it('adds the one-line note only when live prices are off', async () => {
    const on = await render(HISTORY);
    expect(on.root.textContent).not.toContain('Live prices are off');

    const off = await render({ ...HISTORY, livePrices: false });
    expect(off.root.textContent).toContain('Live prices are off, so this uses the daily prices');
  });

  it('marks the chosen range and reports a choice', async () => {
    const { fixture, root } = await render(HISTORY, { range: '3m' });
    const chosen: MetalRange[] = [];
    fixture.componentInstance.rangeChange.subscribe((range) => chosen.push(range));

    expect(buttonNamed(root, '3 months').getAttribute('aria-pressed')).toBe('true');
    expect(buttonNamed(root, '1 week').getAttribute('aria-pressed')).toBe('false');
    buttonNamed(root, '1 week').click();
    expect(chosen).toEqual(['1w']);
  });

  it('says so when there is no history yet, and draws nothing', async () => {
    const { root } = await render({ ...HISTORY, series: [] });

    expect(root.textContent).toContain('No price history yet');
    expect(root.querySelector('svg')).toBeNull();
    expect(root.querySelector('table')).toBeNull();
  });

  it('shows a failure with a way to retry', async () => {
    const { fixture, root } = await render(null, { failure: apiError(500, 'internal-error') });
    let retried = false;
    fixture.componentInstance.retry.subscribe(() => (retried = true));

    expect(root.querySelector('[role="alert"]')).not.toBeNull();
    buttonNamed(root, 'Try again').click();
    expect(retried).toBe(true);
  });

  it('shows loading while there is neither history nor failure', async () => {
    const { root } = await render(null);
    expect(root.querySelector('[role="status"]')?.textContent).toContain('Loading');
  });
});
