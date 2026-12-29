import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { amountFraction } from '../../../core/money';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';
import type { Debt } from '../../debt/data/debt.models';
import { OwedRow, debtIcon, shortDay } from '../data/accounts-overview';

/**
 * *What you owe* (accounts.md, *Redesign (A)*): each open debt, what it costs a month, and where
 * its balance comes from. An estimated balance always says **Estimate** where it is shown: the page
 * must never read as the lender's figure when it is ours (the safety-disclosure rule).
 */
@Component({
  selector: 'app-owed-list',
  imports: [RouterLink, TranslatePipe, MoneyPipe, ChipComponent, IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="rows">
      @for (row of rows(); track row.debt.id) {
        <li class="row">
          <span class="row-icon"><app-icon [name]="iconOf(row.debt.type)" /></span>
          <div class="row-main">
            <a class="row-title link" [routerLink]="['/debt-plan', row.debt.id]">{{
              row.debt.name
            }}</a>
            @if (meta(row.debt); as line) {
              <span class="row-sub">{{ line }}</span>
            }
            @if (payoff(row.debt); as line) {
              <span class="row-sub">{{ line }}</span>
            }
            @if (fill(row.debt); as filled) {
              <span class="bar" aria-hidden="true">
                <span class="bar-fill" [style.inline-size.%]="filled"></span>
              </span>
            }
          </div>
          <div class="row-figure">
            <span class="amount">{{ row.debt.balance | money: row.debt.currency }}</span>
            <span class="chips">
              @if (row.fromBank) {
                <app-chip tone="bank">{{ 'accounts.owed.bank' | t }}</app-chip>
              } @else {
                <app-chip tone="by-hand">{{
                  'accounts.owed.byHandOn' | t: { date: shortDate(row.debt.balanceAsOf) }
                }}</app-chip>
              }
              @if (row.estimate) {
                <app-chip tone="warning">{{ 'accounts.owed.estimate' | t }}</app-chip>
              }
            </span>
          </div>
          <!-- A debt no bank sends, a mortgage say, is kept up from its own page: said in the open. -->
          @if (canWrite() && !row.fromBank) {
            <div class="row-wide row-actions">
              <a class="btn btn-secondary btn-small" [routerLink]="['/debt-plan', row.debt.id]">
                {{ 'accounts.hand.update' | t }}
                <span class="visually-hidden">{{ row.debt.name }}</span>
              </a>
            </div>
          }
        </li>
      }
    </ul>
  `,
  styleUrl: './account-list.component.css',
  styles: `
    .bar {
      display: block;
      max-inline-size: 18rem;
      block-size: var(--bar-h);
      margin-block-start: var(--space-2);
      border-radius: var(--radius-pill);
      background: var(--bar-track);
      overflow: hidden;
    }
    .bar-fill {
      display: block;
      block-size: 100%;
      border-radius: inherit;
      background: var(--jar-fill);
    }
    .chips {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--space-1);
    }
  `,
})
export class OwedListComponent {
  private readonly i18n = inject(I18nService);

  readonly rows = input.required<readonly OwedRow[]>();
  /** An `OWNER` or `MEMBER`: a hand-kept debt then shows *Update the balance*. */
  readonly canWrite = input(false);

  protected readonly iconOf = debtIcon;

  /** "August 20" this year; with the year when the balance is older, so it never reads as new. */
  protected shortDate(day: string): string {
    return shortDay(day, this.i18n);
  }

  /**
   * *"42% paid · Gone March 2031"* (the Debt plan's rung line): the server's progress and payoff
   * month, each only when the debt has it; *"Does not clear…"* when the payment never clears it.
   */
  protected payoff(debt: Debt): string | null {
    const parts: string[] = [];
    if (debt.progressPercent != null && debt.originalBalance != null) {
      parts.push(
        this.i18n.t('debt.progressShort', { percent: this.i18n.formatRate(debt.progressPercent) }),
      );
    }
    if (debt.payoffMonth) {
      parts.push(this.i18n.t('debt.clears.on', { month: this.i18n.formatMonth(debt.payoffMonth) }));
    } else if (debt.projectionReason === 'never-clears') {
      parts.push(this.i18n.t('debt.clears.never'));
    }
    return parts.length > 0 ? parts.join(' · ') : null;
  }

  /**
   * How much of the bar is filled, as a percentage: geometry, never money, as an exact ratio of the
   * server's figures (`amountFraction`). `null` draws no bar.
   */
  protected fill(debt: Debt): number | null {
    if (debt.paidOffSoFar == null || debt.originalBalance == null) {
      return null;
    }
    const fraction = amountFraction(debt.paidOffSoFar, debt.originalBalance);
    return fraction === null ? null : Math.max(Math.min(fraction, 1), 0) * 100 || null;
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
