import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { extra } from '../../../testing/planned-extras';
import { type } from '../../../testing/helpers';
import { PlannedExtra, PlannedExtraFormValue } from '../data/planned-extra.models';
import { DebtChoice, PlannedExtraDialogComponent } from './planned-extra-dialog.component';

interface Options {
  row?: PlannedExtra | null;
  choices?: readonly DebtChoice[] | null;
  planTarget?: string | null;
  monthLocked?: boolean;
  error?: ApiError | null;
}

async function render(options: Options = {}) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(PlannedExtraDialogComponent);
  const set = (name: string, value: unknown) => fixture.componentRef.setInput(name, value);
  set('row', options.row ?? null);
  set('choices', options.choices ?? null);
  set('planTarget', options.planTarget ?? null);
  set('debtId', options.row?.debtId ?? (options.choices ? '' : 'deb-0001'));
  set('debtName', options.choices ? null : 'Visa');
  set('month', '2026-12');
  set('monthLocked', options.monthLocked ?? false);
  set('minMonth', '2026-12');
  set('currency', 'USD');
  set('error', options.error ?? null);
  fixture.detectChanges();
  const submitted: PlannedExtraFormValue[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  const root = fixture.nativeElement as HTMLElement;
  return { fixture, root, submitted };
}

const submit = (root: HTMLElement) =>
  root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();

describe('PlannedExtraDialogComponent', () => {
  it('adds for the debt it was opened on, starting at the month given', async () => {
    const { root, submitted } = await render();

    expect(root.querySelector('h2')?.textContent).toContain('Add a planned extra payment');
    expect(root.querySelector('#planned-extra-debt')).toBeNull();
    expect(root.querySelector<HTMLInputElement>('#planned-extra-month')!.value).toBe('2026-12');
    expect(root.querySelector<HTMLInputElement>('#planned-extra-month')!.min).toBe('2026-12');

    type(root, '#planned-extra-amount', '2000.00');
    submit(root);

    expect(submitted).toEqual([
      { debtId: 'deb-0001', month: '2026-12', amount: '2000.00', note: '' },
    ]);
  });

  it('keeps the amount a string and refuses nothing, zero or a malformed figure', async () => {
    const { root, submitted } = await render();

    for (const bad of ['', '0', '0.00', '12,5', 'abc']) {
      type(root, '#planned-extra-amount', bad);
      submit(root);
    }

    expect(submitted).toEqual([]);
  });

  it('on the Budget page offers Let the plan decide first, with where it goes now', async () => {
    const { root, submitted } = await render({
      choices: [
        { id: 'deb-0001', name: 'Visa' },
        { id: 'deb-0002', name: 'Car loan' },
      ],
      planTarget: 'Visa',
      monthLocked: true,
    });

    const options = Array.from(root.querySelectorAll('#planned-extra-debt option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(options).toEqual(['Let the plan decide (Visa now)', 'Visa', 'Car loan']);
    // The month is the one on screen: stated, not chosen.
    expect(root.querySelector('#planned-extra-month')).toBeNull();
    expect(root.textContent).toContain('For December 2026.');

    type(root, '#planned-extra-amount', '500');
    submit(root);
    expect(submitted[0]).toMatchObject({ debtId: '', month: '2026-12', amount: '500' });
  });

  it('says Let the plan decide plainly when no debt can take it yet', async () => {
    const { root } = await render({ choices: [], planTarget: null });

    expect(root.querySelector('#planned-extra-debt option')?.textContent?.trim()).toBe(
      'Let the plan decide',
    );
  });

  it('fills the sheet from the row when changing one', async () => {
    const { root } = await render({ row: extra({ note: 'bonus' }) });

    expect(root.querySelector('h2')?.textContent).toContain('Change a planned extra payment');
    expect(root.querySelector<HTMLInputElement>('#planned-extra-amount')!.value).toBe('2000');
    expect(root.querySelector<HTMLInputElement>('#planned-extra-note')!.value).toBe('bonus');
    expect(root.querySelector<HTMLInputElement>('#planned-extra-month')!.disabled).toBe(false);
  });

  it('pins the month when payments count toward the row, and says why and what it cannot go below', async () => {
    const { root } = await render({
      row: extra({ paid: '1500.0000', remaining: '500.0000' }),
      choices: [{ id: 'deb-0001', name: 'Visa' }],
    });

    expect(root.querySelector<HTMLInputElement>('#planned-extra-month')!.disabled).toBe(true);
    expect(root.querySelector<HTMLSelectElement>('#planned-extra-debt')!.disabled).toBe(true);
    expect(root.textContent).toContain('it stays on its month and its debt');
    expect(root.querySelector('#planned-extra-amount-hint')?.textContent).toContain(
      '$1,500.00 is already paid toward this',
    );
  });

  it('shows the server refusal in its own words', async () => {
    const { root } = await render({
      error: new ApiError(422, 'planned-extra-has-payments', { reason: 'below-paid' }),
    });

    expect(root.querySelector('[role="alert"]')?.textContent).toContain(
      "can't be less than what is paid",
    );
  });
});
