import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Account } from '../../accounts/data/account.models';
import { Envelope } from '../../envelopes/data/envelope.models';
import { PlanCandidates } from '../data/plan-link.models';
import { TransactionDialogComponent } from './transaction-dialog.component';

const CURRENT: Account = {
  id: 'a1',
  name: 'Current',
  lastFour: '4412',
  type: 'CHECKING',
  currency: 'GBP',
  openingBalance: '100.0000',
  balance: '57.5000',
  archived: false,
  createdAt: '2026-10-01T09:00:00Z',
  updatedAt: '2026-10-11T09:00:00Z',
  version: 1,
  empty: false,
};

const FOOD: Envelope = {
  id: 'e1',
  name: 'Food',
  period: '2026-11',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  amount: '200.0000',
  spent: '0.0000',
  remaining: '200.0000',
  currency: 'GBP',
  entryCount: 0,
  empty: true,
  archived: false,
  createdAt: '2026-11-01T09:00:00Z',
  updatedAt: '2026-11-01T09:00:00Z',
  version: 0,
};

const SUGGESTED: PlanCandidates = {
  transactionId: null,
  kind: 'BILL',
  reason: null,
  currency: 'GBP',
  bills: [
    {
      billId: 'b1',
      billName: 'Water',
      dueDate: '2026-11-10',
      expectedAmount: '40.0000',
      tolerance: null,
      overdue: false,
      amountMatches: true,
      suggested: true,
      suggestedBy: 'RULE_MATCH',
      debtId: null,
      debtName: null,
      debtPrompt: false,
    },
  ],
  income: [],
  truncated: false,
};

@Component({
  imports: [TransactionDialogComponent],
  template: `<app-transaction-dialog
    [accounts]="accounts"
    [categories]="[]"
    today="2026-11-11"
    [envelopes]="envelopes"
    [planCandidates]="candidates()"
  />`,
})
class Host {
  readonly accounts = [CURRENT];
  readonly envelopes = [FOOD];
  readonly candidates = signal<PlanCandidates | null>(null);
}

async function render() {
  await TestBed.inject(I18nService).use('en-GB');
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

describe('TransactionDialogComponent pre-filled bill (#115)', () => {
  it('pre-fills nothing once an envelope is chosen', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;
    const envelope = root.querySelector<HTMLSelectElement>('#transaction-envelope')!;
    envelope.value = 'e1';
    envelope.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    fixture.componentInstance.candidates.set(SUGGESTED);
    fixture.detectChanges();
    await fixture.whenStable();

    // An envelope and a bill rule each other out: the field is not offered at all.
    expect(root.querySelector('#transaction-plan')).toBeNull();
    expect(envelope.value).toBe('e1');
  });

  it('pre-fills nothing once Envelope was used, even back to No envelope', async () => {
    const fixture = await render();
    const root: HTMLElement = fixture.nativeElement;
    const envelope = root.querySelector<HTMLSelectElement>('#transaction-envelope')!;
    envelope.value = 'e1';
    envelope.dispatchEvent(new Event('change'));
    envelope.value = '';
    envelope.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    fixture.componentInstance.candidates.set(SUGGESTED);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(root.querySelector<HTMLSelectElement>('#transaction-plan')!.value).toBe('');
    expect(root.querySelector('#transaction-plan-hint')?.textContent).not.toContain('Suggested');
  });

  it('pre-fills the suggestion when no envelope is chosen', async () => {
    const fixture = await render();
    fixture.componentInstance.candidates.set(SUGGESTED);
    fixture.detectChanges();
    await fixture.whenStable();

    const root: HTMLElement = fixture.nativeElement;
    expect(root.querySelector<HTMLSelectElement>('#transaction-plan')!.value).toBe(
      'bill|b1|2026-11-10',
    );
    expect(root.querySelector('#transaction-envelope')).toBeNull();
  });
});
