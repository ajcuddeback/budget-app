import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { extra } from '../../../testing/planned-extras';
import { PlannedExtra } from '../data/planned-extra.models';
import { PlannedExtrasListComponent } from './planned-extras-list.component';

const ROWS: PlannedExtra[] = [
  extra({ id: 'pe-now', month: '2026-12', paid: '1500.0000', remaining: '500.0000' }),
  extra({ id: 'pe-next', month: '2027-01', amount: '300.0000', remaining: '300.0000' }),
  extra({
    id: 'pe-old',
    month: '2026-10',
    amount: '150.0000',
    paid: '150.0000',
    remaining: '0.0000',
    note: 'tax refund',
  }),
];

async function render(canWrite: boolean, rows = ROWS) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(PlannedExtrasListComponent);
  fixture.componentRef.setInput('rows', rows);
  fixture.componentRef.setInput('currentMonth', '2026-12');
  fixture.componentRef.setInput('canWrite', canWrite);
  fixture.componentRef.setInput('label', 'Planned extras for Visa');
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const text = (row: Element) => row.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  return { fixture, root, items: Array.from(root.querySelectorAll('li')).map(text) };
}

describe('PlannedExtrasListComponent', () => {
  it('says each row as a month, an amount and how much of it is paid', async () => {
    const { items } = await render(false);

    expect(items[0]).toContain('December 2026');
    expect(items[0]).toContain('Paid $1,500.00 of $2,000.00');
    expect(items[0]).toContain('$2,000.00');
    expect(items[1]).toContain('Not paid yet');
    expect(items[2]).toContain('Paid');
    expect(items[2]).not.toContain('Not paid yet');
  });

  it('shows a month that has passed as history, with its note', async () => {
    const { items } = await render(false);

    expect(items[2]).toContain('A month that has passed');
    expect(items[2]).toContain('tax refund');
    expect(items[0]).not.toContain('A month that has passed');
  });

  it('has no control at all for a viewer', async () => {
    const { root } = await render(false);

    expect(root.querySelectorAll('button')).toHaveLength(0);
  });

  it('offers Edit and Delete on a row that can change, and only Delete on a past one', async () => {
    const { root } = await render(true);

    const rows = Array.from(root.querySelectorAll('li'));
    const names = (row: Element) =>
      Array.from(row.querySelectorAll('button')).map((button) => button.getAttribute('aria-label'));
    expect(names(rows[0])).toEqual([
      'Edit the planned extra for December 2026',
      'Delete the planned extra for December 2026',
    ]);
    expect(names(rows[2])).toEqual(['Delete the planned extra for October 2026']);
  });

  it('reports the row that was edited or deleted, as the server sent it', async () => {
    const { fixture, root } = await render(true);
    const edited: PlannedExtra[] = [];
    const removed: PlannedExtra[] = [];
    fixture.componentInstance.edited.subscribe((row) => edited.push(row));
    fixture.componentInstance.removed.subscribe((row) => removed.push(row));

    root.querySelector<HTMLButtonElement>('button[aria-label^="Edit"]')!.click();
    root.querySelectorAll<HTMLButtonElement>('button[aria-label^="Delete"]')[2].click();

    expect(edited.map((row) => row.id)).toEqual(['pe-now']);
    expect(removed.map((row) => row.id)).toEqual(['pe-old']);
  });
});
