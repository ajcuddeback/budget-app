import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { magnitude, sameAmount } from '../../../core/money';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent } from '../../../shared/components/chip.component';
import { IconComponent } from '../../../shared/components/icon.component';
import { JarComponent } from '../../../shared/components/jar.component';
import { isNegative } from '../../bills/data/bills.models';
import { Envelope } from '../data/envelope.models';

/**
 * One envelope on Budget: the jar, its name, what is left (or how far over), and what was spent of
 * the plan. The whole card is one button that opens the envelope's log; its name says the figures,
 * so a screen reader hears the same thing the card shows.
 */
@Component({
  selector: 'app-envelope-card',
  imports: [AvatarComponent, ChipComponent, IconComponent, JarComponent, MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let e = envelope();
    <button
      type="button"
      class="envelope-card"
      [class.is-over]="over()"
      [attr.aria-label]="accessibleName()"
      (click)="opened.emit()"
    >
      <app-jar [remaining]="e.remaining" [amount]="e.amount" />
      <span class="body">
        <span class="naming">
          <app-avatar
            size="sm"
            [name]="e.name"
            [category]="e.categoryName ?? e.name"
            [parentCategory]="e.categoryParentName"
          />
          <span class="name" dir="auto">{{ e.name }}</span>
        </span>
        @if (over()) {
          <span class="figure is-over"
            ><app-icon name="alert" />
            {{
              'budget.card.overBy' | t: { amount: magnitude(e.remaining) | money: e.currency }
            }}</span
          >
        } @else {
          <span class="figure"
            >{{ e.remaining | money: e.currency }}
            <span class="figure-word">{{ 'envelopes.left' | t }}</span></span
          >
        }
        <span class="meta">
          @if (noAmount()) {
            {{ 'budget.card.noAmount' | t }}
          } @else if (nothingSpent()) {
            {{ 'budget.card.nothingSpent' | t }}
          } @else {
            {{
              'budget.card.spentOf'
                | t
                  : {
                      spent: e.spent | money: e.currency,
                      amount: e.amount | money: e.currency,
                    }
            }}
          }
        </span>
        @if (e.repeats || e.entryCount > 0) {
          <span class="chips">
            @if (e.repeats) {
              <app-chip tone="brand" icon="repeat">{{ 'budget.card.everyMonth' | t }}</app-chip>
            }
            @if (e.entryCount > 0) {
              <span class="count">{{
                e.entryCount === 1
                  ? ('budget.card.entryOne' | t)
                  : ('budget.card.entries' | t: { count: e.entryCount })
              }}</span>
            }
          </span>
        }
      </span>
    </button>
  `,
  styles: `
    :host {
      display: block;
    }

    .envelope-card {
      display: flex;
      gap: var(--space-4);
      inline-size: 100%;
      block-size: 100%;
      padding: var(--space-5);
      border: 0;
      border-radius: var(--radius-lg);
      background: var(--surface);
      box-shadow: var(--ring-card), var(--shadow-2);
      color: var(--ink);
      font: inherit;
      text-align: start;
      cursor: pointer;
    }

    .envelope-card.is-over {
      box-shadow:
        0 0 0 var(--jar-edge) var(--negative-soft),
        var(--shadow-2);
    }

    .body {
      display: grid;
      align-content: start;
      gap: var(--space-1);
      min-inline-size: 0;
    }

    .naming {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-inline-size: 0;
    }

    .name {
      font-family: var(--font-display);
      font-size: var(--text-heading);
      font-weight: var(--weight-display);
      overflow-wrap: break-word;
    }

    .figure {
      font-family: var(--font-display);
      font-size: var(--text-title);
      font-weight: var(--weight-display);
      line-height: var(--leading-tight);
    }

    .figure.is-over {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--negative);
    }

    .figure-word {
      font-family: var(--font-body);
      font-size: var(--text-small);
      color: var(--ink-2);
    }

    .meta,
    .count {
      font-size: var(--text-small);
      color: var(--ink-2);
      font-variant-numeric: var(--numeric);
    }

    .chips {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
      margin-block-start: var(--space-2);
    }
  `,
})
export class EnvelopeCardComponent {
  private readonly i18n = inject(I18nService);
  readonly envelope = input.required<Envelope>();
  readonly opened = output();

  protected readonly magnitude = magnitude;
  protected readonly over = computed(() => isNegative(this.envelope().remaining));
  protected readonly noAmount = computed(() => sameAmount(this.envelope().amount, '0'));
  protected readonly nothingSpent = computed(() => sameAmount(this.envelope().spent, '0'));

  /** *"Eating Out, over by $11.20, spent $41.20 of $30.00"*. */
  protected readonly accessibleName = computed(() => {
    const e = this.envelope();
    const money = (amount: string) => this.i18n.formatMoney(amount, e.currency);
    const figures = { name: e.name, spent: money(e.spent), amount: money(e.amount) };
    return this.over()
      ? this.i18n.t('budget.card.nameOver', { ...figures, over: money(magnitude(e.remaining)) })
      : this.i18n.t('budget.card.name', { ...figures, left: money(e.remaining) });
  });
}
