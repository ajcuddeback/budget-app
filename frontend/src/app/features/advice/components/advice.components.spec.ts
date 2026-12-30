import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { I18nService } from '../../../core/i18n/i18n.service';
import {
  OverBy,
  OverByLine,
  Tip,
  knownTips,
  overByLineFor,
  tipsForCard,
} from '../data/advice.models';
import { CardAdviceComponent } from './card-advice.component';
import { MoneyTipsComponent } from './money-tips.component';
import { OverByComponent } from './over-by.component';

const CHECKING: OverByLine = {
  accountId: 'acc-checking',
  accountName: 'Riverbank Checking',
  accountType: 'CHECKING',
  amount: '140.0000',
  coverFrom: { accountId: 'acc-savings', accountName: 'Ally Savings', balance: '5000.0000' },
  dueDate: null,
  owed: null,
  incomeCovers: null,
};

const CITI: OverByLine = {
  accountId: 'acc-citi',
  accountName: 'CITI',
  accountType: 'CREDIT_CARD',
  amount: '90.0000',
  coverFrom: null,
  dueDate: '2026-12-15',
  owed: '1240.0000',
  incomeCovers: true,
};

const OVER: OverBy = {
  amount: '250.0000',
  fromSpending: '230.0000',
  planned: '20.0000',
  notFromAnAccount: '0.0000',
  accounts: [CHECKING, CITI],
};

const PAY: Tip = {
  key: 'card-interest:acc-citi:2027-01-15',
  kind: 'PAY_CARD_TO_AVOID_INTEREST',
  accountId: 'acc-citi',
  accountName: 'CITI',
  fromAccountId: 'acc-checking',
  fromAccountName: 'Riverbank Checking',
  amount: '1240.0000',
  dueDate: '2027-01-15',
  interest: '34.0000',
  apr: '24.990',
  days: 40,
  fromBalance: '3000.0000',
  billsBefore: '850.0000',
  incomeBefore: '1900.0000',
  lowestBalance: '310.0000',
  left: null,
  cards: [],
};

const SPENDING: Tip = {
  ...PAY,
  key: 'card-spending:2026-12',
  kind: 'CARD_SPENDING_PAST_LEFT',
  accountId: null,
  accountName: null,
  fromAccountId: null,
  fromAccountName: null,
  amount: '250.0000',
  dueDate: null,
  interest: null,
  apr: null,
  days: null,
  fromBalance: null,
  billsBefore: null,
  incomeBefore: null,
  lowestBalance: null,
  left: '50.0000',
  cards: [{ accountId: 'acc-citi', accountName: 'CITI', amount: '250.0000' }],
};

async function setUp(): Promise<void> {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  await TestBed.inject(I18nService).use('en-US');
}

function text(root: HTMLElement): string {
  return (root.textContent ?? '').replace(/\s+/g, ' ');
}

describe('OverByComponent', () => {
  async function render(over: OverBy): Promise<HTMLElement> {
    await setUp();
    const fixture = TestBed.createComponent(OverByComponent);
    fixture.componentRef.setInput('overBy', over);
    fixture.componentRef.setInput('currency', 'USD');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('names each account the spending past the plan was in, and says it moves no money', async () => {
    const root = await render(OVER);

    expect(text(root)).toContain('Where the $250.00 over came from');
    expect(text(root)).toContain('$140.00 more than planned came out of Riverbank Checking.');
    expect(text(root)).toContain('You could cover it from Ally Savings, which holds $5,000.00.');
    expect(text(root)).toContain('$90.00 more than planned is on CITI, due Dec 15, 2026.');
    expect(text(root)).toContain(
      "$20.00 is planned spending your income doesn't cover. No money has moved for it.",
    );
    expect(text(root)).toContain('Nothing here moves money.');
    expect(text(root)).not.toContain('interest may start');
  });

  it('flags a card only when the pay before its due date will not cover it', async () => {
    const root = await render({ ...OVER, accounts: [{ ...CITI, incomeCovers: false }] });

    expect(text(root)).toContain(
      "Your pay before Dec 15, 2026 won't cover the $1,240.00 it owes, so interest may start.",
    );
  });

  it('says what was spent without an account', async () => {
    const root = await render({ ...OVER, accounts: [], notFromAnAccount: '80.0000' });

    expect(text(root)).toContain('$80.00 was spent from envelopes without an account.');
  });
});

describe('MoneyTipsComponent', () => {
  async function render(
    tips: readonly Tip[],
    options: { canWrite?: boolean; canDismiss?: boolean; payHere?: boolean } = {},
  ) {
    await setUp();
    const fixture = TestBed.createComponent(MoneyTipsComponent);
    fixture.componentRef.setInput('tips', tips);
    fixture.componentRef.setInput('currency', 'USD');
    fixture.componentRef.setInput('canWrite', options.canWrite ?? false);
    fixture.componentRef.setInput('canDismiss', options.canDismiss ?? false);
    fixture.componentRef.setInput('payHere', options.payHere ?? false);
    const dismissed: string[] = [];
    const paid: Tip[] = [];
    fixture.componentInstance.dismissed.subscribe((key) => dismissed.push(key));
    fixture.componentInstance.pay.subscribe((tip) => paid.push(tip));
    fixture.detectChanges();
    return { root: fixture.nativeElement as HTMLElement, dismissed, paid };
  }

  it('shows a card tip with every step of its arithmetic', async () => {
    const { root } = await render([PAY]);

    expect(text(root)).toContain(
      'Pay CITI $1,240.00 from Riverbank Checking before Jan 15, 2027 to avoid about $34.00 of interest.',
    );
    expect(text(root)).toContain(
      '$1,240.00 × 24.99% a year ÷ 365 × 40 days carried: about $34.00.',
    );
    expect(text(root)).toContain('Riverbank Checking has $3,000.00.');
    expect(text(root)).toContain(
      'By Jan 15, 2027: $850.00 of bills due from it and $1,900.00 of pay expected.',
    );
    expect(text(root)).toContain('Paid today, it still never drops below $310.00.');
    expect(text(root)).toContain('A tip never moves money.');
  });

  it('offers a viewer neither Pay nor Dismiss', async () => {
    const { root } = await render([PAY]);

    expect(root.querySelector('a.btn, button.btn')).toBeNull();
  });

  it('links Pay to the card page with the account to pay from', async () => {
    const { root } = await render([PAY], { canWrite: true });

    const link = root.querySelector('a.btn') as HTMLAnchorElement;
    expect(link.textContent).toContain('Pay CITI');
    expect(link.getAttribute('href')).toBe('/accounts/acc-citi/card?pay=acc-checking');
  });

  it('asks the card page to open Pay from, and dismisses by key', async () => {
    const { root, paid, dismissed } = await render([PAY], {
      canWrite: true,
      canDismiss: true,
      payHere: true,
    });

    const buttons = Array.from(root.querySelectorAll('button'));
    buttons.find((one) => one.textContent?.includes('Pay CITI'))?.click();
    buttons.find((one) => one.textContent?.includes('Dismiss'))?.click();

    expect(paid.map((tip) => tip.key)).toEqual([PAY.key]);
    expect(dismissed).toEqual([PAY.key]);
  });

  it('says card spending past what is left, card by card, and links to the unplanned list', async () => {
    const { root } = await render([SPENDING]);

    expect(text(root)).toContain(
      "Your card spending outside your plan ($250.00) is more than what's left ($50.00).",
    );
    expect(text(root)).toContain('CITI: $250.00 this month');
    expect(
      (root.querySelector('a[href^="/bills"]') as HTMLAnchorElement).getAttribute('href'),
    ).toBe('/bills#left-heading');
  });

  it('leaves out a kind it does not know', async () => {
    const { root } = await render([{ ...PAY, kind: 'SOMETHING_NEWER' }]);

    expect(root.querySelectorAll('li.tip')).toHaveLength(0);
  });
});

describe('CardAdviceComponent', () => {
  it('shows nothing for a card with no tip and no share of Over by', async () => {
    await setUp();
    const fixture = TestBed.createComponent(CardAdviceComponent);
    fixture.componentRef.setInput('currency', 'USD');
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('section')).toBeNull();
  });

  it("shows the card's share of Over by and its tip", async () => {
    await setUp();
    const fixture = TestBed.createComponent(CardAdviceComponent);
    fixture.componentRef.setInput('currency', 'USD');
    fixture.componentRef.setInput('line', { ...CITI, incomeCovers: false });
    fixture.componentRef.setInput('tips', [PAY]);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(text(root)).toContain('$90.00 more than planned is on CITI, due Dec 15, 2026.');
    expect(text(root)).toContain('so interest may start');
    expect(text(root)).toContain('Pay CITI $1,240.00 from Riverbank Checking');
  });
});

describe('advice models', () => {
  it('picks the tips and the Over by line for one card', () => {
    expect(tipsForCard([PAY, SPENDING], 'acc-citi')).toEqual([PAY, SPENDING]);
    expect(tipsForCard([PAY, SPENDING], 'acc-other')).toEqual([]);
    expect(overByLineFor(OVER, 'acc-citi')).toBe(CITI);
    expect(overByLineFor(null, 'acc-citi')).toBeNull();
    expect(knownTips([{ ...PAY, kind: 'LATER' }])).toEqual([]);
  });
});
