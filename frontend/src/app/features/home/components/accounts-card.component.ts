import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CurrencyNamePipe, MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Page } from '../../../core/auth.models';
import { Account } from '../../accounts/data/account.models';
import { groupByCurrency } from '../../accounts/data/account-grouping';

const MOST = 6;

/**
 * Up to six open accounts and their balances, in the endpoint's order.
 *
 * **No total and no subtotal.** Whether a household total means anything is an open question
 * (`accounts.md`), and Home must not answer it by accident. Grouped by currency only when the rows
 * shown are in more than one, so no two currencies ever sit in one list unlabelled (ADR-0022).
 */
@Component({
  selector: 'app-accounts-card',
  imports: [CurrencyNamePipe, MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (groups().length === 0) {
      <p class="card-note">{{ 'home.accounts.empty' | t }}</p>
    } @else {
      @for (group of groups(); track group.currency) {
        @if (grouped()) {
          <h3 class="group-title">{{ group.currency | currencyName }} ({{ group.currency }})</h3>
        }
        <ul class="rows">
          @for (account of group.accounts; track account.id) {
            <li class="row">
              <span class="row-title">
                <span dir="auto">{{ account.name }}</span>
                @if (account.lastFour; as digits) {
                  <span class="digits">•{{ digits }}</span>
                }
              </span>
              <span class="amount">{{ account.balance | money: account.currency }}</span>
            </li>
          }
        </ul>
      }
      <p class="more">
        <a class="link" routerLink="/accounts">{{ 'home.accounts.all' | t: { count: count() } }}</a>
      </p>
    }
  `,
  styles: `
    .row {
      padding-block: var(--space-3);
    }

    .digits {
      font-weight: 400;
      color: var(--color-muted);
      margin-inline-start: var(--space-2);
    }

    .amount {
      font-variant-numeric: tabular-nums;
    }

    .group-title {
      font-size: 1rem;
      margin: var(--space-3) 0 0;
      color: var(--color-muted);
    }

    .more {
      margin: var(--space-3) 0 0;
    }
  `,
})
export class AccountsCardComponent {
  readonly page = input.required<Page<Account>>();

  private readonly open = computed(() => this.page().content.filter((a) => !a.archived));
  protected readonly count = computed(() => this.open().length);
  protected readonly groups = computed(() => groupByCurrency(this.open().slice(0, MOST)));
  protected readonly grouped = computed(() => this.groups().length > 1);
}
