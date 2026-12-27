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
import { HeroCase, daysLeft, greetingKey, heroCase, nothingPlanned } from '../data/hero';

/** A sentence with the amount kept in its own element, so it is read as one number. */
interface Sentence {
  before: string;
  amount: string | null;
  after: string;
}

const MARK = '\u0000';

/**
 * Home's hero (`dashboard.md`, *The hero*): a greeting, one sentence restating **What's left**
 * (ADR-0040) and three figures from the same summary. It shows no other figure and computes none.
 */
@Component({
  selector: 'app-home-hero',
  imports: [HelpToggleComponent, IconComponent, MoneyPipe, RouterLink, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="greeting">{{ greeting() }}</p>
    @switch (state()) {
      @case ('loading') {
        <div class="sentence-shape" role="status" [attr.aria-label]="'common.loading' | t"></div>
      }
      @case ('failed') {
        <h1 class="sentence">{{ 'home.hero.failed' | t: { month: monthName() } }}</h1>
        <div>
          <button type="button" class="btn btn-secondary btn-small" (click)="retry.emit()">
            {{ 'common.retry' | t }}
          </button>
        </div>
      }
      @default {
        @if (summary(); as sums) {
          @let said = sentence();
          <h1 class="sentence" [class]="'is-' + kind()">
            @if (kind() === 'over') {
              <app-icon class="alert-mark" name="alert" />
            }
            {{ said.before }}
            @if (said.amount) {
              <span class="amount">{{ said.amount }}</span>
            }
            <!-- Its own element, so no space comes before it: "by £180.50." ends at its stop. -->
            <span>{{ said.after }}</span>
          </h1>
          @if (kind() === 'empty') {
            @if (canWrite()) {
              <div>
                <a class="btn btn-primary" routerLink="/bills">{{ 'home.hero.addPaycheck' | t }}</a>
              </div>
            }
          } @else {
            <p class="line">{{ 'home.hero.counted' | t }}</p>
          }
          <p class="line">{{ days() }}</p>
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
                  {{
                    'home.hero.billsOf'
                      | t
                        : {
                            outstanding: sums.billsOutstanding | money: sums.currency,
                            bills: sums.bills | money: sums.currency,
                          }
                  }}
                </dd>
              </div>
            }
          </dl>
          <app-help-toggle key="home.hero.help" />
        }
      }
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    p,
    h1 {
      margin: 0;
    }
    .greeting {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .sentence {
      font-family: var(--font-display);
      font-variation-settings: var(--display-axes);
      font-size: var(--text-hero-sentence);
      font-weight: var(--weight-hero);
      line-height: var(--leading-tight);
      color: var(--ink);
      max-inline-size: 22em;
    }
    .sentence.is-covered .amount {
      color: var(--brand);
    }
    .sentence.is-over .amount,
    .alert-mark {
      color: var(--negative);
    }
    .alert-mark {
      vertical-align: middle;
    }
    .sentence-shape {
      block-size: calc(var(--text-hero-sentence) * 2.4);
      max-inline-size: 28rem;
      border-radius: var(--radius-md);
      background: var(--surface-sunk);
    }
    .line {
      font-size: var(--text-body-lg);
      color: var(--ink-2);
    }
    .figures {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-4) var(--space-8);
      margin: var(--space-2) 0 0;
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
    }
  `,
})
export class HomeHeroComponent {
  private readonly i18n = inject(I18nService);

  readonly summary = input<PeriodSummary | null>(null);
  readonly state = input.required<CardState>();
  /** The first word of the signed-in person's display name. */
  readonly name = input('');
  /** "August", already in the viewer's locale. */
  readonly monthName = input.required<string>();
  readonly now = input.required<Date>();
  readonly today = input.required<string>();
  readonly canWrite = input(false);

  readonly retry = output();

  protected readonly kind = computed<HeroCase>(() => {
    const sums = this.summary();
    return sums ? heroCase(sums) : 'empty';
  });

  protected readonly greeting = computed(() =>
    this.i18n.t(greetingKey(this.now()), {
      name: this.name(),
      date: this.i18n.formatWeekdayDate(this.today()),
    }),
  );

  protected readonly hasBills = computed(() => {
    const sums = this.summary();
    return !!sums && !sameAmount(sums.bills, '0') && !nothingPlanned(sums);
  });

  protected readonly sentence = computed<Sentence>(() => {
    const sums = this.summary();
    const month = this.monthName();
    if (!sums) {
      return { before: '', amount: null, after: '' };
    }
    switch (this.kind()) {
      case 'covered':
        return split(this.i18n.t('home.hero.covered', { month, amount: MARK }), this.left(sums));
      case 'over':
        return split(this.i18n.t('home.hero.over', { month, amount: MARK }), this.left(sums));
      case 'planned':
        return { before: this.i18n.t('home.hero.planned', { month }), amount: null, after: '' };
      case 'empty':
        return { before: this.i18n.t('home.hero.empty', { month }), amount: null, after: '' };
    }
  });

  protected readonly days = computed(() => {
    const left = daysLeft(this.today());
    if (left === 0) {
      return this.i18n.t('home.hero.lastDay', { month: this.monthName() });
    }
    return left === 1
      ? this.i18n.t('home.hero.daysLeftOne')
      : this.i18n.t('home.hero.daysLeft', { count: left });
  });

  /** `left` without its sign: the sentence says which side of zero it is on. */
  private left(sums: PeriodSummary): string {
    return this.i18n.formatMoney(sums.left.replace(/^-/, ''), sums.currency);
  }
}

function split(text: string, amount: string): Sentence {
  const [before, after = ''] = text.split(MARK);
  return { before, amount, after };
}
