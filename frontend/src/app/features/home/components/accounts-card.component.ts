import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Page } from '../../../core/auth.models';
import { Account } from '../../accounts/data/account.models';
import { NetWorth } from '../../assets/data/asset.models';

const MOST = 6;

/**
 * Up to six open accounts and their balances, in the endpoint's order, each saying where its
 * figures come from: the bank, as of its last check, or by hand. Under them, net worth once the
 * household records an asset (`dashboard.md`, *Accounts*).
 *
 * **No total and no subtotal** of the accounts: whether a household total means anything is an
 * open question (`accounts.md`). A balance in another currency names its code (ADR-0022).
 */
@Component({
  selector: 'app-accounts-card',
  imports: [MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (shown().length === 0) {
      <p class="card-note">{{ 'home.accounts.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (account of shown(); track account.id) {
          <li class="row">
            <span class="row-main">
              <span class="row-title">
                <span dir="auto">{{ account.name }}</span>
                @if (account.lastFour; as digits) {
                  <span class="digits">•{{ digits }}</span>
                }
              </span>
              <span class="chip" [class.bank]="account.bank" [class.hand]="!account.bank">
                {{ source(account) }}
              </span>
            </span>
            <span class="amount">
              {{ account.balance | money: account.currency }}
              @if (account.currency !== currency()) {
                {{ account.currency }}
              }
            </span>
          </li>
        }
      </ul>
    }
    @if (worth(); as worth) {
      <a class="net-worth" routerLink="/net-worth">
        <span>{{ 'home.netWorth.heading' | t }}</span>
        <span class="amount">{{ worth.netWorth | money: worth.currency }}</span>
      </a>
    }
  `,
  styles: `
    .row {
      padding-block: var(--space-3);
    }
    .row {
      flex-wrap: nowrap;
      align-items: center;
    }
    .row-main {
      flex: 1 1 auto;
      min-inline-size: 0;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--space-1);
    }
    .digits {
      font-weight: var(--weight-regular);
      color: var(--ink-3);
      margin-inline-start: var(--space-2);
    }
    .chip {
      padding-inline: var(--chip-pad-x);
      border-radius: var(--radius-pill);
      font-size: var(--text-small);
    }
    .chip.bank {
      background: var(--bank-soft);
      color: var(--bank);
    }
    .chip.hand {
      background: var(--by-hand-soft);
      color: var(--by-hand);
    }
    .amount {
      font-variant-numeric: var(--numeric);
      font-weight: var(--weight-medium);
    }
    .net-worth {
      display: flex;
      justify-content: space-between;
      gap: var(--space-3);
      padding-block-start: var(--space-3);
      border-block-start: 1px solid var(--line);
      color: inherit;
      text-decoration: none;
    }
    .net-worth:hover span:first-child {
      text-decoration: underline;
    }
  `,
})
export class AccountsCardComponent {
  private readonly i18n = inject(I18nService);

  readonly page = input.required<Page<Account>>();
  /** The household currency: a balance in any other names its code. */
  readonly currency = input('');
  /** Shown only once the household records an asset. */
  readonly worth = input<NetWorth | null>(null);

  private readonly open = computed(() => this.page().content.filter((a) => !a.archived));
  readonly count = computed(() => this.open().length);
  protected readonly shown = computed(() => this.open().slice(0, MOST));

  /** "Bank · 6:00 AM" from the last check, or "By hand". */
  protected source(account: Account): string {
    if (!account.bank) {
      return this.i18n.t('home.accounts.byHand');
    }
    const at = account.bank.lastSyncedAt;
    return at
      ? this.i18n.t('home.accounts.bankAt', { time: this.i18n.formatTime(at) })
      : this.i18n.t('home.accounts.bank');
  }
}
