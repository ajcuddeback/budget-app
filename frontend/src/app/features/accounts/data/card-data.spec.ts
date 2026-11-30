import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { CardItem, ageInDays, localToday, tickedTotal, ticksFor, unpaidAge } from './card.models';
import { CardsService } from './cards.service';

function item(id: string, owed: string, date = '2026-08-01'): CardItem {
  return {
    transactionId: id,
    date,
    payeeName: null,
    note: null,
    charge: null,
    amount: `-${owed}`,
    owed,
  };
}

const ITEMS = [item('a', '40.0000'), item('b', '30.0000'), item('c', '5.0000')];

describe('ticksFor', () => {
  it('ticks the oldest items the amount covers in full and stops at the first it cannot', () => {
    expect([...ticksFor(ITEMS, '50')]).toEqual(['a']);
    expect([...ticksFor(ITEMS, '70')]).toEqual(['a', 'b']);
    expect([...ticksFor(ITEMS, '75.00')]).toEqual(['a', 'b', 'c']);
  });

  it('ticks nothing for an amount smaller than the oldest item, even if a later one fits', () => {
    expect(ticksFor(ITEMS, '39.99').size).toBe(0);
  });

  it('adds the ticked figures exactly, in minor units', () => {
    const odd = [item('x', '0.1000'), item('y', '0.2000')];
    expect(tickedTotal(odd, new Set(['x', 'y']))).toBe('0.3000');
    expect(ticksFor(odd, '0.3').size).toBe(2);
  });
});

describe('ageInDays', () => {
  it('counts whole calendar days, across a month and a leap day', () => {
    expect(ageInDays('2026-08-01', '2026-08-07')).toBe(6);
    expect(ageInDays('2028-02-28', '2028-03-01')).toBe(2);
  });

  it('is never negative for an item dated after today', () => {
    expect(ageInDays('2026-08-08', '2026-08-07')).toBe(0);
  });

  it('says today, one day, or the number of days', () => {
    expect(unpaidAge('2026-08-07', '2026-08-07').key).toBe('card.unpaidToday');
    expect(unpaidAge('2026-08-06', '2026-08-07').key).toBe('card.unpaidOneDay');
    expect(unpaidAge('2026-08-01', '2026-08-07')).toEqual({
      key: 'card.unpaidDays',
      params: { days: 6 },
    });
  });

  it('takes today from the local calendar', () => {
    expect(localToday(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05');
  });
});

describe('CardsService', () => {
  it('reads the page, pays, logs a charge and adds to the plan under the escaped account id', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const cards = TestBed.inject(CardsService);

    cards.get('a/1').subscribe();
    cards
      .pay('a/1', { fromAccountId: 'c', amount: '40.00', date: '2026-08-05', itemIds: ['x'] })
      .subscribe();
    cards.charge('a/1', { kind: 'INTEREST', amount: '1.20', date: '2026-08-05' }).subscribe();
    cards.addToPlan('a/1', { minimumPayment: '35', apr: '22.9' }).subscribe();

    expect(http.expectOne('/api/accounts/a%2F1/card').request.method).toBe('GET');
    const paid = http.expectOne('/api/accounts/a%2F1/card-payments');
    expect(paid.request.body).toEqual({
      fromAccountId: 'c',
      amount: '40.00',
      date: '2026-08-05',
      itemIds: ['x'],
    });
    expect(http.expectOne('/api/accounts/a%2F1/card-charges').request.body.amount).toBe('1.20');
    expect(http.expectOne('/api/accounts/a%2F1/debt').request.method).toBe('POST');
    http.verify();
  });
});
