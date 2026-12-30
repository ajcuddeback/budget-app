import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { settle } from '../../../testing/helpers';
import { Account } from '../../accounts/data/account.models';
import { MoveTarget, TransactionFormValue } from '../data/transaction-patch';
import { Transaction } from '../data/transaction.models';
import { TransactionDialogComponent } from './transaction-dialog.component';

/** #161: "Moved to an investment" lives in the category field of the edit form. */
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

const TARGETS: MoveTarget[] = [
  { id: 'ast-1', name: 'Robo', currency: 'USD' },
  { id: 'ast-2', name: 'ISA', currency: 'GBP' },
];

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

describe('TransactionDialogComponent, money moved', () => {
  async function render(row: Transaction | null): Promise<ComponentFixture<HostComponent>> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({});
    await TestBed.inject(I18nService).use('en-US');
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.row.set(row);
    await settle(fixture);
    return fixture;
  }

  const select = (fixture: ComponentFixture<HostComponent>): HTMLSelectElement =>
    (fixture.nativeElement as HTMLElement).querySelector('#transaction-category')!;

  it('offers the investments in the row’s currency under "Moved to an investment"', async () => {
    const fixture = await render(ROW);

    const group = select(fixture).querySelector('optgroup');
    expect(group?.label).toBe('Moved to an investment');
    expect(Array.from(group!.querySelectorAll('option')).map((o) => o.textContent?.trim())).toEqual(
      ['Robo'],
    );
  });

  it('says "Came from an investment" for money in, and offers nothing on a new row', async () => {
    const incoming = await render({ ...ROW, amount: '100.0000' });
    expect(select(incoming).querySelector('optgroup')?.label).toBe('Came from an investment');

    const fresh = await render(null);
    expect(select(fresh).querySelector('optgroup')).toBeNull();
  });

  it('shows a filed row with its investment chosen, and holds one Add money wrote', async () => {
    const chip = {
      assetId: 'ast-1',
      name: 'Robo',
      moveId: 'mov-1',
      kind: 'CONTRIBUTION' as const,
      recordedTransaction: false,
    };
    const filed = await render({ ...ROW, investment: chip });
    expect(select(filed).value).toBe('move:ast-1');
    expect(select(filed).disabled).toBe(false);

    const recorded = await render({ ...ROW, investment: { ...chip, recordedTransaction: true } });
    expect(select(recorded).disabled).toBe(true);
    expect((recorded.nativeElement as HTMLElement).textContent).toContain(
      'Added from the investment. Undo it there.',
    );
  });

  it('is not offered on a row a goal or an envelope already owns', async () => {
    const owned = await render({
      ...ROW,
      goal: { goalId: 'g1', name: 'Japan', contributionId: 'c1' },
    });
    expect(select(owned).querySelector('optgroup')).toBeNull();
  });
});
