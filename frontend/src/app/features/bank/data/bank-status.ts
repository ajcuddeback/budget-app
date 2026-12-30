import type { AccountBank } from '../../accounts/data/account.models';
import { CheckSaid } from './bank-check';
import type { BankLink } from './bank.models';

/**
 * The one status line under a linked account's bank figures (rule 33g, #184). The first that
 * applies: the bank has gone quiet; new rows; rows left out by sync-from; pending charges with
 * nothing new; else nothing. The phone says the same lines in the same order.
 *
 * Every field it reads is absent from a server a release behind, and then it is `none`.
 */
export type BankStatus =
  | { readonly kind: 'quiet'; readonly lines: readonly CheckSaid[] }
  | {
      readonly kind: 'new';
      readonly line: CheckSaid;
      /** Where the bank filed rows that sit below ones already there; `null` when none does. */
      readonly buried: CheckSaid | null;
    }
  | { readonly kind: 'leftOut'; readonly line: CheckSaid }
  | { readonly kind: 'pending'; readonly line: CheckSaid }
  | { readonly kind: 'none' };

/** What a page hands in, so this holds no locale. */
export interface StatusFormatters {
  /** A calendar date (`YYYY-MM-DD`) or an instant (shown in the reader's own zone). */
  date(iso: string): string;
  /** "Your bank", in the reader's language, for a link the bank gave no name. */
  yourBank: string;
}

/** "Northbank hasn't sent anything new since Dec 25." and what to do about it (rule 33f). */
export function quietLines(
  bankName: string | null | undefined,
  quietSince: string,
  f: StatusFormatters,
): readonly CheckSaid[] {
  const bank = bankName && bankName.trim() !== '' ? bankName : f.yourBank;
  return [
    { key: 'bank.status.quiet', params: { bank, date: f.date(quietSince) } },
    { key: 'bank.status.quietSignIn' },
  ];
}

export function bankStatus(bank: AccountBank, f: StatusFormatters): BankStatus {
  if (bank.quietSince) {
    return { kind: 'quiet', lines: quietLines(bank.bankName, bank.quietSince, f) };
  }
  const fresh = bank.newRows;
  if (fresh && fresh.count > 0) {
    return {
      kind: 'new',
      line:
        fresh.count === 1
          ? { key: 'bank.status.newOne' }
          : { key: 'bank.status.newMany', params: { count: fresh.count } },
      buried: !fresh.buried
        ? null
        : fresh.earliest === fresh.latest
          ? { key: 'bank.status.buriedOne', params: { date: f.date(fresh.earliest) } }
          : {
              key: 'bank.status.buriedRange',
              params: { from: f.date(fresh.earliest), to: f.date(fresh.latest) },
            },
    };
  }
  const leftOut = bank.leftOutRows ?? 0;
  if (leftOut > 0 && bank.syncFrom) {
    const date = f.date(bank.syncFrom);
    return {
      kind: 'leftOut',
      line:
        leftOut === 1
          ? { key: 'bank.status.leftOutOne', params: { date } }
          : { key: 'bank.status.leftOutMany', params: { count: leftOut, date } },
    };
  }
  const pending = bank.pendingCount ?? 0;
  if (pending > 0) {
    return {
      kind: 'pending',
      line:
        pending === 1
          ? { key: 'bank.status.pendingOne' }
          : { key: 'bank.status.pendingMany', params: { count: pending } },
    };
  }
  return { kind: 'none' };
}

/**
 * A linked account's line on Banks (rule 33f, #184): the stale-bank notice when the bank has gone
 * quiet, else its pending charges, else nothing. Rows, the New count and Sync from are the
 * account's own business, on Accounts and the card page.
 */
export function linkStatusLines(
  link: Pick<BankLink, 'bankName' | 'quietSince' | 'pendingRows'>,
  f: StatusFormatters,
): readonly CheckSaid[] {
  if (link.quietSince) {
    return quietLines(link.bankName, link.quietSince, f);
  }
  const pending = link.pendingRows ?? 0;
  if (pending > 0) {
    return [
      pending === 1
        ? { key: 'bank.status.pendingOne' }
        : { key: 'bank.status.pendingMany', params: { count: pending } },
    ];
  }
  return [];
}
