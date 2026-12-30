import { describe, expect, it } from 'vitest';
import { NOTHING_PLANNED, SUMMARY } from '../testing/home-fixtures';
import { daysLeft, firstName, heroCase, nothingPlanned } from './hero';

/** Home's hero (`dashboard.md`, *The hero*): which headline, and how many days. */

describe('firstName', () => {
  it('takes the first word of the display name, spaces trimmed', () => {
    expect(firstName('  Alex   Rivera ')).toBe('Alex');
    expect(firstName('Sam')).toBe('Sam');
  });
});

describe('heroCase', () => {
  it('is covered while something is left', () => {
    expect(heroCase({ ...SUMMARY, left: '0.0100' })).toBe('covered');
  });

  it('is planned when left is exactly zero and something is planned', () => {
    expect(heroCase({ ...SUMMARY, left: '0.0000', committed: '3200.0000' })).toBe('planned');
  });

  it('is over when left is below zero, by a single penny too', () => {
    expect(heroCase({ ...SUMMARY, left: '-0.0100' })).toBe('over');
  });

  it('is empty when every term is zero, whatever their scale', () => {
    expect(heroCase({ ...NOTHING_PLANNED, goalsSetAside: '0' })).toBe('empty');
  });

  it('is not empty while any one term is set', () => {
    const summary = { ...NOTHING_PLANNED, goalsSetAside: '50.0000', left: '-50.0000' };

    expect(nothingPlanned(summary)).toBe(false);
    expect(heroCase(summary)).toBe('over');
  });

  it('is not empty with income alone, and says what is left of it', () => {
    expect(heroCase({ ...NOTHING_PLANNED, income: '3200.0000', left: '3200.0000' })).toBe(
      'covered',
    );
  });
});

describe('daysLeft', () => {
  it('counts the days after today in its month', () => {
    expect(daysLeft('2026-11-20')).toBe(10);
    expect(daysLeft('2026-11-29')).toBe(1);
  });

  it('is zero on the last day of the month', () => {
    expect(daysLeft('2026-11-30')).toBe(0);
    expect(daysLeft('2026-12-31')).toBe(0);
  });

  it('knows February in a leap year and in another', () => {
    expect(daysLeft('2028-02-01')).toBe(28);
    expect(daysLeft('2027-02-01')).toBe(27);
  });
});
