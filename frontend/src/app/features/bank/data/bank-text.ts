import { MessageKey } from '../../../core/i18n/messages';
import { BankConnection, ConnectionStatus, LinkFlag } from './bank.models';

export const STATUS_KEY: Readonly<Record<ConnectionStatus, MessageKey>> = {
  OK: 'bank.state.OK',
  PARTIAL: 'bank.state.PARTIAL',
  SUSPENDED: 'bank.state.SUSPENDED',
  KEY_UNAVAILABLE: 'bank.state.KEY_UNAVAILABLE',
  NEEDS_RECONNECT: 'bank.state.NEEDS_RECONNECT',
  PROVIDER_DOWN: 'bank.state.PROVIDER_DOWN',
  RATE_LIMITED: 'bank.state.RATE_LIMITED',
};

export const FLAG_KEY: Readonly<Record<LinkFlag, MessageKey>> = {
  MISSING: 'bank.flag.MISSING',
  CURRENCY_MISMATCH: 'bank.flag.CURRENCY_MISMATCH',
  TOO_MANY_ROWS: 'bank.flag.TOO_MANY_ROWS',
};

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

/** Why Sync now cannot run, or `null` when it can. */
export function syncBlockedBy(connection: BankConnection): MessageKey | null {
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
      return connection.links.length === 0 ? 'bank.syncBlocked.noLinks' : null;
  }
}
