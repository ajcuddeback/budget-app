import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { MessageKey, MessageParams } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import type { NetWorth } from '../../assets/data/asset.models';
import { CurrencyCard } from '../data/accounts-overview';

/**
 * The base currency's accounts as one figure — the server's `accounts` from `GET /api/net-worth`,
 * never a sum made here — and the accounts in other currencies only named, since adding them would
 * need a rate (ADR-0022).
 */
@Component({
  selector: 'app-currency-card',
  imports: [RouterLink, TranslatePipe, MoneyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card currency-card" aria-labelledby="currency-card-heading">
      <h2 class="card-title" id="currency-card-heading">
        {{ 'accounts.currencyCard.heading' | t: { currency: worth().currency } }}
      </h2>
      <p class="figure">{{ worth().accounts | money: worth().currency }}</p>
      <p class="small">{{ across().key | t: across().params }}</p>
      @if (apart(); as said) {
        <p class="small">{{ said.key | t: said.params }}</p>
      }
      <a class="net-worth link" routerLink="/net-worth">
        <span class="small">{{ 'accounts.currencyCard.netWorth' | t }}</span>
        <span class="amount">{{ worth().netWorth | money: worth().currency }}</span>
      </a>
    </section>
  `,
  styles: `
    .figure {
      margin: var(--space-2) 0 var(--space-1);
      font-family: var(--font-display);
      font-size: var(--text-title);
      font-weight: var(--weight-display);
      line-height: var(--leading-tight);
    }
    .small {
      margin: 0;
      color: var(--ink-2);
    }
    .net-worth {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--space-3);
      margin-block-start: var(--space-4);
      padding-block-start: var(--space-3);
      border-block-start: 1px solid var(--line);
      text-decoration: none;
    }
    .amount {
      font-variant-numeric: var(--numeric);
      font-weight: var(--weight-bold);
    }
  `,
})
export class CurrencyCardComponent {
  readonly worth = input.required<NetWorth>();
  readonly card = input.required<CurrencyCard>();

  protected readonly across = computed<{ key: MessageKey; params?: MessageParams }>(() => {
    const count = this.card().count;
    return count === 1
      ? { key: 'accounts.currencyCard.acrossOne' }
      : { key: 'accounts.currencyCard.across', params: { count } };
  });

  protected readonly apart = computed<{ key: MessageKey; params: MessageParams } | null>(() => {
    const names = this.card().apart;
    if (names.length === 0) {
      return null;
    }
    const params: MessageParams = names.length === 1 ? { name: names[0] } : { count: names.length };
    return {
      key:
        names.length === 1 ? 'accounts.currencyCard.apartOne' : 'accounts.currencyCard.apartMany',
      params,
    };
  });
}
