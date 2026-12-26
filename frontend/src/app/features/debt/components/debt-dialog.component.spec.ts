import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Account } from '../../accounts/data/account.models';
import { Debt } from '../data/debt.models';
import { DebtDialogComponent } from './debt-dialog.component';

const account = (id: string, name: string, type: Account['type']): Account =>
  ({ id, name, type, currency: 'USD', archived: false }) as Account;

const CHECKING = account('acc-1', 'Checking', 'CHECKING');
const SAVINGS = account('acc-2', 'Savings', 'SAVINGS');
const VISA = account('acc-3', 'Visa', 'CREDIT_CARD');

async function heldAtOptions(debt: Debt | null): Promise<string[]> {
  TestBed.resetTestingModule();
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(DebtDialogComponent);
  fixture.componentRef.setInput('debt', debt);
  fixture.componentRef.setInput('accounts', [CHECKING, SAVINGS, VISA]);
  fixture.componentRef.setInput('bills', []);
  fixture.componentRef.setInput('currency', 'USD');
  fixture.detectChanges();
  const select = (fixture.nativeElement as HTMLElement).querySelector<HTMLSelectElement>(
    '#debt-account',
  )!;
  return Array.from(select.options).map((option) => option.textContent?.trim() ?? '');
}

describe('DebtDialogComponent, Held at (#176)', () => {
  it('offers only cards: a loan held at checking would drop out of net worth', async () => {
    expect(await heldAtOptions(null)).toEqual(['Not tracked here', 'Visa']);
  });

  it('keeps listing the account a debt was held at before, so an edit changes nothing', async () => {
    const mortgage = { id: 'deb-1', name: 'Mortgage', accountId: 'acc-1' } as unknown as Debt;

    expect(await heldAtOptions(mortgage)).toEqual(['Not tracked here', 'Checking', 'Visa']);
  });
});
