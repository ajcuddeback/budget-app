import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Envelope } from '../data/envelope.models';

/**
 * A month with no envelopes: *"September is a fresh page"*. When last month had envelopes this one
 * has none like, they are offered as chips with **Repeat August's 4 envelopes**; otherwise only
 * **Add an envelope**. A `VIEWER` reads the sentence and gets no buttons.
 */
@Component({
  selector: 'app-fresh-month',
  imports: [MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card fresh stack-tight" aria-labelledby="fresh-heading">
      <h2 class="card-title" id="fresh-heading">
        {{ 'budget.fresh.heading' | t: { month: monthName() } }}
      </h2>
      <p class="card-note">{{ 'budget.fresh.body' | t }}</p>
      @if (canWrite()) {
        @if (offered().length > 0) {
          <p class="had">
            {{ 'budget.fresh.had' | t: { month: lastMonthName(), count: offered().length } }}
          </p>
          <ul class="chips">
            @for (envelope of offered(); track envelope.id) {
              <li class="tag tag-neutral">
                <span dir="auto">{{ envelope.name }}</span>
                <span class="amount">{{ envelope.amount | money: envelope.currency }}</span>
              </li>
            }
          </ul>
          <div class="cluster">
            <button
              type="button"
              class="btn btn-primary"
              [disabled]="busy()"
              (click)="repeatAll.emit()"
            >
              {{ repeatLabel() }}
            </button>
            <button
              type="button"
              class="btn btn-secondary"
              [disabled]="busy()"
              (click)="add.emit()"
            >
              {{ 'budget.fresh.scratch' | t }}
            </button>
          </div>
        } @else {
          <div>
            <button type="button" class="btn btn-primary" (click)="add.emit()">
              {{ 'envelopes.add' | t }}
            </button>
          </div>
        }
      }
    </section>
  `,
  styles: `
    .fresh {
      text-align: center;
      justify-items: center;
    }

    .had {
      margin: 0;
      font-weight: var(--weight-medium);
    }

    .chips {
      display: flex;
      flex-wrap: wrap;
      justify-content: center;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .amount {
      margin-inline-start: var(--space-1);
      color: var(--ink-2);
      font-variant-numeric: var(--numeric);
    }
  `,
})
export class FreshMonthComponent {
  private readonly i18n = inject(I18nService);
  /** `YYYY-MM`, the month on screen. */
  readonly period = input.required<string>();
  /** Last month's envelopes this month has none like (`couldRepeat`). */
  readonly offered = input.required<readonly Envelope[]>();
  readonly canWrite = input(false);
  readonly busy = input(false);

  readonly repeatAll = output();
  readonly add = output();

  /** "September": the month alone, as the sentence says it. */
  protected readonly monthName = computed(() => this.nameOf(this.period()));
  protected readonly lastMonthName = computed(() =>
    this.nameOf(this.offered()[0]?.period ?? this.period()),
  );
  protected readonly repeatLabel = computed(() => {
    const count = this.offered().length;
    const month = this.lastMonthName();
    return count === 1
      ? this.i18n.t('budget.fresh.repeatOne', { month })
      : this.i18n.t('budget.fresh.repeatAll', { month, count });
  });

  private nameOf(period: string): string {
    return this.i18n.formatMonthName(Number(period.slice(5, 7)));
  }
}
