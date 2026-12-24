import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Account } from '../../accounts/data/account.models';
import { Goal } from '../data/goal.models';
import { ContributionFormValue, Direction, buildContribution } from '../data/goal-patch';
import { ContributionDialogComponent } from './contribution-dialog.component';

const GOAL = {
  id: 'g1',
  name: 'Japan',
  currency: 'USD',
  thisPeriod: { period: '2026-12', stillToCome: '0.0000' },
} as unknown as Goal;
const SAVINGS = { id: 'acc-s', name: 'Savings', archived: false } as Account;
const CHECKING = { id: 'acc-c', name: 'Checking', archived: false } as Account;

async function render(direction: Direction, keptIn: Account | null) {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(ContributionDialogComponent);
  fixture.componentRef.setInput('goal', GOAL);
  fixture.componentRef.setInput('direction', direction);
  fixture.componentRef.setInput('accounts', [SAVINGS, CHECKING]);
  fixture.componentRef.setInput('keptIn', keptIn);
  fixture.componentRef.setInput('today', '2026-12-10');
  fixture.detectChanges();
  const submitted: ContributionFormValue[] = [];
  fixture.componentInstance.submitted.subscribe((value) => submitted.push(value));
  const root = fixture.nativeElement as HTMLElement;
  const into = () => root.querySelector<HTMLSelectElement>('#contribution-into');
  const fill = () => {
    const amount = root.querySelector<HTMLInputElement>('#contribution-amount')!;
    amount.value = '40';
    amount.dispatchEvent(new Event('input', { bubbles: true }));
  };
  const send = () => root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
  return { fixture, root, submitted, into, fill, send };
}

describe('ContributionDialogComponent, a withdrawal (#89)', () => {
  it('defaults Into to the goal’s own account and sends it', async () => {
    const { root, into, fill, send, submitted } = await render('out', SAVINGS);

    expect(into()!.value).toBe('acc-s');
    expect(root.querySelector('label[for="contribution-into"]')?.textContent).toContain('Into');
    fill();
    send();

    expect(buildContribution(submitted[0], 'out')).toMatchObject({
      amount: '-40',
      intoAccountId: 'acc-s',
    });
  });

  it('defaults to none for a goal kept in no account, and sends the older body', async () => {
    const { into, fill, send, submitted } = await render('out', null);

    expect(into()!.value).toBe('');
    expect(into()!.options[0].textContent).toContain('Not into an account');
    fill();
    send();

    expect(buildContribution(submitted[0], 'out')).toEqual({ amount: '-40', date: '2026-12-10' });
  });

  it('sends the account that was chosen', async () => {
    const { into, fill, send, submitted } = await render('out', null);
    into()!.value = 'acc-c';
    into()!.dispatchEvent(new Event('change', { bubbles: true }));
    fill();
    send();

    expect(buildContribution(submitted[0], 'out').intoAccountId).toBe('acc-c');
  });

  it('offers no Into when setting money aside', async () => {
    const { into } = await render('in', SAVINGS);

    expect(into()).toBeNull();
  });
});

describe('ContributionDialogComponent, what Into records (#93)', () => {
  const choose = async (
    rendered: Awaited<ReturnType<typeof render>>,
    accountId: string,
  ): Promise<void> => {
    rendered.into()!.value = accountId;
    rendered.into()!.dispatchEvent(new Event('change', { bubbles: true }));
    rendered.fixture.detectChanges();
    await rendered.fixture.whenStable();
  };
  const hint = (root: HTMLElement) => root.querySelector('#contribution-into-hint')?.textContent;

  it('says the goal’s own account records the goal only, and gives no Into hint', async () => {
    const { root } = await render('out', SAVINGS);

    expect(root.textContent).toContain('Recorded against the goal only');
    expect(hint(root)).toBeUndefined();
  });

  it('says another account records a transfer from the goal’s own account', async () => {
    const rendered = await render('out', SAVINGS);
    await choose(rendered, 'acc-c');

    expect(hint(rendered.root)).toContain(
      'Also records the transfer from Savings into Checking, so both balances move.',
    );
    expect(rendered.into()!.getAttribute('aria-describedby')).toBe('contribution-into-hint');
    expect(rendered.root.textContent).not.toContain('Recorded against the goal only');
  });

  it('says an account records the money arriving, for a goal kept in none', async () => {
    const rendered = await render('out', null);
    await choose(rendered, 'acc-c');

    expect(hint(rendered.root)).toContain(
      'Also records the money arriving in Checking, so its balance moves.',
    );
  });
});
