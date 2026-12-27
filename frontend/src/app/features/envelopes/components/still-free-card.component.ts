import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { CommittedPartsComponent } from '../../bills/components/committed-parts.component';
import { PeriodSummary } from '../../bills/data/bills.models';
import { daysToGo, stillFreeFigure, stillFreeSegments } from '../data/budget';

/**
 * **Still free**: the month summary's `left`, the two figures it is the difference of, and a bar of
 * where the income is planned to go. Every figure is the server's; the bar is geometry from
 * `amountFraction`, and its legend says everything the bar shows.
 */
@Component({
  selector: 'app-still-free-card',
  imports: [CommittedPartsComponent, IconComponent, MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @let sums = summary();
    @let figure = free();
    <div class="layout">
      <h2 class="figure-heading" [class.is-over]="figure.over">
        <span class="label"
          >{{ (figure.over ? 'budget.free.overLabel' : 'budget.free.label') | t
          }}<span class="visually-hidden">:</span></span
        >
        <span class="figure">
          @if (figure.over) {
            <app-icon name="alert" />
          }
          {{ figure.shown | money: sums.currency }}</span
        >
      </h2>
      <div class="facts">
        @if (sums.committed; as committed) {
          <p>
            {{
              'budget.free.ofIncome'
                | t
                  : {
                      income: sums.income | money: sums.currency,
                      committed: committed | money: sums.currency,
                    }
            }}
          </p>
        }
        @if (days(); as count) {
          <p>
            {{
              count === 1 ? ('budget.free.lastDay' | t) : ('budget.free.daysToGo' | t: { count })
            }}
          </p>
        }
      </div>
    </div>

    @if (segments().length > 0) {
      <div class="bar" aria-hidden="true">
        @for (segment of segments(); track segment.label) {
          <span [class]="'segment tone-' + segment.tone" [style.flex-grow]="segment.share"></span>
        }
      </div>
      <ul class="legend" [attr.aria-label]="'budget.free.legend' | t">
        @for (segment of segments(); track segment.label) {
          <li>
            <span [class]="'swatch tone-' + segment.tone" aria-hidden="true"></span>
            <span>{{ segment.label | t }}</span>
            <span class="amount">{{ segment.amount | money: sums.currency }}</span>
          </li>
        }
      </ul>
    }

    @if (sums.breakdown; as breakdown) {
      <button
        type="button"
        class="link-button"
        [attr.aria-expanded]="explained()"
        aria-controls="still-free-how"
        (click)="explained.set(!explained())"
      >
        {{ 'budget.free.how' | t }}
      </button>
      <div id="still-free-how" [hidden]="!explained()">
        @if (explained()) {
          <app-committed-parts
            [breakdown]="breakdown"
            [movedToInvestments]="sums.movedToInvestments"
            [currency]="sums.currency"
            [period]="sums.period"
          />
        }
      </div>
    }
  `,
  styles: `
    .layout {
      display: flex;
      flex-wrap: wrap;
      align-items: end;
      justify-content: space-between;
      gap: var(--space-4) var(--space-8);
    }

    .figure-heading {
      display: grid;
      gap: var(--space-1);
      margin: 0;
    }

    .label {
      font-family: var(--font-body);
      font-size: var(--text-body);
      font-weight: var(--weight-medium);
      color: var(--ink-2);
    }

    .figure {
      font-family: var(--font-display);
      font-size: var(--text-hero);
      font-weight: var(--weight-display);
      line-height: var(--leading-tight);
      color: var(--brand);
    }

    .is-over .figure {
      color: var(--negative);
    }

    .facts p {
      margin: 0;
      color: var(--ink-2);
      font-variant-numeric: var(--numeric);
    }

    .bar {
      display: flex;
      gap: 2px;
      block-size: var(--bar-h);
      margin-block: var(--space-5) var(--space-3);
      background: var(--surface);
    }

    .segment {
      min-inline-size: 2px;
      flex-basis: 0;
    }

    .segment:first-child {
      border-start-start-radius: var(--radius-pill);
      border-end-start-radius: var(--radius-pill);
    }

    .segment:last-child {
      border-start-end-radius: var(--radius-pill);
      border-end-end-radius: var(--radius-pill);
    }

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-5);
      margin: 0 0 var(--space-3);
      padding: 0;
      list-style: none;
      font-size: var(--text-small);
      color: var(--ink-2);
    }

    .legend li {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
    }

    .amount {
      color: var(--ink);
      font-variant-numeric: var(--numeric);
    }

    .swatch {
      inline-size: var(--space-3);
      block-size: var(--space-3);
      border-radius: var(--radius-pill);
    }

    .tone-bills {
      background: var(--chart-1);
    }
    .tone-envelopes {
      background: var(--jar-fill-top);
    }
    .tone-debt {
      background: var(--chart-3);
    }
    .tone-goals {
      background: var(--chart-2);
    }
    .tone-over,
    .tone-outside {
      background: var(--negative);
    }
    .tone-free {
      min-inline-size: var(--space-3);
      background: transparent;
      box-shadow: inset 0 0 0 var(--jar-edge) var(--line-strong);
    }

    .link-button {
      padding: 0;
      border: 0;
      background: none;
      color: var(--brand);
      font: inherit;
      font-size: var(--text-small);
      text-decoration: underline;
      cursor: pointer;
      min-block-size: var(--touch);
    }
  `,
})
export class StillFreeCardComponent {
  readonly summary = input.required<PeriodSummary>();
  /** Today as `YYYY-MM-DD`: *"11 days to go."* is said only while it is in the month shown. */
  readonly today = input.required<string>();

  protected readonly explained = signal(false);
  protected readonly free = computed(() => stillFreeFigure(this.summary()));
  protected readonly segments = computed(() => stillFreeSegments(this.summary()));
  protected readonly days = computed(() => daysToGo(this.summary().period, this.today()));
}
