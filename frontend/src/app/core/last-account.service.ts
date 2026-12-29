import { Injectable, inject, signal } from '@angular/core';
import { AuthService, LAST_ACCOUNT_PREFIX } from './auth.service';

/** The kinds of action that remember their own account (docs/features/money-flow.md). */
export type AccountAction =
  'envelope-entry' | 'bill-payment' | 'transaction' | 'card-payment' | 'goal-contribution';

/** What was chosen last: an account id, or `''` for "not from an account". */
export type RememberedAccount = string;

/**
 * The account each person used last for each kind of action, so the common case stays one tap.
 *
 * **Per person, on this device.** Kept in this browser under the signed-in user's id, never on the
 * server: one member's habit is not another member's default, and a preference has no business
 * becoming household state that every member can read. It holds an account id and nothing else,
 * and is forgotten when the session ends (`forgetDeviceAnswers` in `auth.service.ts`).
 *
 * A remembered account is only a suggestion. Callers offer it when it is still one the person can
 * choose, and the server checks whatever is sent.
 */
@Injectable({ providedIn: 'root' })
export class LastAccountService {
  private readonly auth = inject(AuthService);
  /** Bumped on every write, so a `computed` that read a choice reads it again. */
  private readonly writes = signal(0);

  /** The last choice for this action, or `null` when this person has never made one here. */
  get(action: AccountAction): RememberedAccount | null {
    this.writes();
    const key = this.key(action);
    if (key === null) {
      return null;
    }
    try {
      return localStorage.getItem(key);
    } catch {
      // A private window or blocked site data. Forgetting a preference breaks nothing.
      return null;
    }
  }

  /** @param accountId the account used, or `''` for "not from an account" */
  remember(action: AccountAction, accountId: RememberedAccount): void {
    const key = this.key(action);
    if (key === null) {
      return;
    }
    try {
      localStorage.setItem(key, accountId);
    } catch {
      // Ignored on purpose, as above.
    }
    this.writes.update((count) => count + 1);
  }

  /**
   * The remembered account if it is still among `choices`, else `''`.
   *
   * An archived or deleted account, or one in another currency, quietly falls back to "not from an
   * account" rather than pre-selecting something the person cannot use.
   */
  pick(action: AccountAction, choices: readonly { id: string }[]): RememberedAccount {
    const remembered = this.get(action);
    return remembered && choices.some((choice) => choice.id === remembered) ? remembered : '';
  }

  private key(action: AccountAction): string | null {
    const userId = this.auth.user()?.id;
    return userId ? `${LAST_ACCOUNT_PREFIX}.${userId}.${action}` : null;
  }
}
