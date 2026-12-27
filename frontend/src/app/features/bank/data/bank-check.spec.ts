import { describe, expect, it } from 'vitest';
import { CheckFormatters, bankLines, checkedSaid, localDay, nextCheckSaid } from './bank-check';

/** Local times throughout (no `Z`), so each runs the same in any zone. */
const NOW = new Date('2026-12-25T16:00:00');
const F: CheckFormatters = {
  date: (iso) => `date(${iso})`,
  time: (iso) => `time(${iso})`,
};

describe('bankLines (#174)', () => {
  it('says the day of the figure and, apart, when the bank was checked', () => {
    const lines = bankLines(
      '2026-12-24',
      { checkedAt: '2026-12-25T15:12:00', failing: false },
      F,
      NOW,
    );

    expect(lines).toEqual([
      { key: 'bank.check.figure', params: { date: 'date(2026-12-24)' } },
      { key: 'bank.check.today', params: { time: 'time(2026-12-25T15:12:00)' } },
    ]);
  });

  it('says one line when the figure is from the day of the check', () => {
    const lines = bankLines(
      '2026-12-25',
      { checkedAt: '2026-12-25T15:12:00', failing: false },
      F,
      NOW,
    );

    expect(lines.map((line) => line.key)).toEqual(['bank.check.today']);
  });

  it('names the day of a check before today', () => {
    const lines = bankLines(
      '2026-12-23',
      { checkedAt: '2026-12-24T09:00:00', failing: false },
      F,
      NOW,
    );

    expect(lines[1]).toEqual({
      key: 'bank.check.on',
      params: { date: 'date(2026-12-24T09:00:00)', time: 'time(2026-12-24T09:00:00)' },
    });
  });

  it('says plainly when the bank cannot be reached, from the last time it was', () => {
    const since = bankLines(
      '2026-12-23',
      { checkedAt: '2026-12-23T09:00:00', failing: true },
      F,
      NOW,
    );
    const never = bankLines(null, { checkedAt: null, failing: true }, F, NOW);

    expect(since).toEqual([
      { key: 'bank.check.failing', params: { date: 'date(2026-12-23T09:00:00)' } },
    ]);
    expect(never).toEqual([{ key: 'bank.check.failingNever' }]);
  });

  it('says not checked yet before the first check, and only the figure from an older server', () => {
    expect(bankLines(null, { checkedAt: null, failing: false }, F, NOW)).toEqual([
      { key: 'bank.check.never' },
    ]);
    expect(bankLines('2026-12-24', null, F, NOW)).toEqual([
      { key: 'bank.check.figure', params: { date: 'date(2026-12-24)' } },
    ]);
  });
});

describe('checkedSaid and nextCheckSaid (#174)', () => {
  it('says today by the time alone, and another day with its date', () => {
    expect(checkedSaid(null, F, NOW)).toBeNull();
    expect(nextCheckSaid('2026-12-25T21:15:00', F, NOW)).toEqual({
      key: 'bank.next.today',
      params: { time: 'time(2026-12-25T21:15:00)' },
    });
    expect(nextCheckSaid('2026-12-26T02:15:00', F, NOW)?.key).toBe('bank.next.on');
  });

  it('says nothing when the schedule will not try, or an older server sent no time', () => {
    expect(nextCheckSaid(null, F, NOW)).toBeNull();
    expect(nextCheckSaid(undefined, F, NOW)).toBeNull();
  });

  it('reads a day in the reader’s own zone', () => {
    expect(localDay(new Date('2026-01-05T23:59:00'))).toBe('2026-01-05');
  });
});
