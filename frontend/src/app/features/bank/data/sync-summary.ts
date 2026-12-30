import type { Account } from '../../accounts/data/account.models';
import { CheckFormatters, CheckSaid, localDay } from './bank-check';

/**
 * The one quiet line at the top of Transactions (transactions.md, *Last sync line*, 0.9.1): when
 * Nightjar Budget last reached the banks, and which banks those are. It reads only what each linked
 * account's `bank` already says (rules 33b and 33f), so it can never disagree with the account's
 * own lines: `checkFailing` is `BankCheck`'s verdict and `quietSince` is `BankCheck.quietSince`.
 *
 * The first that applies: a bank Nightjar Budget cannot reach (failing), a bank that has gone
 * quiet, else the newest successful check. `null` when no open account is linked.
 */
export interface SyncSummary {
  readonly line: CheckSaid;
  /** A bank is behind: the line is drawn in the warning tone with a way to Bank connections. */
  readonly stale: boolean;
}

/** What a page hands in, so this holds no locale. */
export interface SyncFormatters extends CheckFormatters {
  /** "Your bank", for a link the bank gave no name. */
  readonly yourBank: string;
  /** Joins bank names: "CITI, Riverbank". */
  list(names: readonly string[]): string;
}

export function syncSummary(
  accounts: readonly Account[],
  f: SyncFormatters,
  now: Date,
): SyncSummary | null {
  const linked = accounts.filter((account) => !account.archived && !!account.bank);
  if (linked.length === 0) {
    return null;
  }
  const failing = linked.filter((account) => account.bank?.checkFailing === true);
  if (failing.length > 0) {
    const banks = f.list(namesOf(failing, f.yourBank));
    const since = oldest(failing.map((account) => account.bank?.lastSyncedAt));
    return {
      stale: true,
      line:
        since === null
          ? { key: 'transactions.sync.failingNever', params: { banks } }
          : { key: 'transactions.sync.failing', params: { banks, date: f.date(since) } },
    };
  }
  const quiet = linked.filter((account) => !!account.bank?.quietSince);
  if (quiet.length > 0) {
    const names = namesOf(quiet, f.yourBank);
    const since = oldest(quiet.map((account) => account.bank?.quietSince)) as string;
    return {
      stale: true,
      line: {
        key: names.length === 1 ? 'transactions.sync.quiet' : 'transactions.sync.quietMany',
        params: { banks: f.list(names), date: f.date(since) },
      },
    };
  }
  const banks = f.list(namesOf(linked, f.yourBank));
  const newest = newestOf(linked.map((account) => account.bank?.lastSyncedAt));
  if (newest === null) {
    return { stale: false, line: { key: 'transactions.sync.never', params: { banks } } };
  }
  return {
    stale: false,
    line:
      localDay(new Date(newest)) === localDay(now)
        ? { key: 'transactions.sync.today', params: { time: f.time(newest), banks } }
        : {
            key: 'transactions.sync.on',
            params: { date: f.date(newest), time: f.time(newest), banks },
          },
  };
}

/** Each bank once, in the order its accounts come; "Your bank" once for those with no name. */
function namesOf(accounts: readonly Account[], yourBank: string): readonly string[] {
  const names: string[] = [];
  for (const account of accounts) {
    const raw = account.bank?.bankName?.trim();
    const name = raw ? raw : yourBank;
    if (!names.includes(name)) {
      names.push(name);
    }
  }
  return names;
}

function oldest(instants: readonly (string | null | undefined)[]): string | null {
  const known = instants.filter((at): at is string => !!at);
  return known.length === 0
    ? null
    : known.reduce((a, b) => (Date.parse(b) < Date.parse(a) ? b : a));
}

function newestOf(instants: readonly (string | null | undefined)[]): string | null {
  const known = instants.filter((at): at is string => !!at);
  return known.length === 0
    ? null
    : known.reduce((a, b) => (Date.parse(b) > Date.parse(a) ? b : a));
}
