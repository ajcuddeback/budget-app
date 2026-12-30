import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Page } from '../../../core/auth.models';
import { amountFraction, isAmount, sameAmount } from '../../../core/money';
import { Account } from '../../accounts/data/account.models';
import { accountIcon } from '../../accounts/data/accounts-overview';
import { NetWorth } from '../../assets/data/asset.models';
import { NetWorthHistory } from '../../assets/data/net-worth-history.models';
import { isNegative } from '../../bills/data/bills.models';
import { SparklineComponent } from './sparkline.component';

const MOST = 6;

/** A card's limit bar: what is owed as a share of the limit, and whether it is past it. */
interface Limit {
  readonly limit: string;
  readonly percent: number;
  readonly over: boolean;
}

/**
 * Up to six open accounts and their balances, in the endpoint's order, each saying where its
 * figures come from: the bank, as of its last check, or by hand. A card with a limit has a bar of
 * what is owed against it. Under them, net worth once the household records an asset, with its
 * line over time when the history endpoint answers (`dashboard.md`, *Accounts*).
 *
 * **No total and no subtotal** of the accounts: whether a household total means anything is an
 * open question (`accounts.md`). A balance in another currency names its code (ADR-0022).
 */
@Component({
  selector: 'app-accounts-card',
  imports: [
    AvatarComponent,
    ChipComponent,
    IconComponent,
    MoneyPipe,
    RouterLink,
    SparklineComponent,
    TranslatePipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (shown().length === 0) {
      <p class="card-note">{{ 'home.accounts.empty' | t }}</p>
    } @else {
      <ul class="rows">
        @for (account of shown(); track account.id) {
          <li class="row">
            <app-avatar size="sm" [icon]="iconOf(account.type)" [name]="account.name" />
            <span class="row-main">
              <span class="row-head">
                <span class="row-title">
                  <span dir="auto">{{ account.name }}</span>
                  @if (account.lastFour; as digits) {
                    <span class="digits">•{{ digits }}</span>
                  }
                </span>
                <span class="amount">
                  {{ account.balance | money: account.currency }}
                  @if (account.currency !== currency()) {
                    <small>{{ account.currency }}</small>
                  }
                </span>
              </span>
              <app-chip
                [tone]="account.bank ? 'bank' : 'by-hand'"
                [icon]="account.bank ? 'link' : 'pencil'"
              >
                {{ source(account) }}
              </app-chip>
              @if (limitOf(account); as limit) {
                <span class="limit">
                  <span class="track" aria-hidden="true">
                    <span
                      class="fill"
                      [class.over]="limit.over"
                      [style.inline-size.%]="limit.percent"
                    ></span>
                  </span>
                  @if (limit.over) {
                    <span class="limit-text is-over">
                      <app-icon name="alert" />
                      {{
                        'home.accounts.overLimit'
                          | t: { limit: limit.limit | money: account.currency }
                      }}
                    </span>
                  } @else {
                    <span class="limit-text">{{
                      'home.accounts.limit' | t: { limit: limit.limit | money: account.currency }
                    }}</span>
                  }
                </span>
              }
            </span>
          </li>
        }
      </ul>
    }
    @if (worth(); as worth) {
      <a class="net-worth" routerLink="/net-worth">
        <span class="nw-figure">
          <span class="nw-label">{{ 'home.netWorth.heading' | t }}</span>
          <span class="nw-amount">{{ worth.netWorth | money: worth.currency }}</span>
        </span>
        @if (trend(); as line) {
          <span class="nw-line">
            <app-sparkline [amounts]="line.amounts" [label]="line.label" />
            <span class="axis" aria-hidden="true">
              <span>{{ line.start }}</span>
              <span>{{ 'home.netWorth.today' | t }}</span>
            </span>
          </span>
        }
      </a>
    }
  `,
  styles: `
    .row {
      flex-wrap: nowrap;
      align-items: flex-start;
      gap: var(--space-3);
      padding-block: var(--space-3);
    }
    .row-main {
      flex: 1 1 auto;
      min-inline-size: 0;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--space-1);
    }
    .row-head {
      display: flex;
      align-self: stretch;
      align-items: baseline;
      justify-content: space-between;
      gap: 0 var(--space-3);
    }
    .digits {
      font-weight: var(--weight-regular);
      color: var(--ink-3);
      margin-inline-start: var(--space-2);
    }
    .row-title {
      min-inline-size: 0;
    }
    .amount {
      flex: none;
      font-variant-numeric: var(--numeric);
      font-weight: var(--weight-bold);
      white-space: nowrap;
    }
    .amount small {
      font-size: var(--text-small);
      font-weight: var(--weight-regular);
      color: var(--ink-2);
    }
    .limit {
      display: flex;
      flex-direction: column;
      align-self: stretch;
      gap: var(--space-1);
    }
    .track {
      display: block;
      block-size: var(--space-2);
      border-radius: var(--radius-pill);
      background: var(--bar-track);
      overflow: hidden;
    }
    .fill {
      display: block;
      block-size: 100%;
      min-inline-size: 2px;
      background: var(--chart-2);
    }
    .fill.over {
      background: var(--negative);
    }
    .limit-text {
      font-size: var(--text-small);
      font-variant-numeric: var(--numeric);
      color: var(--ink-2);
    }
    .limit-text.is-over {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--negative);
      font-weight: var(--weight-bold);
    }
    .net-worth {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      justify-content: space-between;
      gap: var(--space-3) var(--space-5);
      padding-block-start: var(--space-4);
      border-block-start: 1px solid var(--line);
      color: inherit;
      text-decoration: none;
    }
    .net-worth:hover .nw-label {
      text-decoration: underline;
    }
    .nw-figure {
      display: flex;
      flex-direction: column;
    }
    .nw-label {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .nw-amount {
      font-size: var(--text-title);
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
    }
    .nw-line {
      flex: 1 1 8rem;
      --spark-h: var(--space-10);
    }
    .axis {
      display: flex;
      justify-content: space-between;
      font-size: var(--text-micro);
      color: var(--ink-3);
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
  /** Net worth over time; null when the endpoint is missing or failed, and the line is left out. */
  readonly history = input<NetWorthHistory | null>(null);

  private readonly open = computed(() => this.page().content.filter((a) => !a.archived));
  readonly count = computed(() => this.open().length);
  protected readonly shown = computed(() => this.open().slice(0, MOST));
  protected readonly iconOf = accountIcon;

  /** The history's own points, oldest first, in the base currency it reports. */
  protected readonly trend = computed(() => {
    const history = this.history();
    const points = history?.points ?? [];
    if (!history || points.length < 2) {
      return null;
    }
    const first = points[0];
    const last = points[points.length - 1];
    return {
      amounts: points.map((point) => point.netWorth),
      start: this.i18n.formatMonthShort(first.day.slice(0, 7)),
      label: this.i18n.t('home.netWorth.chart', {
        from: this.i18n.formatMoney(first.netWorth, history.currency),
        day: this.i18n.formatDate(first.day),
        to: this.i18n.formatMoney(last.netWorth, history.currency),
      }),
    };
  });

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

  /**
   * A card with a limit: what it owes (its balance below zero) as a share of the limit, a ratio
   * through `amountFraction`. A card in credit owes nothing and draws an empty bar.
   */
  protected limitOf(account: Account): Limit | null {
    const limit = account.creditLimit;
    if (!limit || !isAmount(limit) || sameAmount(limit, '0') || isNegative(limit)) {
      return null;
    }
    const owed = isNegative(account.balance) ? account.balance.replace(/^\s*-/, '') : '0';
    const share = amountFraction(owed, limit) ?? 0;
    return {
      limit,
      percent: Math.round(Math.min(1, Math.max(0, share)) * 1000) / 10,
      over: share > 1,
    };
  }
}
