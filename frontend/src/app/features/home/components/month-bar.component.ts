import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MoneyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { PeriodSummary } from '../../bills/data/bills.models';
import { nothingPlanned } from '../data/hero';
import { monthBar } from '../data/month-bar';

/**
 * The month bar under Home's headline (`dashboard.md`, *The month bar*): the month's income as one
 * wide track, filled by bills, envelopes, debt payments and goals, with the empty end as what's
 * left. Over plan, the track is as long as `committed` and everything past the *Coming in* mark is
 * hatched in the negative colour.
 *
 * The drawing is hidden from assistive tech; a visually hidden table states every figure it draws.
 * Each part is labelled in words, so colour carries nothing on its own.
 */
@Component({
  selector: 'app-month-bar',
  imports: [IconComponent, MoneyPipe, TranslatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (empty()) {
      <p class="empty">{{ 'home.bar.empty' | t }}</p>
    } @else if (bar(); as bar) {
      @let sums = summary();
      <div class="mb" [class.is-over]="bar.over" [class.aligned]="bar.aligned">
        <div class="above" aria-hidden="true">
          @if (bar.incomeMark !== null) {
            <span
              class="mark-label"
              [class.from-end]="bar.incomeMark > 0.5"
              [style.inset-inline-start.%]="bar.incomeMark * 100"
            >
              <app-icon name="alert" />
              {{ 'home.bar.comingIn' | t: { amount: sums.income | money: sums.currency } }}
            </span>
          } @else if (bar.left > 0) {
            <span class="left-pin">
              {{ 'home.bar.left' | t: { amount: sums.left | money: sums.currency } }}
            </span>
          }
        </div>
        <div class="track" aria-hidden="true" data-testid="month-bar">
          @for (part of bar.parts; track part.key) {
            <span
              class="seg"
              [class]="'p-' + part.kind"
              [class.over]="part.over"
              [style.flex-grow]="part.fraction"
            ></span>
          }
          @if (bar.left > 0) {
            <span class="seg rest" [style.flex-grow]="bar.left"></span>
          }
          @if (bar.incomeMark !== null) {
            <span class="past" [style.inset-inline-start.%]="bar.incomeMark * 100"></span>
            <span class="mark" [style.inset-inline-start.%]="bar.incomeMark * 100"></span>
          }
        </div>
        <ul class="labels" aria-hidden="true">
          @for (part of bar.parts; track part.key) {
            <li
              [class]="'p-' + part.kind"
              [class.over]="part.over"
              [style.flex-grow]="part.fraction"
            >
              <span class="name"><span class="swatch"></span>{{ part.key | t }}</span>
              <span class="amount">{{ part.amount | money: sums.currency }}</span>
              <span class="mini"
                ><span class="mini-fill" [style.inline-size.%]="part.fraction * 100"></span
              ></span>
            </li>
          }
          @if (bar.left > 0) {
            <li class="rest" [style.flex-grow]="bar.left"></li>
          }
        </ul>
        <table class="visually-hidden">
          <caption>
            {{
              'home.bar.caption' | t: { month: monthName() }
            }}
          </caption>
          <tbody>
            <tr>
              <th scope="row">{{ 'home.hero.comingIn' | t }}</th>
              <td>{{ sums.income | money: sums.currency }}</td>
            </tr>
            @for (part of bar.parts; track part.key) {
              <tr>
                <th scope="row">{{ part.key | t }}</th>
                <td>{{ part.amount | money: sums.currency }}</td>
              </tr>
            }
            <tr>
              <th scope="row">{{ 'home.bar.leftHeading' | t }}</th>
              <td>{{ sums.left | money: sums.currency }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    }
  `,
  styles: `
    :host {
      display: block;
      container-type: inline-size;
    }
    .empty {
      margin: 0;
      padding: var(--space-3) var(--space-4);
      border: var(--jar-edge) dashed var(--line-strong);
      border-radius: var(--radius-sm);
      color: var(--ink-2);
      text-align: center;
    }
    .above {
      position: relative;
      display: flex;
      justify-content: flex-end;
      min-block-size: calc(var(--text-small) * var(--leading-body));
      margin-block-end: var(--space-1);
      font-size: var(--text-small);
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
      white-space: nowrap;
    }
    .mark-label {
      position: absolute;
      inset-block-start: 0;
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      color: var(--negative);
    }
    .mark-label.from-end {
      transform: translateX(-100%);
    }
    :host-context([dir='rtl']) .mark-label.from-end {
      transform: translateX(100%);
    }
    .track {
      position: relative;
      display: flex;
      gap: 2px;
      block-size: var(--space-6);
      border-radius: var(--radius-sm);
      background: var(--bar-track);
      overflow: hidden;
    }
    /*
     * Each part its own chart colour (design/README.md, chart roles): --chart-1 is never drawn beside
     * --chart-2, and the four common parts pass the validator all-pairs in both themes, so any two
     * can meet when a part is zero. Spending past the plan is the negative colour, hatched: a
     * texture as well as a hue, so it never reads as a part of the plan.
     */
    .p-bills {
      --part: var(--chart-3);
    }
    .p-envelopes {
      --part: var(--chart-4);
    }
    .p-debt {
      --part: var(--chart-2);
    }
    .p-goals {
      --part: var(--chart-5);
    }
    .p-investments {
      --part: var(--chart-6);
    }
    .seg,
    .swatch,
    .mini-fill {
      background: var(--part);
    }
    .p-overspent,
    .p-notInPlan {
      --hatch-angle: 135deg;
    }
    .p-notInPlan {
      --hatch-angle: 45deg;
    }
    .over .mini-fill,
    .over .swatch,
    .seg.over {
      background: repeating-linear-gradient(
        var(--hatch-angle),
        var(--negative) 0 var(--space-1),
        var(--negative-soft) var(--space-1) var(--space-2)
      );
    }
    .seg {
      flex-basis: 0;
      min-inline-size: 2px;
    }
    .seg.rest {
      background: transparent;
    }
    .past {
      position: absolute;
      inset-block: 0;
      inset-inline-end: 0;
      background: repeating-linear-gradient(
        135deg,
        var(--negative) 0 var(--space-1),
        var(--negative-soft) var(--space-1) var(--space-2)
      );
    }
    .mark {
      position: absolute;
      inset-block: 0;
      inline-size: 2px;
      background: var(--ink);
    }
    .labels {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
      gap: var(--space-2) var(--space-5);
      margin: var(--space-3) 0 0;
      padding: 0;
      list-style: none;
    }
    .labels li {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      align-items: baseline;
      gap: 0 var(--space-2);
      min-inline-size: 0;
    }
    .labels .rest {
      display: none;
    }
    .name {
      font-size: var(--text-small);
      color: var(--ink-2);
    }
    .amount {
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
    }
    .over .name,
    .over .amount {
      color: var(--negative);
    }
    .mini {
      grid-column: 1 / -1;
      display: block;
      block-size: var(--space-2);
      margin-block-start: var(--space-1);
      border-radius: var(--radius-pill);
      background: var(--bar-track);
      overflow: hidden;
    }
    .mini-fill {
      display: block;
      block-size: 100%;
      min-inline-size: 2px;
    }
    .swatch {
      display: inline-block;
      inline-size: var(--space-3);
      block-size: var(--space-3);
      margin-inline-end: var(--space-2);
      border-radius: var(--radius-xs);
      vertical-align: -0.1em;
    }
    /* Wide enough, and every part wide enough: each label sits under its own part. */
    @container (min-width: 40rem) {
      .aligned .labels {
        display: flex;
        gap: 2px;
      }
      .aligned .labels li {
        display: flex;
        flex-direction: column;
        flex-basis: 0;
        padding-inline-start: var(--space-2);
        border-inline-start: 1px solid var(--line-strong);
      }
      .aligned .labels .rest {
        display: block;
        border: 0;
      }
      .aligned .mini {
        display: none;
      }
    }
  `,
})
export class MonthBarComponent {
  readonly summary = input.required<PeriodSummary>();
  /** "August", already in the viewer's locale. */
  readonly monthName = input.required<string>();

  protected readonly empty = computed(() => nothingPlanned(this.summary()));
  protected readonly bar = computed(() => monthBar(this.summary()));
}
