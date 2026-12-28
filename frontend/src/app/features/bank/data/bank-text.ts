import { MessageKey } from '../../../core/i18n/messages';
import { BankConnection, LinkFlag } from './bank.models';

export const FLAG_KEY: Readonly<Record<LinkFlag, MessageKey>> = {
  MISSING: 'bank.flag.MISSING',
  CURRENCY_MISMATCH: 'bank.flag.CURRENCY_MISMATCH',
  TOO_MANY_ROWS: 'bank.flag.TOO_MANY_ROWS',
};

/** The status chip: working, paused, or not reaching the bank. */
export type StatusChip = 'working' | 'paused' | 'failing';

export const CHIP_KEY: Readonly<Record<StatusChip, MessageKey>> = {
  working: 'bank.chip.working',
  paused: 'bank.chip.paused',
  failing: 'bank.chip.failing',
};

export function statusChip(connection: Pick<BankConnection, 'status'>): StatusChip {
  switch (connection.status) {
    case 'OK':
      return 'working';
    case 'SUSPENDED':
      return 'paused';
    default:
      return 'failing';
  }
}

/** The sentence under the status tag, or `null` when there is nothing to explain. */
export function statusDetail(connection: BankConnection): MessageKey | null {
  switch (connection.status) {
    case 'OK':
      return null;
    case 'SUSPENDED':
      return connection.suspendReason === 'RESTORED'
        ? 'bank.detail.RESTORED'
        : 'bank.detail.OWNER_LOST_ROLE';
    default:
      return `bank.detail.${connection.status}`;
  }
}

const LAST_FAILURE_REASONS: ReadonlySet<string> = new Set([
  'REFUSED',
  'PAYMENT_REQUIRED',
  'REDIRECTED',
  'PROVIDER_ERROR',
  'UNREADABLE',
  'UNREACHABLE',
  'RATE_LIMITED',
]);

/**
 * Why the last call to SimpleFIN failed, in words (rule 33a), or `null` when it did not. A reason
 * this client does not know (a newer server) still says that it failed.
 */
export function lastFailureText(
  connection: BankConnection,
): { key: MessageKey; status: number } | null {
  const failure = connection.lastFailure;
  if (!failure) {
    return null;
  }
  const key: MessageKey = LAST_FAILURE_REASONS.has(failure.reason)
    ? (`bank.lastFailure.${failure.reason}` as MessageKey)
    : 'bank.lastFailure.unknown';
  return { key, status: failure.httpStatus ?? 0 };
}

/**
 * Why Sync now cannot run, or `null` when it can. The server's own answer comes first, so the
 * button is held before anything is refused; `when` is the time to name in a `rate-limited` one.
 */
export function syncBlockedBy(connection: BankConnection): MessageKey | null {
  switch (connection.syncNowBlockedReason) {
    case 'connections-not-configured':
      return 'bank.syncBlocked.key';
    case 'bank-connections-off':
      return 'bank.syncBlocked.off';
    case 'connection-suspended':
      return 'bank.syncBlocked.suspended';
    case 'sync-in-progress':
      return 'bank.syncBlocked.inProgress';
    case 'rate-limited':
      return connection.syncNowAllowedAt ? 'bank.syncBlocked.until' : 'bank.syncBlocked.limited';
  }
  switch (connection.status) {
    case 'SUSPENDED':
      return 'bank.syncBlocked.suspended';
    case 'KEY_UNAVAILABLE':
      return 'bank.syncBlocked.key';
    case 'NEEDS_RECONNECT':
      return 'bank.syncBlocked.reconnect';
    case 'RATE_LIMITED':
      return 'bank.syncBlocked.limited';
    default:
      return connection.links.length === 0 &&
        (connection.investments ?? []).length === 0 &&
        (connection.loans ?? []).length === 0
        ? 'bank.syncBlocked.noLinks'
        : null;
  }
}
