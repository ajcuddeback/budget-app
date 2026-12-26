import { Component, signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { PaysCard } from '../../../core/debt-box';
import { I18nService } from '../../../core/i18n/i18n.service';
import { Account } from '../../accounts/data/account.models';
import { MarkPaidDialogComponent } from './mark-paid-dialog.component';

/**
 * Mark paid on a bill whose debt is paid through a card (#176, G3): the server refuses a payment
 * recorded from an account (`pay-the-card`), so the sheet says which card and offers Pay a card.
 */

const CHECKING = {
  id: 'acc-1',
  name: 'Everyday Checking',
  type: 'CHECKING',
  currency: 'USD',
  archived: false,
} as Account;

@Component({
  imports: [MarkPaidDialogComponent],
  template: `<app-mark-paid-dialog
    name="Travel Card payment"
    dueDate="2026-08-18"
    amount="200.0000"
    currency="USD"
    today="2026-08-20"
    [accounts]="accounts"
    [paysCard]="paysCard()"
    (payCardRequested)="asked.push($event)"
    (paidFrom)="recorded.push($event)"
  />`,
})
class Host {
  readonly accounts = [CHECKING];
  readonly paysCard = signal<PaysCard | null>({ id: 'acc-3', name: 'Travel Card' });
  readonly asked: PaysCard[] = [];
  readonly recorded: unknown[] = [];
}

async function render(paysCard: PaysCard | null) {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  await TestBed.inject(I18nService).use('en-US');
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.paysCard.set(paysCard);
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

function buttons(root: HTMLElement): string[] {
  return [...root.querySelectorAll('button')].map((one) => one.textContent?.trim() ?? '');
}

describe('MarkPaidDialogComponent, a bill a card pays (#176)', () => {
  it('names the card and offers Pay a card, not an account to record from', async () => {
    const fixture = await render({ id: 'acc-3', name: 'Travel Card' });
    const root = fixture.nativeElement as HTMLElement;

    expect(root.textContent).toContain(
      'This bill pays Travel Card. Use Pay a card, so its purchases are settled.',
    );
    expect(root.querySelector('#mark-paid-account')).toBeNull();
    expect(root.textContent).not.toContain('Records the payment in that account.');
    expect(buttons(root)).not.toContain('Record it');
    // Linking a transaction already recorded still marks it paid, recording no money.
    expect(buttons(root)).toContain('Use a transaction already recorded');

    const pay = [...root.querySelectorAll('button')].find(
      (one) => one.textContent?.trim() === 'Pay a card',
    )!;
    pay.click();
    expect(fixture.componentInstance.asked).toEqual([{ id: 'acc-3', name: 'Travel Card' }]);
    expect(fixture.componentInstance.recorded).toEqual([]);
  });

  it('records from an account as before for any other bill', async () => {
    const fixture = await render(null);
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('#mark-paid-account')).not.toBeNull();
    expect(buttons(root)).toContain('Record it');
    expect(buttons(root)).not.toContain('Pay a card');
  });
});
