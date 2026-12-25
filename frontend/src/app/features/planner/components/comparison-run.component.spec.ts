import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { DIFFERENCE, REAL_FIGURES, run } from '../../../testing/planner';
import { ComparisonRun } from '../data/planner.models';
import { ComparisonRunComponent } from './comparison-run.component';

async function render(value: ComparisonRun): Promise<HTMLElement> {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(ComparisonRunComponent);
  fixture.componentRef.setInput('run', value);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

const text = (root: HTMLElement): string => (root.textContent ?? '').replace(/\s+/g, ' ');

describe('ComparisonRunComponent (#86)', () => {
  it('lists every month with both sides and the difference in words', async () => {
    const root = await render(run());

    const rows = root.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(12);
    expect(rows[0].textContent).toContain('$1,150.00');
    expect(rows[0].textContent).toContain('$1,100.00');
    expect(rows[0].textContent).toContain('-$50.00 less left');
    expect(rows[0].querySelector('.diff')?.classList).toContain('tone-worse');
  });

  it('draws a line for each side, each with its words', async () => {
    const root = await render(run());

    expect(text(root)).toContain('Scenario: $1,100.00 left in');
    expect(text(root)).toContain('Real: $1,150.00 left in');
  });

  it('says a month that does not differ as the same, untinted', async () => {
    const same = run();
    same.months[3] = {
      ...same.months[3],
      scenario: REAL_FIGURES,
      difference: { ...DIFFERENCE, left: '0.0000' },
    };
    const root = await render(same);

    const row = root.querySelectorAll('tbody tr')[3];
    expect(row.querySelector('.diff')?.className).not.toMatch(/tone-/);
  });

  it('gives both debt-free months when both sides clear every debt', async () => {
    const root = await render(run({ realDebtFree: '2027-12', scenarioDebtFree: '2027-08' }));

    expect(text(root)).toContain('Debt-free in August 2027. Without these changes, December 2027.');
  });

  it('says no debt-free month when a side never clears or there is no debt', async () => {
    expect(text(await render(run()))).not.toContain('Debt-free');
    expect(text(await render(run({ realDebtFree: '2027-12' })))).not.toContain('Debt-free');
  });
});
