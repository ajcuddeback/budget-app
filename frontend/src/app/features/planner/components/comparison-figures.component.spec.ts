import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { comparison, DIFFERENCE, REAL_FIGURES, SCENARIO_FIGURES } from '../../../testing/planner';
import { Comparison } from '../data/planner.models';
import { ComparisonFiguresComponent } from './comparison-figures.component';

async function labels(value: Comparison): Promise<string[]> {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(ComparisonFiguresComponent);
  fixture.componentRef.setInput('comparison', value);
  fixture.detectChanges();
  return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('tbody th')).map(
    (th) => th.textContent?.trim() ?? '',
  );
}

describe('ComparisonFiguresComponent and spending past the plan (#108)', () => {
  it('shows the two terms as rows when they are more than nothing', async () => {
    const rows = await labels(
      comparison({
        real: { ...REAL_FIGURES, overPlan: '200.0000', notInPlan: '0.0000' },
        scenario: { ...SCENARIO_FIGURES, overPlan: '250.0000', notInPlan: '40.0000' },
        difference: { ...DIFFERENCE, overPlan: '50.0000', notInPlan: '40.0000' },
      }),
    );
    expect(rows).toContain('Spent past envelopes');
    expect(rows).toContain('Spent outside your plan');
  });

  it('hides a term that is zero on both sides', async () => {
    const rows = await labels(
      comparison({
        real: { ...REAL_FIGURES, overPlan: '0.0000', notInPlan: '0.0000' },
        scenario: { ...SCENARIO_FIGURES, overPlan: '0.0000', notInPlan: '0.0000' },
        difference: { ...DIFFERENCE, overPlan: '0.0000', notInPlan: '0.0000' },
      }),
    );
    expect(rows).not.toContain('Spent past envelopes');
    expect(rows).not.toContain('Spent outside your plan');
  });

  it('renders exactly as before for a server without the fields', async () => {
    const rows = await labels(comparison());
    expect(rows).toEqual([
      'Income',
      'Committed',
      'Bills',
      'Envelopes',
      'Debt payments',
      'Goals',
      "What's left",
    ]);
  });
});
