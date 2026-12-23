import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { extra } from '../../../testing/planned-extras';
import { type } from '../../../testing/helpers';
import { currentPeriod } from '../../../core/period';
import {
  PlannedExtra,
  PlannedExtraFormValue,
  PlannedExtraLimits,
} from '../data/planned-extra.models';
import { DebtChoice, PlannedExtraDialogComponent } from './planned-extra-dialog.component';

interface Options {
  row?: PlannedExtra | null;
  choices?: readonly DebtChoice[] | null;
  planTarget?: string | null;
  monthLocked?: boolean;
  error?: ApiError | null;
  limits?: PlannedExtraLimits | null;
  month?: string;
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
  set('month', options.month ?? '2026-12');
  set('monthLocked', options.monthLocked ?? false);
  set('minMonth', '2026-12');
  set('currency', 'USD');
  set('error', options.error ?? null);
  set('limits', options.limits ?? null);
  const months: string[] = [];
  fixture.componentInstance.monthChange.subscribe((month) => months.push(month));
  fixture.detectChanges();
  const submitted: PlannedExtraFormValue[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  const root = fixture.nativeElement as HTMLElement;
  return { fixture, root, submitted, months };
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
    expect(root.textContent).toContain('its month and debt are fixed');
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

  describe('limits (#128)', () => {
    const limits: PlannedExtraLimits = {
      month: '2026-12',
      limits: [
        { debtId: null, currency: 'USD', maximum: '5000.0000' },
        { debtId: 'deb-0001', currency: 'USD', maximum: '1200.0000' },
        { debtId: 'deb-0002', currency: 'USD', maximum: '0.0000' },
      ],
    };
    const choices = [
      { id: 'deb-0001', name: 'Visa' },
      { id: 'deb-0002', name: 'Car loan' },
    ];
    const optionNames = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('#planned-extra-debt option')).map((o) =>
        o.textContent?.trim(),
      );
    const hint = (root: HTMLElement) =>
      root.querySelector('#planned-extra-amount-limit')?.textContent?.replace(/\s+/g, ' ').trim();

    describe('where Let the plan decide pays in the month (#134)', () => {
      const pool = (extra: object) => ({
        month: '2099-06',
        limits: [{ debtId: null, currency: 'USD', maximum: '5000.0000', ...extra }],
      });
      const first = (root: HTMLElement) =>
        root.querySelector('#planned-extra-debt option')?.textContent?.trim();

      it('names the rung that owes in a later month, with the month', async () => {
        const { root } = await render({
          choices,
          planTarget: 'City Home Credit Card',
          month: '2099-06',
          limits: pool({ targetDebtId: 'deb-0002', targetName: 'Erica Discover' }),
        });
        expect(first(root)).toBe('Let the plan decide (Erica Discover in June 2099)');
      });

      it('says "now" for the current month, with the name the server gave', async () => {
        const month = currentPeriod();
        const { root } = await render({
          choices,
          planTarget: 'Stale name',
          month,
          limits: {
            month,
            limits: [
              {
                debtId: null,
                currency: 'USD',
                maximum: '1.0000',
                targetDebtId: 'deb-0001',
                targetName: 'City Home Credit Card',
              },
            ],
          },
        });
        expect(first(root)).toBe('Let the plan decide (City Home Credit Card now)');
      });

      it('is plain when no rung still owes in that month', async () => {
        const { root } = await render({
          choices,
          planTarget: 'City Home Credit Card',
          month: '2099-06',
          limits: pool({}),
        });
        expect(first(root)).toBe('Let the plan decide');
      });

      it("keeps today's name in the current month from a server that sends no target", async () => {
        const month = currentPeriod();
        const { root } = await render({
          choices,
          planTarget: 'Visa',
          month,
          limits: { month, limits: [{ debtId: null, currency: 'USD', maximum: '1.0000' }] },
        });
        expect(first(root)).toBe('Let the plan decide (Visa now)');
      });
    });

    it('asks for the limits of the month it is on', async () => {
      const { months } = await render({ choices });
      expect(months).toEqual(['2026-12']);
    });

    it('hides a debt the plan has cleared, and keeps Let the plan decide', async () => {
      const { root } = await render({ choices, limits });
      expect(optionNames(root)).toEqual(['Let the plan decide', 'Visa']);
    });

    it('keeps the edited row own debt even when it is cleared', async () => {
      const { root } = await render({
        choices,
        limits,
        row: extra({ debtId: 'deb-0002' }),
      });
      expect(optionNames(root)).toEqual(['Let the plan decide', 'Visa', 'Car loan']);
    });

    it('ignores limits fetched for another month', async () => {
      const { root } = await render({ choices, limits: { ...limits, month: '2027-01' } });
      expect(optionNames(root)).toEqual(['Let the plan decide', 'Visa', 'Car loan']);
      expect(hint(root)).toBe('');
    });

    it('states the most a debt can take, and the most the plan can', async () => {
      const { fixture, root } = await render({ choices, limits });
      expect(hint(root)).toBe('At most $5,000.00: that clears every debt in the plan that month.');

      const select = root.querySelector<HTMLSelectElement>('#planned-extra-debt')!;
      select.value = 'deb-0001';
      select.dispatchEvent(new Event('change'));
      fixture.detectChanges();
      expect(hint(root)).toBe('At most $1,200.00: that clears Visa that month.');
    });

    it('refuses more than the ceiling and says what it is', async () => {
      const { fixture, root, submitted } = await render({ choices, limits });
      const select = root.querySelector<HTMLSelectElement>('#planned-extra-debt')!;
      select.value = 'deb-0001';
      select.dispatchEvent(new Event('change'));

      type(root, '#planned-extra-amount', '1200.01');
      fixture.detectChanges();

      expect(root.querySelector('.field-error')?.textContent).toContain(
        "That's more than is owed in December 2026. Plan at most $1,200.00.",
      );
      const save = root.querySelector<HTMLButtonElement>('button[type="submit"]')!;
      expect(save.disabled).toBe(true);
      save.click();
      expect(submitted).toEqual([]);

      type(root, '#planned-extra-amount', '1200.00');
      fixture.detectChanges();
      expect(root.querySelector('.field-error')).toBeNull();
      expect(save.disabled).toBe(false);
      save.click();
      expect(submitted).toHaveLength(1);
    });

    it('shows the server refusal for the amount that was refused', async () => {
      TestBed.resetTestingModule();
      await TestBed.inject(I18nService).use('en-US');
      const fixture = TestBed.createComponent(PlannedExtraDialogComponent);
      const set = (name: string, value: unknown) => fixture.componentRef.setInput(name, value);
      set('debtId', 'deb-0001');
      set('debtName', 'Visa');
      set('month', '2026-12');
      set('minMonth', '2026-12');
      set('currency', 'USD');
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      type(root, '#planned-extra-amount', '2000');
      set(
        'error',
        new ApiError(422, 'planned-extra-over-balance', {
          field: 'amount',
          maximum: '900.0000',
          month: '2026-12',
        }),
      );
      fixture.detectChanges();

      expect(root.querySelector('.field-error')?.textContent).toContain(
        "That's more than is owed in December 2026. Plan at most $900.00.",
      );
      // The refusal is the field's to say, not the alert's.
      expect(root.querySelector('[role="alert"]')).toBeNull();

      type(root, '#planned-extra-amount', '900');
      fixture.detectChanges();
      expect(root.querySelector('.field-error')).toBeNull();
    });

    it('names the debt the plan pays in the Let the plan decide hint', async () => {
      const { root } = await render({
        choices,
        limits: {
          month: '2026-12',
          limits: [
            {
              debtId: null,
              currency: 'USD',
              maximum: '1200.0000',
              targetDebtId: 'deb-0001',
              targetName: 'Visa',
            },
          ],
        },
      });
      expect(hint(root)).toBe('At most $1,200.00: that clears Visa that month.');
    });

    describe('what the extra would pay down', () => {
      const figures = {
        opening: '1500.0000',
        interest: '25.5000',
        planPayment: '300.0000',
        otherExtras: '25.5000',
      };
      const withFigures: PlannedExtraLimits = {
        month: '2026-12',
        limits: [
          {
            debtId: null,
            currency: 'USD',
            maximum: '1200.0000',
            targetDebtId: 'deb-0001',
            targetName: 'Visa',
            figures,
          },
          {
            debtId: 'deb-0002',
            currency: 'USD',
            maximum: '700.0000',
            figures: {
              opening: '800.0000',
              interest: '0.0000',
              planPayment: '100.0000',
              otherExtras: '0.0000',
            },
          },
        ],
      };
      const rows = (root: HTMLElement) =>
        Array.from(root.querySelectorAll('.figures dl > div')).map((row) =>
          ['dt', 'dd']
            .map((tag) => row.querySelector(tag)?.textContent?.replace(/\s+/g, ' ').trim())
            .join(' '),
        );
      const title = (root: HTMLElement) =>
        root.querySelector('.figures-title')?.textContent?.replace(/\s+/g, ' ').trim();

      it("shows the pool target's figures from the server, then the chosen debt's", async () => {
        const { fixture, root } = await render({ choices, limits: withFigures });
        expect(title(root)).toBe('Visa in December 2026, before this extra');
        expect(rows(root)).toEqual([
          'Owed at the start of the month $1,500.00',
          'Interest that month + $25.50',
          'The plan pays (minimum and plan extra) − $300.00',
          'Your other planned extras − $25.50',
          'Still owed $1,200.00',
        ]);

        const select = root.querySelector<HTMLSelectElement>('#planned-extra-debt')!;
        select.value = 'deb-0002';
        select.dispatchEvent(new Event('change'));
        fixture.detectChanges();

        expect(title(root)).toBe('Car loan in December 2026, before this extra');
        // No other planned extras: the row is left out.
        expect(rows(root)).toEqual([
          'Owed at the start of the month $800.00',
          'Interest that month + $0.00',
          'The plan pays (minimum and plan extra) − $100.00',
          'Still owed $700.00',
        ]);
      });

      it('is absent from a server that sends no figures', async () => {
        const { root } = await render({ choices, limits });
        expect(root.querySelector('.figures')).toBeNull();
      });
    });

    it('behaves as before with no limits (an older server)', async () => {
      const { root, submitted } = await render({ choices, limits: null });
      expect(optionNames(root)).toEqual(['Let the plan decide', 'Visa', 'Car loan']);
      expect(hint(root)).toBe('');
      type(root, '#planned-extra-amount', '999999');
      submit(root);
      expect(submitted).toHaveLength(1);
    });
  });
});
