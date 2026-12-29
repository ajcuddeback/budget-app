import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { type } from '../../../testing/helpers';
import { extra } from '../../../testing/planned-extras';
import { Account } from '../../accounts/data/account.models';
import { Debt } from '../data/debt.models';
import { PaymentFormValue, buildLogPayment } from '../data/debt-patch';
import { PlannedExtra } from '../data/planned-extra.models';
import { LogPaymentComponent } from './log-payment.component';

/** Only what the sheet reads. */
const VISA = {
  id: 'deb-0001',
  name: 'Visa',
  currency: 'USD',
  payment: '445.0000',
  minimumPayment: '185.0000',
  rung: 2,
} as unknown as Debt;

interface Options {
  mode?: 'log' | 'extra';
  extras?: readonly PlannedExtra[];
  today?: string;
  accounts?: readonly Account[];
}

async function render(options: Options = {}) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(LogPaymentComponent);
  fixture.componentRef.setInput('debt', VISA);
  fixture.componentRef.setInput('accounts', options.accounts ?? []);
  fixture.componentRef.setInput('today', options.today ?? '2026-12-10');
  fixture.componentRef.setInput('mode', options.mode ?? 'log');
  fixture.componentRef.setInput('plannedExtras', options.extras ?? []);
  fixture.detectChanges();
  const submitted: PaymentFormValue[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  const root = fixture.nativeElement as HTMLElement;
  const settle = () => fixture.detectChanges();
  return { fixture, root, submitted, settle };
}

const submit = (root: HTMLElement) =>
  root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
const link = (root: HTMLElement) => root.querySelector<HTMLInputElement>('#payment-link');
const part = (root: HTMLElement) => root.querySelector<HTMLInputElement>('#payment-extra-part');

const DECEMBER = extra({ paid: '1500.0000', remaining: '500.0000' });

describe('LogPaymentComponent, as a plain payment', () => {
  it('is the log form it always was, with no link where there is nothing to link to', async () => {
    const { root, submitted } = await render();

    expect(root.querySelector('h2')?.textContent).toContain('Log a payment to Visa');
    expect(root.querySelector<HTMLInputElement>('#payment-amount')!.value).toBe('445');
    expect(link(root)).toBeNull();

    submit(root);
    expect(submitted).toHaveLength(1);
    expect(submitted[0]).not.toHaveProperty('plannedExtraId');
  });

  it("offers the link when the debt has a planned extra in the payment's month, and leaves it off", async () => {
    const { root, submitted } = await render({ extras: [DECEMBER] });

    expect(link(root)!.parentElement?.textContent).toContain(
      "Counts toward December 2026's planned extra",
    );
    expect(root.querySelector('#payment-link-hint')?.textContent).toContain(
      '$500.00 of the $2,000.00 planned is unpaid',
    );
    expect(link(root)!.checked).toBe(false);
    expect(part(root)).toBeNull();

    submit(root);
    expect(submitted[0].plannedExtraId).toBeUndefined();
  });

  it('offers nothing for another month, another debt or a planned extra that is paid', async () => {
    for (const extras of [
      [extra({ month: '2027-01' })],
      [extra({ debtId: 'deb-0002', target: { debtId: 'deb-0002', name: 'Car', reason: null } })],
      [extra({ paid: '2000.0000', remaining: '0.0000' })],
    ]) {
      const { root } = await render({ extras });
      expect(link(root)).toBeNull();
    }
  });

  it('offers a plan-decides row that goes to this debt now, and follows the date into its month', async () => {
    const plan = extra({ id: 'pe-plan', debtId: null, debtName: null });
    const { root, settle } = await render({ extras: [plan], today: '2026-11-20' });
    expect(link(root)).toBeNull();

    type(root, '#payment-date', '2026-12-02');
    settle();

    expect(link(root)).not.toBeNull();
  });

  it('pre-fills the part with what is left, capped at the payment, once linked, and sends both', async () => {
    const { root, submitted, settle } = await render({ extras: [DECEMBER] });

    link(root)!.click();
    settle();
    // The sheet opens with the scheduled $445, which is less than the $500 left: capped.
    expect(part(root)!.value).toBe('445');

    type(root, '#payment-amount', '300');
    settle();
    expect(part(root)!.value).toBe('300');

    // A payment above what is left leaves all that is left.
    type(root, '#payment-amount', '1000');
    settle();
    expect(part(root)!.value).toBe('500');

    type(root, '#payment-amount', '300');
    settle();

    submit(root);
    expect(submitted[0]).toMatchObject({
      amount: '300',
      plannedExtraId: 'pe-1',
      plannedExtraPart: '300',
    });
  });

  it('stops following the amount once the household edits the part', async () => {
    const { root, submitted, settle } = await render({ extras: [DECEMBER] });
    link(root)!.click();
    settle();

    type(root, '#payment-extra-part', '120');
    type(root, '#payment-amount', '445');
    settle();

    expect(part(root)!.value).toBe('120');
    submit(root);
    expect(submitted[0].plannedExtraPart).toBe('120');
  });

  it('refuses a part of nothing or a malformed one', async () => {
    const { root, submitted, settle } = await render({ extras: [DECEMBER] });
    link(root)!.click();
    settle();

    for (const bad of ['0', '1,5', 'x']) {
      type(root, '#payment-extra-part', bad);
      submit(root);
    }

    expect(submitted).toEqual([]);
  });

  it('sends the id alone when the part is cleared, so the server fills in what is left', async () => {
    const { root, submitted, settle } = await render({ extras: [DECEMBER] });
    link(root)!.click();
    settle();
    type(root, '#payment-extra-part', '');

    submit(root);

    expect(submitted[0].plannedExtraId).toBe('pe-1');
    expect(submitted[0].plannedExtraPart).toBe('');
  });
});

describe('LogPaymentComponent, as Pay extra', () => {
  it('is titled for the debt, opens with the amount empty and offers no scheduled amount', async () => {
    const { root, submitted } = await render({ mode: 'extra' });

    expect(root.querySelector('h2')?.textContent).toContain('Pay extra on Visa');
    expect(root.querySelector<HTMLInputElement>('#payment-amount')!.value).toBe('');
    expect(root.textContent).not.toContain('what is scheduled');

    submit(root);
    expect(submitted).toEqual([]);
  });

  it('pre-fills what is left of the planned extra, never the regular payment, and links it', async () => {
    const { root, submitted } = await render({ mode: 'extra', extras: [DECEMBER] });

    expect(link(root)!.checked).toBe(true);
    expect(root.querySelector<HTMLInputElement>('#payment-amount')!.value).toBe('500');
    expect(part(root)!.value).toBe('500');

    submit(root);
    expect(submitted[0]).toMatchObject({
      amount: '500',
      plannedExtraId: 'pe-1',
      plannedExtraPart: '500',
    });
  });

  it('keeps an amount the household typed, and caps the part at it', async () => {
    const { root, submitted, settle } = await render({ mode: 'extra', extras: [DECEMBER] });

    type(root, '#payment-amount', '200');
    settle();

    expect(part(root)!.value).toBe('200');
    submit(root);
    expect(submitted[0]).toMatchObject({ amount: '200', plannedExtraPart: '200' });
  });

  it('sends no link when the household turns it off, or when there is nothing to link', async () => {
    const off = await render({ mode: 'extra', extras: [DECEMBER] });
    off.root.querySelector<HTMLInputElement>('#payment-link')!.click();
    off.settle();
    type(off.root, '#payment-amount', '100');
    submit(off.root);
    expect(off.submitted[0].plannedExtraId).toBeUndefined();

    const none = await render({ mode: 'extra' });
    type(none.root, '#payment-amount', '100');
    submit(none.root);
    expect(none.submitted[0].plannedExtraId).toBeUndefined();
  });
});

describe('LogPaymentComponent, taking the payment out of an account (#88)', () => {
  const CHECKING = { id: 'acc-1', name: 'Checking', archived: false } as Account;
  const take = (root: HTMLElement) => root.querySelector<HTMLInputElement>('#payment-take-from');
  const choose = (root: HTMLElement, id: string) => {
    const select = root.querySelector<HTMLSelectElement>('#payment-account')!;
    select.value = id;
    select.dispatchEvent(new Event('change', { bubbles: true }));
  };

  for (const mode of ['log', 'extra'] as const) {
    it(`offers it ticked once an account is chosen, and sends it (${mode})`, async () => {
      const { root, submitted, settle } = await render({ mode, accounts: [CHECKING] });
      type(root, '#payment-amount', '100');
      expect(take(root)).toBeNull();

      choose(root, 'acc-1');
      settle();

      expect(take(root)!.checked).toBe(true);
      expect(take(root)!.parentElement?.textContent).toContain('Take it out of Checking');

      submit(root);
      expect(buildLogPayment(submitted[0]).recordTransaction).toBe(true);
    });
  }

  it('sends the older body when the box is unticked', async () => {
    const { root, submitted, settle } = await render({ accounts: [CHECKING] });
    choose(root, 'acc-1');
    settle();
    take(root)!.click();
    settle();

    submit(root);

    const request = buildLogPayment(submitted[0]);
    expect(request.paidFromAccountId).toBe('acc-1');
    expect('recordTransaction' in request).toBe(false);
  });

  it('is hidden again, and not sent, when the account goes back to none', async () => {
    const { root, submitted, settle } = await render({ accounts: [CHECKING] });
    choose(root, 'acc-1');
    settle();
    choose(root, '');
    settle();

    expect(take(root)).toBeNull();
    submit(root);
    expect(submitted[0].recordTransaction).toBeUndefined();
  });

  it('is hidden while the payment is linked to an existing transaction', async () => {
    const { fixture, root, settle } = await render({ accounts: [CHECKING] });
    choose(root, 'acc-1');
    fixture.componentInstance.form.controls.transactionId.setValue('t7');
    settle();

    expect(take(root)).toBeNull();
  });
});

describe("LogPaymentComponent, answering the debt's bill (#176)", () => {
  const CHECKING_ACCOUNT = {
    id: 'acc-1',
    name: 'Checking',
    currency: 'USD',
    archived: false,
  } as unknown as Account;

  async function withPreview(dates: string[]) {
    const rendered = await render({ accounts: [CHECKING_ACCOUNT] });
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      billDatesDue: dates,
    });
    const select = rendered.root.querySelector<HTMLSelectElement>('#payment-account')!;
    select.value = 'acc-1';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    type(rendered.root, '#payment-amount', '100');
    rendered.settle();
    return rendered;
  }

  it('says the one bill date it marks paid, and sends no date', async () => {
    const { root, submitted } = await withPreview(['2026-12-01']);

    expect(root.textContent).toContain('This also marks its bill paid for');
    expect(root.querySelector('#payment-bill-date')).toBeNull();
    submit(root);
    expect('billDueDate' in buildLogPayment(submitted[0])).toBe(false);
  });

  it('asks which bill date when two are due, and sends the one chosen', async () => {
    const { root, submitted, settle } = await withPreview(['2026-12-04', '2026-12-18']);
    const which = root.querySelector<HTMLSelectElement>('#payment-bill-date')!;
    expect(root.textContent).toContain('Which bill date did this pay?');

    which.value = '2026-12-18';
    which.dispatchEvent(new Event('change', { bubbles: true }));
    settle();
    submit(root);

    expect(buildLogPayment(submitted[0]).billDueDate).toBe('2026-12-18');
  });

  it('says nothing about the bill when no money moves', async () => {
    const { root, settle } = await withPreview(['2026-12-01']);
    root.querySelector<HTMLInputElement>('#payment-take-from')!.click();
    settle();

    expect(root.textContent).not.toContain('This also marks its bill paid');
  });
});

describe('LogPaymentComponent, which bill date a payment typed by hand is for (0.8.3)', () => {
  async function withDatesNear(near: string[] | undefined) {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      ...(near === undefined ? {} : { billDatesNear: near }),
    });
    type(rendered.root, '#payment-amount', '100');
    rendered.settle();
    return rendered;
  }

  it('asks which when two bill dates are open near it, and sends the one chosen', async () => {
    const { root, submitted, settle } = await withDatesNear(['2026-12-24', '2026-12-17']);
    expect(root.textContent).toContain('Which bill date is this for?');
    const which = root.querySelector<HTMLSelectElement>('#payment-bill-date')!;
    expect([...which.options].map((option) => option.value)).toEqual([
      '',
      '2026-12-24',
      '2026-12-17',
    ]);

    which.value = '2026-12-17';
    which.dispatchEvent(new Event('change', { bubbles: true }));
    settle();
    submit(root);

    expect(buildLogPayment(submitted[0]).billDueDate).toBe('2026-12-17');
  });

  it('sends no date when the person says none of them, so the server asks later', async () => {
    const { root, submitted } = await withDatesNear(['2026-12-24', '2026-12-17']);
    submit(root);

    expect('billDueDate' in buildLogPayment(submitted[0])).toBe(false);
  });

  it('asks nothing with one date or none near, or from an older server', async () => {
    for (const near of [['2026-12-24'], [], undefined]) {
      const { root, submitted } = await withDatesNear(near);
      expect(root.querySelector('#payment-bill-date')).toBeNull();
      submit(root);
      expect('billDueDate' in buildLogPayment(submitted.at(-1)!)).toBe(false);
    }
  });
});

describe('LogPaymentComponent, when its bill already paid the debt this month (#176)', () => {
  async function withBillPaid() {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      paidByItsBill: { amount: '300.0000', paidDate: '2026-12-01' },
    });
    rendered.settle();
    return rendered;
  }

  it('says so plainly, and records nothing until the person says it is another payment', async () => {
    const { root, submitted, settle } = await withBillPaid();

    expect(root.querySelector('#payment-paid-by-bill')!.textContent).toContain(
      "This debt's bill already recorded",
    );
    expect(root.querySelector('#payment-paid-by-bill-only-if')!.textContent).toContain(
      'Tick “This is another payment” only if you really made a second payment.',
    );
    submit(root);
    settle();
    expect(submitted).toHaveLength(0);
    expect(root.textContent).toContain('Tick this to record a second payment this month.');

    root.querySelector<HTMLInputElement>('#payment-another')!.click();
    settle();
    submit(root);

    expect(submitted).toHaveLength(1);
    expect(buildLogPayment(submitted[0]).confirmSecondPayment).toBe(true);
  });

  it('names the bill date the recorded payment paid, when the server says it', async () => {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      paidByItsBill: { amount: '300.0000', paidDate: '2026-12-29', dueDate: '2027-01-01' },
    });
    rendered.settle();

    const note = rendered.root.querySelector('#payment-paid-by-bill')!.textContent ?? '';
    expect(note).toContain('for the Jan 1, 2027 payment');
    expect(note).toContain('on Dec 29, 2026');
  });

  it("asks whether an early payment is the next date's, and Yes sends that date", async () => {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      possibleDueDate: '2026-12-19',
    });
    rendered.settle();

    expect(rendered.root.textContent).toContain('Is this the Dec 19, 2026 payment?');
    const yes = Array.from(rendered.root.querySelectorAll('button')).find(
      (one) => one.textContent?.trim() === 'Yes',
    ) as HTMLButtonElement;
    yes.click();
    rendered.settle();
    submit(rendered.root);

    expect(buildLogPayment(rendered.submitted[0]).billDueDate).toBe('2026-12-19');
  });

  it("sends no date when the person says it's extra", async () => {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      possibleDueDate: '2026-12-19',
    });
    rendered.settle();
    const no = Array.from(rendered.root.querySelectorAll('button')).find(
      (one) => one.textContent?.trim() === "No, it's extra",
    ) as HTMLButtonElement;
    no.click();
    rendered.settle();
    submit(rendered.root);

    expect('billDueDate' in buildLogPayment(rendered.submitted[0])).toBe(false);
    expect(buildLogPayment(rendered.submitted[0]).extraPayment).toBe(true);
  });

  it('sends nothing about extra when the question is not answered', async () => {
    const rendered = await render();
    rendered.fixture.componentRef.setInput('preview', {
      currency: 'USD',
      interest: '10.0000',
      principal: '90.0000',
      balanceBefore: '1000.0000',
      balanceAfter: '910.0000',
      possibleDueDate: '2026-12-19',
    });
    rendered.settle();
    submit(rendered.root);

    expect('extraPayment' in buildLogPayment(rendered.submitted[0])).toBe(false);
  });

  it('sends no confirmation when nothing was recorded that month', async () => {
    const { root, submitted } = await render();

    expect(root.querySelector('#payment-another')).toBeNull();
    submit(root);
    expect('confirmSecondPayment' in buildLogPayment(submitted[0])).toBe(false);
  });
});
