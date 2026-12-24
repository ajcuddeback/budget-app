import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages';
import { amountFraction } from '../../core/money';
import { CreditUsage, overLimit, percentRatio, usageLevel } from '../credit-usage';

/**
 * How much of a credit limit is used: *"34% used · $3,275.00 available"*, a bar, and — at full
 * size — the household's note for the level it has reached (#64, #31 parts 1–2).
 *
 * **Shared, and presentational only**: the card's page, the accounts list and a debt's page all
 * draw usage through this, and anything later that wants to say how full a card is (tips, #31
 * part 3) should too. Every figure comes from the server's `CreditUsage`; nothing is worked out
 * here but the bar's geometry.
 *
 * - **The bar is a `meter`** with the percentage as its value and the sentence as its text, so a
 *   screen reader hears *"Credit used, 34% of the limit used"*. Its width is `amountFraction` —
 *   exact minor units, clamped to the bar: over the limit fills it and the words say by how much.
 * - **The level is never colour alone**: the fill steps from olive to the accent as it fills, and
 *   the note says it in words. `compact` (the accounts list) drops the note and keeps the figure.
 */
@Component({
  selector: 'app-credit-usage',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="credit-usage" [class.is-compact]="compact()">
      <p class="usage-line">
        <span class="usage-used">{{ usedSaid() }}</span>
        <span class="usage-available" [class.is-over]="over()">{{ availableSaid() }}</span>
      </p>
      <div
        class="usage-bar"
        role="meter"
        aria-valuemin="0"
        aria-valuemax="100"
        [attr.aria-valuenow]="valueNow()"
        [attr.aria-valuetext]="meterText()"
        [attr.aria-label]="meterLabel()"
        [attr.data-level]="level()"
      >
        <div class="usage-bar-fill" [style.inline-size.%]="filled()"></div>
      </div>
      @if (!compact() && note(); as said) {
        <p class="usage-note" [class.alert]="level() !== 'NOTE'" [attr.data-level]="level()">
          {{ said }}
        </p>
      }
    </div>
  `,
  styles: `
    .credit-usage {
      display: grid;
      gap: var(--space-2);
    }

    .is-compact {
      gap: var(--space-1);
      max-inline-size: 20rem;
    }

    .usage-line {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: var(--space-1) var(--space-3);
      margin: 0;
      font-variant-numeric: tabular-nums;
    }

    .is-compact .usage-line {
      font-size: 0.875rem;
      color: var(--color-muted);
    }

    .usage-used {
      font-weight: 600;
    }

    .is-compact .usage-used {
      font-weight: 400;
    }

    .usage-available.is-over {
      color: var(--color-accent-text);
      font-weight: 600;
    }

    .usage-bar {
      block-size: var(--space-2);
      border-radius: var(--radius-sm);
      background: var(--color-goal-track);
      overflow: hidden;
    }

    .is-compact .usage-bar {
      block-size: var(--space-1);
    }

    .usage-bar-fill {
      block-size: 100%;
      max-inline-size: 100%;
      border-radius: inherit;
      background: var(--color-accent-2);
    }

    .usage-bar[data-level='WARNING'] .usage-bar-fill {
      background: var(--color-accent);
    }

    .usage-bar[data-level='HIGH'] .usage-bar-fill {
      background: var(--color-accent-text);
    }

    .usage-note {
      margin: 0;
    }

    .usage-note[data-level='NOTE'] {
      color: var(--color-muted);
      font-size: 0.875rem;
    }
  `,
})
export class CreditUsageComponent {
  private readonly i18n = inject(I18nService);

  readonly usage = input.required<CreditUsage>();
  /** One line and a thin bar, with no note: the accounts list. */
  readonly compact = input(false);
  /** Names the meter where several share a screen: *"Travel Card: credit used"*. */
  readonly name = input<string | null>(null);

  protected readonly level = computed(() => usageLevel(this.usage()));
  protected readonly over = computed(() => overLimit(this.usage()));

  private readonly percent = computed(() => this.i18n.formatPercent(this.usage().utilization));

  protected readonly usedSaid = computed(() =>
    this.i18n.t('creditUsage.used', { percent: this.percent() }),
  );

  protected readonly availableSaid = computed(() => {
    const usage = this.usage();
    if (this.over()) {
      const by = usage.available.trim().slice(1);
      return this.i18n.t('creditUsage.overBy', {
        amount: this.i18n.formatMoney(by, usage.currency),
      });
    }
    return this.i18n.t('creditUsage.available', {
      amount: this.i18n.formatMoney(usage.available, usage.currency),
    });
  });

  /** How much of the bar is filled, as a percentage: geometry, never money. */
  protected readonly filled = computed(() => {
    const usage = this.usage();
    const fraction = amountFraction(usage.owed, usage.creditLimit);
    if (fraction === null || fraction <= 0) {
      return 0;
    }
    return Math.min(fraction, 1) * 100;
  });

  protected readonly valueNow = computed(() => Math.round(this.filled()));

  protected readonly meterText = computed(() =>
    this.i18n.t('creditUsage.meterText', { percent: this.percent() }),
  );

  protected readonly meterLabel = computed(() => {
    const name = this.name();
    return name
      ? this.i18n.t('creditUsage.meterLabelNamed', { name })
      : this.i18n.t('creditUsage.meterLabel');
  });

  /** The household's note for the level reached, or `null` below the first threshold. */
  protected readonly note = computed(() => {
    const usage = this.usage();
    const level = this.level();
    if (level === 'NONE' || usage.levelPercent === null) {
      return null;
    }
    if (level === 'HIGH' && this.over()) {
      return this.i18n.t('creditUsage.overLimit');
    }
    const key: MessageKey =
      level === 'NOTE'
        ? 'creditUsage.note'
        : level === 'WARNING'
          ? 'creditUsage.warning'
          : 'creditUsage.high';
    return this.i18n.t(key, {
      percent: this.i18n.formatPercent(percentRatio(usage.levelPercent)),
    });
  });
}
