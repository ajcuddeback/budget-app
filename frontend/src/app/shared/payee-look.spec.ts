import { describe, expect, it } from 'vitest';
import { categoryLook, initials, monogramPair } from './payee-look';

// The same vectors are asserted on the phone (mobile/test/shared/payee_look_test.dart), so a payee
// gets the same colour and icon on both. Change them together.
describe('monogramPair', () => {
  it.each([
    ['Greenfield Market', 6],
    ['Lantern Cafe', 8],
    ['CORNER BAKERY 0441', 7],
    ['Corner Bakery', 4],
    ['Northpeak Mobile', 7],
    ['Zoë’s Café', 2],
    ['', 1],
  ])('%j is pair %i (design/README.md, Monograms)', (name, pair) => {
    expect(monogramPair(name)).toBe(pair);
  });

  it('ignores case and the spaces around the name', () => {
    expect(monogramPair('  greenfield MARKET ')).toBe(monogramPair('Greenfield Market'));
  });

  it('keys a decomposed name as its composed form', () => {
    expect(monogramPair('Zoe\u0308’s Cafe\u0301')).toBe(2);
  });

  it('hashes by code point, so a letter outside the BMP counts once', () => {
    expect(monogramPair('𝒜')).toBe((0x1d49c % 8) + 1);
  });
});

describe('initials', () => {
  it.each([
    ['Greenfield Market', 'GM'],
    ['CORNER BAKERY 0441', 'CB'],
    ['Metro Power', 'MP'],
    ['Zoë’s Café', 'ZS'],
    ['rent', 'RE'],
    ['O’Brien-Smith & Co', 'OB'],
    ['7-Eleven', '7E'],
    ['  ', '?'],
    ['', '?'],
    ['— · —', '?'],
  ])('%j → %j', (name, letters) => {
    expect(initials(name)).toBe(letters);
  });
});

describe('categoryLook', () => {
  it.each([
    ['Groceries', 'cart', 1],
    ['Eating Out', 'fork', 2],
    ['Transport', 'bus', 3],
    ['Fuel', 'fuel', 7],
    ['Car insurance', 'car', 3],
    ['Utilities', 'bolt', 5],
    ['Rent', 'house', 4],
    ['Phone', 'phone', 8],
    ['Home insurance', 'house', 4],
    ['Insurance', 'shield', 3],
    ['Streaming', 'play', 8],
    ['Vet', 'paw', 7],
    ['Gifts', 'gift', 7],
    ['Travel', 'globe', 3],
    ['Savings', 'piggy', 6],
    ['Salary', 'briefcase', 6],
    ['Council tax', 'receipt', 4],
    ['Pharmacy', 'heart', 7],
    ['Cleaner', 'sparkle', 6],
    ['COFFEE', 'fork', 2],
  ])('%j → %s on pair %i', (name, icon, pair) => {
    expect(categoryLook(name)).toEqual({ icon, pair });
  });

  it('matches whole words only', () => {
    expect(categoryLook('Cardiology')).toBeNull();
    expect(categoryLook('Taxi')).toBeNull();
    expect(categoryLook('Payments')).toBeNull();
  });

  it('matches a two-word keyword only as those two words', () => {
    expect(categoryLook('Food shop')).toEqual({ icon: 'cart', pair: 1 });
    expect(categoryLook('Food')).toBeNull();
    expect(categoryLook('Out eating')).toBeNull();
  });

  it('falls back to the parent, and to nothing', () => {
    expect(categoryLook('Lunches', 'Eating out')).toEqual({ icon: 'fork', pair: 2 });
    expect(categoryLook('Wedding', 'Adhoc')).toBeNull();
    expect(categoryLook(null, null)).toBeNull();
  });

  it('prefers the category over its parent', () => {
    expect(categoryLook('Fuel', 'Car')).toEqual({ icon: 'fuel', pair: 7 });
  });
});
