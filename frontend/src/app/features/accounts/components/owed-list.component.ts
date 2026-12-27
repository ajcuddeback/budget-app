import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import type { Debt } from '../../debt/data/debt.models';
import { OwedRow } from '../data/accounts-overview';

/**
 * *What you owe* (accounts.md, *Redesign (A)*): each open debt, what it costs a month, and where
 * its balance comes from. An estimated balance always says **Estimate** where it is shown: the page
 * must never read as the lender's figure when it is ours (the safety-disclosure rule).
 */
@Component({
  selector: 'app-owed-list',
  imports: [RouterLink, TranslatePipe, MoneyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="rows">
      @for (row of rows(); track row.debt.id) {
        <li class="row">
          <div class="row-main">
            <a class="row-title link" [routerLink]="['/debt-plan', row.debt.id]">{{
              row.debt.name
            }}</a>
            @if (meta(row.debt); as line) {
              <span class="row-sub">{{ line }}</span>
            }
          </div>
          <div class="row-figure">
            <span class="amount">{{ row.debt.balance | money: row.debt.currency }}</span>
            <span class="chips">
              @if (row.fromBank) {
                <span class="chip chip-bank">{{ 'accounts.owed.bank' | t }}</span>
              } @else {
                <span class="chip chip-hand">{{
                  'accounts.owed.byHandOn' | t: { date: shortDate(row.debt.balanceAsOf) }
                }}</span>
              }
              @if (row.estimate) {
                <span class="chip chip-warning">{{ 'accounts.owed.estimate' | t }}</span>
              }
            </span>
          </div>
        </li>
      }
    </ul>
  `,
  styleUrl: './account-list.component.css',
  styles: `
    .chips {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-1);
    }
    .chip-warning {
      background: var(--warning-soft);
      color: var(--warning);
    }
  `,
})
export class OwedListComponent {
  private readonly i18n = inject(I18nService);

  readonly rows = input.required<readonly OwedRow[]>();

  /** "August 20" this year; with the year when the balance is older, so it never reads as new. */
  protected shortDate(day: string): string {
    const [year, month, date] = day.split('-').map(Number);
    return year === new Date().getFullYear()
      ? this.i18n.formatMonthDay(month, date)
      : this.i18n.formatDate(day);
  }

  /** "Ally · 6.4% · $342.00 a month": each part only when the debt has it. */
  protected meta(debt: Debt): string {
    const parts: string[] = [];
    if (debt.servicer) {
      parts.push(debt.servicer);
    }
    if (debt.apr !== null) {
      parts.push(this.i18n.t('accounts.owed.apr', { apr: this.i18n.formatRate(debt.apr) }));
    }
    parts.push(
      debt.payment
        ? this.i18n.t('accounts.owed.payment', {
            amount: this.i18n.formatMoney(debt.payment, debt.currency),
          })
        : this.i18n.t('accounts.owed.minimum', {
            amount: this.i18n.formatMoney(debt.minimumPayment, debt.currency),
          }),
    );
    return parts.join(' · ');
  }
}
