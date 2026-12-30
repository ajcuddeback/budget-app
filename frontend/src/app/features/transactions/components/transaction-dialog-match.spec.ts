import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { settle } from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { MoveTarget, TransactionFormValue } from '../data/transaction-patch';
import { Transaction } from '../data/transaction.models';
import { TransactionDialogComponent } from './transaction-dialog.component';

/** #170: where "Match to a bill or debt" is offered on the edit form. */
const ROW: Transaction = {
  id: 't1',
  accountId: 'a1',
  accountName: 'Checking',
  date: '2026-12-01',
  amount: '-500.0000',
  currency: 'USD',
  payeeId: 'p1',
  payeeName: 'RIVERBANK INVEST',
  categoryId: null,
  categoryName: null,
  categoryParentName: null,
  note: null,
  status: 'CLEARED',
  transfer: false,
  transferGroupId: null,
  createdAt: '2026-12-01T09:00:00Z',
  updatedAt: '2026-12-01T09:00:00Z',
  version: 2,
};

const ACCOUNT: Account = {
  id: 'a1',
  name: 'Checking',
  lastFour: null,
  type: 'CHECKING',
  currency: 'USD',
  openingBalance: '0',
  balance: '0',
  archived: false,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  version: 0,
};

const TARGETS: MoveTarget[] = [];

@Component({
  selector: 'app-host',
  imports: [TransactionDialogComponent],
  template: `<app-transaction-dialog
    [transaction]="row()"
    [accounts]="accounts"
    [categories]="[]"
    [today]="'2026-12-25'"
    [investments]="targets"
    (submitted)="sent = $event"
  />`,
})
class HostComponent {
  readonly row = signal<Transaction | null>(ROW);
  readonly accounts = [ACCOUNT];
  readonly targets = TARGETS;
  sent: TransactionFormValue | null = null;
}

describe('TransactionDialogComponent, Match to a bill or debt (#170)', () => {
  async function render(row: Transaction): Promise<ComponentFixture<HostComponent>> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.row.set(row);
    await settle(fixture);
    return fixture;
  }

  const offered = (fixture: ComponentFixture<HostComponent>): boolean =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).some(
      (button) => button.textContent?.trim() === 'Match to a bill or debt',
    );

  it('is offered on money out, outside the sticky Save and Cancel', async () => {
    const fixture = await render(ROW);

    expect(offered(fixture)).toBe(true);
    const actions = (fixture.nativeElement as HTMLElement).querySelector('.dialog-actions')!;
    expect(actions.querySelector('app-match-to-bill')).toBeNull();
  });

  it('is never offered on a split row, which no one bill or debt can take whole', async () => {
    const fixture = await render({
      ...ROW,
      splits: [
        {
          id: 's1',
          categoryId: null,
          categoryName: null,
          categoryParentName: null,
          amount: '-300.0000',
        },
        {
          id: 's2',
          categoryId: null,
          categoryName: null,
          categoryParentName: null,
          amount: '-200.0000',
        },
      ],
    });

    expect(offered(fixture)).toBe(false);
  });

  it('is not offered on money in', async () => {
    expect(offered(await render({ ...ROW, amount: '500.0000' }))).toBe(false);
  });

  it('locks the amount of a row a debt payment only names, and says where to change it (#176)', async () => {
    const fixture = await render({
      ...ROW,
      debtPayment: { debtId: 'd1', name: 'Car loan', paymentId: 'p9', recordedTransaction: false },
    });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector<HTMLInputElement>('#transaction-amount')!.readOnly).toBe(true);
    expect(root.textContent).toContain('A payment on Car loan counts this.');
  });

  it('leaves the amount of a row a debt payment recorded editable: the payment follows it', async () => {
    const fixture = await render({
      ...ROW,
      debtPayment: { debtId: 'd1', name: 'Car loan', paymentId: 'p9', recordedTransaction: true },
    });

    const amount = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      '#transaction-amount',
    )!;
    expect(amount.readOnly).toBe(false);
  });
});
