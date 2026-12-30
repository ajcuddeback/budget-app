import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { sameAmount } from '../../../core/money';
import { HelpToggleComponent } from '../../../shared/components/help-toggle.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { PeriodSummary } from '../../bills/data/bills.models';
import { CardState } from './home-card.component';
import { MonthBarComponent } from './month-bar.component';
import { HeroCase, daysLeft, heroCase, nothingPlanned } from '../data/hero';

/** The headline with the amount kept in its own element, so it is read as one number. */
interface Headline {
  before: string;
  amount: string | null;
  after: string;
}

const MARK = '\u0000';

/**
 * Home's hero (`dashboard.md`, *The month bar*): the date, **What's left** as the headline
 * (ADR-0040), three figures from the same summary, and the month bar drawn from it. It shows no
 * other figure and computes none.
 */
@Component({
  selector: 'app-home-hero',
  imports: [
    HelpToggleComponent,
    IconComponent,
    MoneyPipe,
    MonthBarComponent,
    RouterLink,
    TranslatePipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="top">
      <div class="lead">
        <p class="when">{{ when() }}</p>
        @switch (state()) {
          @case ('loading') {
            <div
              class="headline-shape"
              role="status"
              [attr.aria-label]="'common.loading' | t"
            ></div>
          }
          @case ('failed') {
            <h1 class="headline">{{ 'home.hero.failed' | t: { month: monthName() } }}</h1>
            <div>
              <button type="button" class="btn btn-secondary btn-small" (click)="retry.emit()">
                {{ 'common.retry' | t }}
              </button>
            </div>
          }
          @default {
            @let said = headline();
            <h1 class="headline" [class]="'is-' + kind()">
              @if (kind() === 'over') {
                <app-icon class="alert-mark" name="alert" />
              }
              {{ said.before }}
              @if (said.amount) {
                <span class="amount">{{ said.amount }}</span>
              }
              <span class="after">{{ said.after }}</span>
            </h1>
          }
        }
      </div>
      @if (state() === 'ready' && kind() !== 'empty') {
        @if (summary(); as sums) {
          <dl class="figures">
            <div>
              <dt>{{ 'home.hero.comingIn' | t }}</dt>
              <dd>{{ sums.income | money: sums.currency }}</dd>
            </div>
            @if (sums.committed; as committed) {
              <div>
                <dt>{{ 'home.hero.plannedOut' | t }}</dt>
                <dd>{{ committed | money: sums.currency }}</dd>
              </div>
            }
            @if (hasBills()) {
              <div>
                <dt>{{ 'home.hero.billsToPay' | t }}</dt>
                <dd>
                  {{ sums.billsOutstanding | money: sums.currency }}
                  <small>{{
                    'home.hero.ofBills' | t: { bills: sums.bills | money: sums.currency }
                  }}</small>
                </dd>
              </div>
            }
          </dl>
        }
      }
    </div>
    @if (state() === 'ready') {
      @if (summary(); as sums) {
        <app-month-bar [summary]="sums" [monthName]="monthName()" />
        @if (kind() === 'empty') {
          @if (canWrite()) {
            <div>
              <a class="btn btn-primary btn-small" routerLink="/bills">{{
                'home.hero.addPaycheck' | t
              }}</a>
            </div>
          }
        } @else {
          <app-help-toggle key="home.hero.help" />
        }
      }
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-4);
      container-type: inline-size;
    }
    p,
    h1 {
      margin: 0;
    }
    .top {
      display: flex;
      flex-direction: column;
      gap: var(--space-4);
    }
    .lead {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .when {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .headline {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 0 var(--space-3);
      font-family: var(--font-display);
      font-variation-settings: var(--display-axes);
      font-size: var(--text-hero-sentence);
      font-weight: var(--weight-hero);
      line-height: var(--leading-tight);
      color: var(--ink);
    }
    .amount {
      font-size: var(--text-hero);
    }
    .headline.is-covered .amount {
      color: var(--brand);
    }
    .headline.is-over .amount,
    .alert-mark {
      color: var(--negative);
    }
    .alert-mark {
      align-self: center;
      font-size: var(--text-hero-sentence);
    }
    .headline-shape {
      block-size: calc(var(--text-hero) * 1.2);
      max-inline-size: 24rem;
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
    .figures {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-3) var(--space-6);
      margin: 0;
    }
    .figures dt {
      font-size: var(--text-small);
      color: var(--ink-3);
    }
    .figures dd {
      margin: 0;
      font-family: var(--font-body);
      font-weight: var(--weight-bold);
      font-size: var(--text-title);
      font-variant-numeric: var(--numeric);
      white-space: nowrap;
    }
    .figures small {
      font-size: var(--text-small);
      font-weight: var(--weight-regular);
      color: var(--ink-2);
    }
    @container (min-width: 60rem) {
      .top {
        flex-direction: row;
        align-items: flex-end;
        justify-content: space-between;
      }
      .lead {
        flex: 1 1 auto;
      }
      .figures {
        flex: 0 0 auto;
      }
    }
  `,
})
export class HomeHeroComponent {
  private readonly i18n = inject(I18nService);

  readonly summary = input<PeriodSummary | null>(null);
  readonly state = input.required<CardState>();
  /** "August", already in the viewer's locale. */
  readonly monthName = input.required<string>();
  readonly today = input.required<string>();
  readonly canWrite = input(false);

  readonly retry = output();

  protected readonly kind = computed<HeroCase>(() => {
    const sums = this.summary();
    return sums ? heroCase(sums) : 'empty';
  });

  /** "Thursday, August 20 · 11 days to go": the date replaces a greeting. */
  protected readonly when = computed(() =>
    this.i18n.t('home.hero.when', {
      date: this.i18n.formatWeekdayDate(this.today()),
      days: this.days(),
    }),
  );

  protected readonly hasBills = computed(() => {
    const sums = this.summary();
    return !!sums && !sameAmount(sums.bills, '0') && !nothingPlanned(sums);
  });

  protected readonly headline = computed<Headline>(() => {
    const sums = this.summary();
    const month = this.monthName();
    if (!sums) {
      return { before: '', amount: null, after: '' };
    }
    switch (this.kind()) {
      case 'covered':
      case 'planned':
        return split(this.i18n.t('home.hero.left', { month, amount: MARK }), this.left(sums));
      case 'over':
        return split(this.i18n.t('home.hero.overPlan', { amount: MARK }), this.left(sums));
      case 'empty':
        return { before: this.i18n.t('home.hero.empty', { month }), amount: null, after: '' };
    }
  });

  private days(): string {
    const left = daysLeft(this.today());
    if (left === 0) {
      return this.i18n.t('home.hero.lastDay', { month: this.monthName() });
    }
    return left === 1
      ? this.i18n.t('home.hero.daysLeftOne')
      : this.i18n.t('home.hero.daysLeft', { count: left });
  }

  /** `left` without its sign: the headline says which side of zero it is on. */
  private left(sums: PeriodSummary): string {
    return this.i18n.formatMoney(sums.left.replace(/^-/, ''), sums.currency);
  }
}

function split(text: string, amount: string): Headline {
  const [before, after = ''] = text.split(MARK);
  // Untrimmed: the space beside the amount keeps "$25.90 left" two words for a screen reader.
  return { before, amount, after };
}
