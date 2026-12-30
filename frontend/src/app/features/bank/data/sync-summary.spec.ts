import { describe, expect, it } from 'vitest';
import type { Account, AccountBank } from '../../accounts/data/account.models';
import { SyncFormatters, syncSummary } from './sync-summary';

/** Local times throughout (no `Z`), so each runs the same in any zone. */
const NOW = new Date('2026-12-29T09:00:00');
const F: SyncFormatters = {
  date: (iso) => `date(${iso})`,
  time: (iso) => `time(${iso})`,
  yourBank: 'Your bank',
  list: (names) => names.join(', '),
};

function account(id: string, bank?: Partial<AccountBank>, archived = false): Account {
  return {
    id,
    name: id,
    type: 'CHECKING',
    currency: 'USD',
    archived,
    ...(bank ? { bank: { openQuestions: 0, ...bank } } : {}),
  } as unknown as Account;
}

describe('syncSummary (Transactions, last sync line)', () => {
  it('says nothing when no open account is linked', () => {
    expect(syncSummary([account('a')], F, NOW)).toBeNull();
    expect(
      syncSummary([account('a', { lastSyncedAt: '2026-12-29T04:01:00' }, true)], F, NOW),
    ).toBeNull();
  });

  it('names the newest check today and each bank once', () => {
    const said = syncSummary(
      [
        account('card', { bankName: 'CITI', lastSyncedAt: '2026-12-29T04:01:00' }),
        account('check', { bankName: 'Riverbank', lastSyncedAt: '2026-12-29T03:55:00' }),
        account('save', { bankName: 'Riverbank', lastSyncedAt: '2026-12-29T03:55:00' }),
        account('hand'),
      ],
      F,
      NOW,
    );

    expect(said).toEqual({
      stale: false,
      line: {
        key: 'transactions.sync.today',
        params: { time: 'time(2026-12-29T04:01:00)', banks: 'CITI, Riverbank' },
      },
    });
  });

  it('names the day of a check before today, and "Your bank" for an unnamed one', () => {
    const said = syncSummary([account('a', { lastSyncedAt: '2026-12-28T22:00:00' })], F, NOW);

    expect(said?.line).toEqual({
      key: 'transactions.sync.on',
      params: {
        date: 'date(2026-12-28T22:00:00)',
        time: 'time(2026-12-28T22:00:00)',
        banks: 'Your bank',
      },
    });
  });

  it('says not synced yet before the first check', () => {
    expect(syncSummary([account('a', { bankName: 'CITI' })], F, NOW)?.line).toEqual({
      key: 'transactions.sync.never',
      params: { banks: 'CITI' },
    });
  });

  it('is stale when a bank cannot be reached, naming it and its last good check', () => {
    const said = syncSummary(
      [
        account('card', { bankName: 'CITI', lastSyncedAt: '2026-12-29T04:01:00' }),
        account('check', {
          bankName: 'Riverbank',
          lastSyncedAt: '2026-12-27T04:00:00',
          checkFailing: true,
        }),
      ],
      F,
      NOW,
    );

    expect(said).toEqual({
      stale: true,
      line: {
        key: 'transactions.sync.failing',
        params: { banks: 'Riverbank', date: 'date(2026-12-27T04:00:00)' },
      },
    });
  });

  it('says a failing bank was never reached', () => {
    expect(
      syncSummary([account('a', { bankName: 'CITI', checkFailing: true })], F, NOW)?.line.key,
    ).toBe('transactions.sync.failingNever');
  });

  it('is stale when a bank has gone quiet, with the oldest date', () => {
    const said = syncSummary(
      [
        account('card', {
          bankName: 'CITI',
          lastSyncedAt: '2026-12-29T04:01:00',
          quietSince: '2026-12-26T10:00:00',
        }),
        account('check', {
          bankName: 'Riverbank',
          lastSyncedAt: '2026-12-29T04:01:00',
          quietSince: '2026-12-25T10:00:00',
        }),
      ],
      F,
      NOW,
    );

    expect(said).toEqual({
      stale: true,
      line: {
        key: 'transactions.sync.quietMany',
        params: { banks: 'CITI, Riverbank', date: 'date(2026-12-25T10:00:00)' },
      },
    });
  });

  it('puts a failing bank ahead of a quiet one', () => {
    const said = syncSummary(
      [
        account('card', { bankName: 'CITI', quietSince: '2026-12-26T10:00:00' }),
        account('check', { bankName: 'Riverbank', checkFailing: true }),
      ],
      F,
      NOW,
    );

    expect(said?.line.key).toBe('transactions.sync.failingNever');
  });
});
