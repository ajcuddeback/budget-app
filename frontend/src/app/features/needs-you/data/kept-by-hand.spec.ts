import { describe, expect, it } from 'vitest';
import { account } from '../../home/testing/home-fixtures';
import { CURRENT, LINKED, TODAY, due, keptBill } from '../testing/needs-you-fixtures';
import { keptByHand, keptKey } from './kept-by-hand';

/** Kind 5 (`bank-connections.md`, *Redesign (A)*): which bill dates are asked about with Mark paid. */

const names = (items: ReturnType<typeof keptByHand>) =>
  items.map((item) => `${item.bill.name} ${item.occurrence.dueDate}`);

describe('keptByHand', () => {
  it('asks about a bill paid from an account with no bank link', () => {
    const bills = [keptBill('gym', 'Gym', [due('2026-11-22')])];

    const items = keptByHand(bills, [CURRENT], TODAY);

    expect(names(items)).toEqual(['Gym 2026-11-22']);
    expect(items[0].account).toBe(CURRENT);
  });

  it('leaves out a bill paid from a bank-linked account: the statement settles it', () => {
    const bills = [
      keptBill('gym', 'Gym', [due('2026-11-22')], {
        paidFromAccountId: LINKED.id,
        paidFromAccountName: LINKED.name,
      }),
    ];

    expect(keptByHand(bills, [CURRENT, LINKED], TODAY)).toEqual([]);
  });

  it('asks about a bill with no paid-from account, with no account to record from', () => {
    const bills = [
      keptBill('gym', 'Gym', [due('2026-11-22')], {
        paidFromAccountId: null,
        paidFromAccountName: null,
      }),
    ];

    const items = keptByHand(bills, [CURRENT], TODAY);

    expect(names(items)).toEqual(['Gym 2026-11-22']);
    expect(items[0].account).toBeNull();
  });

  it('reads an archived paid-from account as none, even one that was linked', () => {
    const archived = account('Old', '0.0000', { archived: true, bank: { openQuestions: 0 } });
    const bills = [
      keptBill('gym', 'Gym', [due('2026-11-22')], {
        paidFromAccountId: archived.id,
        paidFromAccountName: archived.name,
      }),
    ];

    const items = keptByHand(bills, [archived], TODAY);

    expect(names(items)).toEqual(['Gym 2026-11-22']);
    expect(items[0].account).toBeNull();
  });

  it('reads a paid-from account missing from the open accounts as none', () => {
    const bills = [keptBill('gym', 'Gym', [due('2026-11-22')], { paidFromAccountId: 'gone' })];

    expect(keptByHand(bills, [CURRENT], TODAY)[0].account).toBeNull();
  });

  it('asks about an overdue date however long ago it was', () => {
    const bills = [keptBill('gym', 'Gym', [due('2026-10-01', { overdue: true })])];

    expect(names(keptByHand(bills, [CURRENT], TODAY))).toEqual(['Gym 2026-10-01']);
  });

  it('asks from today to seven days ahead, and not the day after', () => {
    const bills = [
      keptBill('gym', 'Gym', [
        due('2026-11-19'),
        due('2026-11-20'),
        due('2026-11-27'),
        due('2026-11-28'),
      ]),
    ];

    expect(names(keptByHand(bills, [CURRENT], TODAY))).toEqual([
      'Gym 2026-11-20',
      'Gym 2026-11-27',
    ]);
  });

  it('leaves out a date already paid or skipped', () => {
    const bills = [
      keptBill('gym', 'Gym', [
        due('2026-11-21', { status: 'PAID' }),
        due('2026-11-22', { status: 'SKIPPED', overdue: true }),
      ]),
    ];

    expect(keptByHand(bills, [CURRENT], TODAY)).toEqual([]);
  });

  it('leaves out a retired bill and an ended one', () => {
    const bills = [
      keptBill('retired', 'Retired', [due('2026-11-22')], { active: false }),
      keptBill('ended', 'Ended', [due('2026-11-22')], { ended: true }),
    ];

    expect(keptByHand(bills, [CURRENT], TODAY)).toEqual([]);
  });

  it('leaves out a date recorded before the start or after the end', () => {
    const bills = [
      keptBill('gym', 'Gym', [
        due('2026-11-21', { beforeStart: true }),
        due('2026-11-22', { afterEnd: true }),
      ]),
    ];

    expect(keptByHand(bills, [CURRENT], TODAY)).toEqual([]);
  });

  it('offers no account to record from when the bill is in another currency', () => {
    const bills = [keptBill('gym', 'Gym', [due('2026-11-22')], { currency: 'EUR' })];

    const items = keptByHand(bills, [CURRENT], TODAY);

    expect(names(items)).toEqual(['Gym 2026-11-22']);
    expect(items[0].account).toBeNull();
  });

  it('offers Pay a card for a debt held at a card, which the debt box does not record', () => {
    const card = account('Visa', '-300.0000', { type: 'CREDIT_CARD' });
    const bills = [
      keptBill('visa', 'Visa payment', [due('2026-11-22')], {
        debtId: 'deb-visa',
        debtName: 'Visa',
        debtPrompt: false,
      }),
    ];

    const items = keptByHand(bills, [CURRENT, card], TODAY, [
      { id: 'deb-visa', accountId: card.id },
    ]);

    expect(items[0].paysCard).toEqual({ id: card.id, name: 'Visa' });
  });

  it('offers no card for a debt the debt box records, or a bill with no debt', () => {
    const card = account('Visa', '-300.0000', { type: 'CREDIT_CARD' });
    const bills = [
      keptBill('loan', 'Car loan', [due('2026-11-22')], { debtId: 'deb-car', debtName: 'Car' }),
      keptBill('gym', 'Gym', [due('2026-11-23')]),
    ];

    const items = keptByHand(bills, [CURRENT, card], TODAY, [
      { id: 'deb-car', accountId: card.id },
    ]);

    expect(items.map((item) => item.paysCard)).toEqual([null, null]);
  });

  it('offers no card when the debts could not be read', () => {
    const bills = [
      keptBill('visa', 'Visa payment', [due('2026-11-22')], {
        debtId: 'deb-visa',
        debtName: 'Visa',
        debtPrompt: false,
      }),
    ];

    expect(keptByHand(bills, [CURRENT], TODAY)[0].paysCard).toBeNull();
  });

  it('sorts by due date, then by bill name', () => {
    const bills = [
      keptBill('zoo', 'Zoo', [due('2026-11-21')]),
      keptBill('art', 'Art', [due('2026-11-21')]),
      keptBill('old', 'Old', [due('2026-11-02', { overdue: true })]),
    ];

    expect(names(keptByHand(bills, [CURRENT], TODAY))).toEqual([
      'Old 2026-11-02',
      'Art 2026-11-21',
      'Zoo 2026-11-21',
    ]);
  });

  it('asks once about a date read in two months', () => {
    const gym = keptBill('gym', 'Gym', [due('2026-11-22')]);

    const items = keptByHand([gym, gym], [CURRENT], TODAY);

    expect(items.map(keptKey)).toEqual(['gym:2026-11-22']);
  });
});
