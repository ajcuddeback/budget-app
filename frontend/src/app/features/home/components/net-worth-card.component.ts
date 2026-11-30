import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { NetWorth } from '../../assets/data/asset.models';

/**
 * Net worth, restated from `GET /api/net-worth`: the figure and its three parts, nothing added up
 * here. The page shows this card only once the household has an asset.
 */
@Component({
  selector: 'app-net-worth-card',
  imports: [MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="headline">
      <span class="headline-amount">{{ worth().netWorth | money: worth().currency }}</span>
    </p>
    <p class="card-note">{{ 'home.netWorth.parts' | t: parts() }}</p>
  `,
  styles: `
    .headline {
      margin: 0 0 var(--space-3);
    }

    .headline-amount {
      font-size: 1.5rem;
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }
  `,
})
export class NetWorthCardComponent {
  private readonly i18n = inject(I18nService);

  readonly worth = input.required<NetWorth>();

  protected readonly parts = computed(() => {
    const { assets, accounts, debts, currency } = this.worth();
    return {
      assets: this.i18n.formatMoney(assets, currency),
      accounts: this.i18n.formatMoney(accounts, currency),
      debts: this.i18n.formatMoney(debts, currency),
    };
  });
}
