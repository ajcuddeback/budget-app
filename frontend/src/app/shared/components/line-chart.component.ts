import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { amountFraction, compareAmounts, isAmount, plotValue } from '../../core/money';

/**
 * One point on a line: what was owed at the start of that month.
 *
 * `label` arrives **already formatted** for the viewer's locale ("Apr 2027") because a
 * presentational component has no business holding a locale, and `month` is the raw `YYYY-MM` the
 * server sent, which is what a marker is matched against.
 */
export interface ChartPoint {
  readonly month: string;
  /**
   * `YYYY-MM-DD`. Optional; when **every point of every series** has one, the line is placed by
   * day across the span instead of by month, so a daily series is drawn as it was recorded.
   */
  readonly day?: string;
  /**
   * The instant itself (ISO 8601), for a series with several points a day. When a point has one
   * and the chart is placed by day, the point sits at that moment of the day instead of at its
   * midnight, so a week of price readings is a week-long line and not a column of stacked points.
   */
  readonly at?: string;
  readonly label: string;
  /** A decimal string, as the API sent it. Never parsed into a figure — see the class notes. */
  readonly amount: string;
}

/** One line. */
export interface ChartSeries {
  readonly id: string;
  /** Already translated by the page that owns the chart. */
  readonly name: string;
  /**
   * What this line's two ends say, in the household's own words — *"Avalanche: $26,480 in December
   * 2026 down to $0 in June 2029"*. **This is the chart's text alternative**, so it is required
   * rather than optional: a line a screen reader cannot read is a picture of somebody's money.
   *
   * Composed by the page from the same response fields the points came from, because the sentence
   * needs a translation catalogue and a currency formatter and this component has neither.
   */
  readonly said: string;
  readonly points: readonly ChartPoint[];
  /**
   * Three roles, drawn differently in weight **and** in dash, never in colour alone.
   *
   * A `baseline` is what the other lines are measured against — a plan at its minimums — rather
   * than another answer to the same question. It is drawn finer and more finely dashed than a
   * `compared` line, keyed on its own, and never folded into the lines that coincide.
   */
  readonly role: 'selected' | 'compared' | 'baseline';
  /**
   * The stroke's colour, for two lines that are **peers** rather than a choice and its
   * alternative — income and spending (docs/features/reporting.md). It changes the colour and
   * nothing else: `role` still decides weight and dash, so the pair stays distinguishable in
   * greyscale (WCAG 1.4.1). Absent, the debt plan's colours apply.
   *
   * The colour itself is the page's: `--chart-tone-accent` and `--chart-tone-accent-2`, falling
   * back to the chart roles (`--chart-2`, `--chart-1`), so a page can step a tone for contrast or for dark mode without this
   * component knowing why.
   */
  readonly tone?: 'accent' | 'accent-2';
  /**
   * A colour of the page's own, as a CSS value — a design token, `var(--color-metal-gold)` — for a
   * line whose colour means something (a metal). It wins over `tone`, and changes the colour only:
   * `role` still decides weight and dash. Absent, nothing changes.
   */
  readonly color?: string;
  /**
   * A line that is not one of the answers being compared — what actually happened, against the
   * projections that follow it. It is drawn and keyed on its own, and never folded into projections
   * that coincide: one stroke standing for "Actual and Avalanche" would claim the past agrees with
   * the future.
   */
  readonly apart?: boolean;
}

/** An optional vertical mark — a payoff month, a statement date. */
export interface ChartMarker {
  /** `YYYY-MM`, matched against {@link ChartPoint.month}. */
  readonly month: string;
  /** Already translated, and shown. */
  readonly label: string;
  /**
   * `YYYY-MM-DD`, for a mark that falls on a day ("Today"). Used when the chart is placed by day;
   * without it, a mark on a day-placed chart sits on the first of its month.
   */
  readonly day?: string;
  /**
   * What is written on the plot in place of the mark's number — *"Today"*. Already translated, and
   * short. The full {@link label} is still listed under the chart.
   */
  readonly short?: string;
}

interface PlottedLine {
  readonly id: string;
  readonly name: string;
  readonly points: string;
  readonly compared: boolean;
  readonly baseline: boolean;
  readonly tone: 'accent' | 'accent-2' | null;
  readonly color: string | null;
}

/** The month range the chart is drawn against, shared by every line and the marker. */
interface Axis {
  /** Placed by day (ordinals are days) rather than by month (ordinals are months). */
  readonly day: boolean;
  readonly from: number;
  readonly months: number;
  readonly firstLabel: string;
  readonly lastLabel: string;
}

/** One of {@link LineChartComponent.markers}, placed. */
interface PlacedMarker {
  readonly x: number;
  /** Its number in the list under the chart, or the numbers of the marks it shares a label with. */
  readonly label: string;
  /** Drawn on the plot. Of marks sharing a label, the first is; every one is in the list below. */
  readonly labelled: boolean;
  /** Which of two label rows, so neighbouring labels never sit side by side. */
  readonly row: number;
}

/**
 * Closer than this, as a percentage of the plot's width, and two marks share one label. A display
 * threshold only.
 */
const SHARED_MARK = 4;

/** A value written on the left of a fitted plot, at the height of the value it names. */
interface YLabel {
  readonly y: number;
  readonly text: string;
}

interface Plot {
  /** A fitted scale: not from zero, so it says so with labels and draws no bottom baseline. */
  readonly fit: boolean;
  /** Where zero falls when a fitted range crosses it, as a percentage down the plot. */
  readonly zeroY: number | null;
  readonly yLabels: readonly YLabel[];
  readonly lines: readonly PlottedLine[];
  readonly firstLabel: string;
  readonly lastLabel: string;
  readonly markerX: number | null;
  readonly markers: readonly PlacedMarker[];
  /** Two lines that turn out to be one. See {@link COINCIDENT_TOLERANCE}. */
  readonly coincident: boolean;
}

/**
 * How close two lines have to be before drawing both of them is a lie.
 *
 * **0.5% of the chart's largest value.** The plot is 11rem — about 176px — tall, so half a percent
 * of it is under one CSS pixel: two lines nearer than that cannot be told apart at any width this
 * component is given, and a legend offering two keys over one visible stroke reads as a line that
 * failed to render rather than as two answers that agree.
 *
 * It is a **display** threshold and nothing else. The figures are unchanged, both lines' sentences
 * stay in the text alternative, and the page's own comparison still reports each strategy's total
 * separately — what is suppressed is a second stroke nobody could see, not a difference.
 *
 * **All of them or none.** Collapsing a subset would key two lines together and leave a third
 * keyed separately over the same pixels, which is the original confusion rearranged. The case is
 * not hypothetical: choosing *Your own order* from the avalanche order makes all three of the
 * plan's lines identical, and that is the first thing a household sees after choosing it.
 */
const COINCIDENT_TOLERANCE = 0.005;

/**
 * Two labelled lines over months, as inline SVG.
 *
 * **No charting library and no CDN.** A self-hoster's instance works standing alone
 * (non-negotiable #9), and a chart is a polyline — importing a dependency to draw one would buy
 * features nothing here needs at the cost of the one property the product cannot trade.
 *
 * Three things about it are rules rather than taste:
 *
 * - **It plots what it is given and never resamples.** The server already thins a long line to a
 *   bounded number of points and reports `seriesMonthStride` with it; a component that re-sampled
 *   would draw a different shape from the one the server computed, and the axis labels would stop
 *   describing the data.
 * - **No amount is ever parsed into a number.** An SVG needs coordinates, so each point becomes a
 *   *dimensionless ratio* of the largest value on the chart, computed in exact `bigint` minor
 *   units by `core/money.ts`. The figures the chart *states* are the server's own strings.
 * - **It is readable without seeing it.** The `<svg>` carries `role="img"`, its accessible name,
 *   and a description built from each line's own sentence — the same dates and the same totals the
 *   picture shows. A chart that is only a picture fails `tools/ui-check.sh`'s axe pass, and more
 *   to the point fails the person reading it.
 */
@Component({
  selector: 'app-line-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <figure class="chart" [class.is-compact]="compact()" [class.is-fit]="scale() === 'fit'">
      @if (plot(); as drawn) {
        <div class="chart-frame" [class.has-marker-labels]="drawn.markers.length > 0">
          <!-- viewBox units are percentages of the plot area, stretched to whatever width the card
             gives it. preserveAspectRatio="none" is what allows that, and non-scaling-stroke is
             what stops the stretch turning the line into a wedge. -->
          <svg
            class="chart-plot"
            viewBox="0 0 100 100"
            preserveAspectRatio="none"
            role="img"
            [attr.aria-label]="label()"
            [attr.aria-describedby]="compact() ? null : chartId() + '-description'"
          >
            @if (!drawn.fit) {
              <line
                class="chart-baseline"
                x1="0"
                y1="100"
                x2="100"
                y2="100"
                vector-effect="non-scaling-stroke"
              />
            }
            @if (drawn.zeroY !== null) {
              <line
                class="chart-zero"
                x1="0"
                [attr.y1]="drawn.zeroY"
                x2="100"
                [attr.y2]="drawn.zeroY"
                vector-effect="non-scaling-stroke"
              />
            }
            @if (drawn.markerX !== null) {
              <line
                class="chart-mark"
                [attr.x1]="drawn.markerX"
                y1="0"
                [attr.x2]="drawn.markerX"
                y2="100"
                vector-effect="non-scaling-stroke"
              />
            }
            @for (mark of drawn.markers; track $index) {
              <line
                class="chart-mark is-many"
                [attr.x1]="mark.x"
                y1="0"
                [attr.x2]="mark.x"
                y2="100"
                vector-effect="non-scaling-stroke"
              />
            }
            @for (line of drawn.lines; track line.id) {
              <polyline
                class="chart-line"
                [class.is-compared]="line.compared"
                [class.is-baseline]="line.baseline"
                [class.tone-accent]="line.tone === 'accent'"
                [class.tone-accent-2]="line.tone === 'accent-2'"
                [style.stroke]="line.color"
                [attr.points]="line.points"
                fill="none"
                vector-effect="non-scaling-stroke"
              />
            }
          </svg>
          <!-- A fitted scale says where it starts: the highest and lowest values, and zero when the
             line crosses it, each at its own height. Not read aloud: the description has the ends. -->
          @if (drawn.fit && !compact()) {
            @for (tick of drawn.yLabels; track $index) {
              <span
                class="chart-y-label"
                [style.inset-block-start]="
                  'calc(var(--band) + var(--plot-h) * ' + tick.y / 100 + ')'
                "
                aria-hidden="true"
                >{{ tick.text }}</span
              >
            }
          }
          <!-- Labels in HTML over the plot: SVG text would be stretched with the viewBox. Hidden from
             assistive technology, which reads the list below instead. -->
          @for (mark of drawn.markers; track $index) {
            @if (mark.labelled) {
              <span
                class="chart-marker-label"
                [class.is-start]="mark.x > 50"
                [style.inset-inline-start]="markLeft(mark.x)"
                [style.inset-block-start.rem]="mark.row * 1.25"
                aria-hidden="true"
                >{{ mark.label }}</span
              >
            }
          }
        </div>

        <!-- Two labels, not an axis of sixty: the ends are what a person reads off a line. -->
        @if (!compact()) {
          <p class="chart-axis" aria-hidden="true">
            <span>{{ drawn.firstLabel }}</span>
            <span>{{ drawn.lastLabel }}</span>
          </p>
        }
      } @else if (unavailable(); as why) {
        <p class="chart-unavailable">{{ why }}</p>
      }

      <!-- The text alternative. Hidden visually because the lines, the legend and the page's own
           headline already say it on screen; present always, because the picture does not. -->
      @if (!compact()) {
        <p class="visually-hidden" [id]="chartId() + '-description'">
          @for (line of series(); track line.id) {
            <span>{{ line.said }} </span>
          }
          @if (coincident() && coincidentLabel()) {
            <span>{{ coincidentLabel() }} </span>
          }
          @if (marker(); as mark) {
            <span>{{ mark.label }}</span>
          }
        </p>
      }

      <!-- Every marker, in full and in order, whatever the plot had room to label. -->
      @if (markers().length > 0) {
        <ol class="chart-markers" [attr.aria-label]="markersLabel()">
          @for (mark of markers(); track $index) {
            <li>{{ mark.label }}</li>
          }
        </ol>
      }

      <!-- The legend belongs to the lines. With nothing drawn there is nothing to key. -->
      @if (plot() && !compact()) {
        <ul class="chart-legend">
          @if (coincident() && coincidentLabel()) {
            @for (line of apartLines(); track line.id) {
              <li>
                <span
                  class="chart-swatch"
                  [class.tone-accent]="line.tone === 'accent'"
                  [class.tone-accent-2]="line.tone === 'accent-2'"
                  [style.border-color]="line.color"
                  aria-hidden="true"
                ></span>
                <span>{{ line.name }}</span>
              </li>
            }
            <!-- One key for one stroke, naming every series it stands for. Keys over a single
               visible line is the bug this avoids; dropping a name would be the same bug
               inverted. -->
            <li>
              <span class="chart-swatch" aria-hidden="true"></span>
              <span>{{ everyName() }}</span>
            </li>
            @for (line of baselines(); track line.id) {
              <li>
                <span class="chart-swatch is-baseline" aria-hidden="true"></span>
                <span>{{ line.name }}</span>
              </li>
            }
          } @else {
            @for (line of series(); track line.id) {
              <li>
                <span
                  class="chart-swatch"
                  [class.is-compared]="line.role === 'compared'"
                  [class.is-baseline]="line.role === 'baseline'"
                  [class.tone-accent]="line.tone === 'accent'"
                  [class.tone-accent-2]="line.tone === 'accent-2'"
                  [style.border-color]="line.color ?? null"
                  aria-hidden="true"
                ></span>
                <span>{{ line.name }}</span>
              </li>
            }
          }
        </ul>
      }

      @if (plot() && coincident() && coincidentLabel()) {
        <!-- Prose, not a legend key: a sentence beside a 1.25rem swatch read as a caption that
             had lost its label. -->
        <p class="chart-mark-label" aria-hidden="true">{{ coincidentLabel() }}</p>
      }
      @if (plot() && marker(); as mark) {
        <p class="chart-mark-label" aria-hidden="true">{{ mark.label }}</p>
      }
      @if (plot() && assumption()) {
        <figcaption class="chart-assumption">{{ assumption() }}</figcaption>
      }
    </figure>
  `,
  styles: `
    .chart {
      margin: 0;
    }

    .chart {
      --plot-h: 11rem;
      --band: 0rem;
      --gutter: 0rem;
    }

    .chart.is-fit:not(.is-compact) {
      /* Room for the value labels of a fitted scale, left of the plot. */
      --gutter: 6rem;
    }

    .chart.is-compact {
      --plot-h: 3rem;
    }

    .chart-plot {
      inline-size: 100%;
      /* 11rem, not a token: there is no size scale in the token sheet (design/README.md records
         the gap), and a CSS variable that does not exist fails silently to the inherited value —
         it lints clean and renders wrong. Tall enough that a 60-point line is legible, short
         enough to sit above the fold with the headline on a 390px screen. */
      block-size: var(--plot-h);
      display: block;
      overflow: visible;
    }

    /* A sparkline: the line alone, short, with no baseline. Its accessible name is the summary the
       page passes as the label. */
    .is-compact .chart-baseline {
      display: none;
    }

    .chart-baseline {
      stroke: var(--color-divider);
      stroke-width: 1;
    }

    .chart-zero {
      stroke: var(--color-muted);
      stroke-width: 1;
      stroke-dasharray: 4 3;
    }

    .chart-y-label {
      position: absolute;
      inset-inline-start: 0;
      inline-size: calc(var(--gutter) - var(--space-2));
      transform: translateY(-50%);
      font-size: 0.75rem;
      line-height: 1;
      text-align: end;
      color: var(--color-muted);
      font-variant-numeric: tabular-nums;
      pointer-events: none;
    }

    .chart-line {
      stroke: var(--color-accent-text);
      /* 2 and 2.5 are stroke widths in device pixels, which no token carries. */
      stroke-width: 2.5;
      stroke-linejoin: round;
      stroke-linecap: round;
    }

    /* Weight AND dash, never colour alone: the two lines must be distinguishable in greyscale and
       by somebody who cannot tell the two accents apart (WCAG 1.4.1). */
    .chart-line.is-compared {
      stroke: var(--color-muted);
      stroke-width: 2;
      stroke-dasharray: 5 4;
    }

    /* Finer and more finely dashed than a compared line, so the two muted lines stay apart in
       greyscale too. */
    .chart-line.is-baseline {
      stroke: var(--color-muted);
      stroke-width: 1.5;
      stroke-dasharray: 1.5 4;
    }

    /* A peer's colour. After .is-compared, at the same specificity, so it replaces the colour and
       keeps the dash and the weight. */
    .chart-line.tone-accent {
      stroke: var(--chart-tone-accent, var(--chart-2));
    }

    .chart-line.tone-accent-2 {
      stroke: var(--chart-tone-accent-2, var(--chart-1));
    }

    .chart-mark {
      stroke: var(--color-accent-2);
      stroke-width: 2;
      stroke-dasharray: 2 3;
    }

    .chart-mark.is-many {
      stroke-width: 1;
    }

    .chart-frame {
      position: relative;
    }

    /* Two rows of labels sit in a band above the plot, so no label covers a line. */
    .chart-frame {
      padding-inline-start: var(--gutter);
    }

    .chart-frame.has-marker-labels {
      --band: 2.5rem;
      padding-block-start: var(--band);
    }

    .chart-marker-label {
      position: absolute;
      padding-inline: var(--space-1);
      font-size: 0.75rem;
      line-height: 1.25rem;
      color: var(--color-muted);
      /* The card's own ground, so a neighbouring marker's line passes behind the words. */
      background: var(--color-surface);
      white-space: nowrap;
      pointer-events: none;
    }

    /* Past the middle, a label hangs to the left of its line so it stays inside the card. */
    .chart-marker-label.is-start {
      transform: translateX(-100%);
    }

    .chart-markers {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1) var(--space-4);
      margin: var(--space-2) 0 0;
      /* Inside, so each number sits with its own entry rather than in the gap after the last. */
      list-style-position: inside;
      padding: 0;
      font-size: 0.8125rem;
      color: var(--color-muted);
    }

    .chart-axis {
      display: flex;
      justify-content: space-between;
      margin: var(--space-1) 0 0;
      padding-inline-start: var(--gutter);
      font-size: 0.8125rem;
      color: var(--color-muted);
    }

    .chart-legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-4);
      list-style: none;
      margin: var(--space-2) 0 0;
      padding: 0;
      font-size: 0.875rem;
    }

    .chart-legend li {
      display: flex;
      align-items: center;
      gap: var(--space-2);
    }

    .chart-swatch {
      /* A legend key: 1.25rem by 3px of line, matching the stroke it stands for. */
      inline-size: 1.25rem;
      block-size: 0;
      border-block-start: 3px solid var(--color-accent-text);
    }

    .chart-swatch.is-compared {
      border-block-start-style: dashed;
      border-color: var(--color-muted);
    }

    .chart-swatch.is-baseline {
      border-block-start-style: dotted;
      border-color: var(--color-muted);
    }

    .chart-swatch.tone-accent {
      border-color: var(--chart-tone-accent, var(--chart-2));
    }

    .chart-swatch.tone-accent-2 {
      border-color: var(--chart-tone-accent-2, var(--chart-1));
    }

    /* Prose where the picture would have been, not an empty box with an axis around it. */
    .chart-unavailable {
      margin: 0;
      color: var(--color-muted);
      max-inline-size: 60ch;
    }

    .chart-mark-label,
    .chart-assumption {
      margin: var(--space-2) 0 0;
      font-size: 0.875rem;
      color: var(--color-muted);
    }
  `,
})
export class LineChartComponent {
  /** One or two lines. Anything with fewer than two plottable points is left undrawn. */
  readonly series = input.required<readonly ChartSeries[]>();

  /**
   * `'zero'` (default) draws every line against a baseline of zero, as the debt plan does. `'fit'`
   * fits the vertical scale to the values, padded by a tenth and rounded to readable steps, and
   * allows negatives — for a figure such as net worth that moves in a narrow band or below zero.
   * A fitted scale labels its highest and lowest values (and zero where the line crosses it) so it
   * is never mistaken for one that starts at zero; those labels need {@link yFormat}.
   */
  readonly scale = input<'zero' | 'fit'>('zero');

  /** Writes an amount for a y label, in the viewer's locale. Used only by a fitted scale. */
  readonly yFormat = input<(amount: string) => string>((amount) => amount);

  /** The `<svg>`'s accessible name, already translated — *"Balance to zero"*. */
  readonly label = input.required<string>();

  /**
   * A sparkline: no axis labels, legend or text description, and a shorter plot. Decorative beside
   * the figures it summarises, so the page's {@link label} is its whole accessible name.
   */
  readonly compact = input(false);

  /** Unique on the page: the description's id is built from it. */
  readonly chartId = input.required<string>();

  readonly marker = input<ChartMarker | null>(null);

  /**
   * Any number of vertical marks — each debt's payoff month on the plan. Each is labelled on the
   * plot where there is room and listed in full under it, with {@link markersLabel} naming the
   * list for a screen reader.
   */
  readonly markers = input<readonly ChartMarker[]>([]);

  /** The list's accessible name, already translated. */
  readonly markersLabel = input<string>('');

  /** The assumption the lines were drawn under — *"Both lines assume $560/mo"*. */
  readonly assumption = input<string>('');

  /**
   * What to say when there is nothing to draw at all, already translated.
   *
   * A chart with no line is a real state — a debt whose payment never covers its interest has no
   * projection and therefore no series. Rendering the axis, the legend and the assumption around
   * an empty box reads as a chart that failed to load; this says why instead, and the legend goes
   * with the lines it was describing.
   */
  readonly unavailable = input<string>('');

  /**
   * What to say when the two lines turn out to coincide, already translated.
   *
   * Supplied unconditionally and used only if they do. The component cannot compose the sentence
   * — it holds no catalogue and no locale — but it is the only thing that knows the geometry, so
   * the decision is here and the words are the page's.
   */
  readonly coincidentLabel = input<string>('');

  /** True when the lines were drawn as one. Drives the legend, which must not claim more. */
  protected readonly coincident = computed(() => this.plot()?.coincident ?? false);

  /** One key naming every line it stands for: dropping a name would be the same bug inverted. */
  protected readonly everyName = computed(() =>
    this.answers()
      .map((line) => line.name)
      .join(' · '),
  );

  /** The lines that answer the question, which are the ones that can coincide. */
  private readonly answers = computed(() =>
    this.series().filter((line) => line.role !== 'baseline' && line.apart !== true),
  );

  /** The lines that stand outside the comparison. Always drawn and keyed on their own. */
  protected readonly apartLines = computed(() =>
    this.series().filter((line) => line.apart === true),
  );

  /** What the answers are measured against. Always drawn and keyed on its own. */
  protected readonly baselines = computed(() =>
    this.series().filter((line) => line.role === 'baseline'),
  );

  /**
   * The geometry, and the only place a figure becomes a number.
   *
   * `null` when nothing can be drawn: no line with two plottable points, or every balance zero. A
   * chart of nothing is not rendered at all — the page says why instead, because an empty axis
   * reads as a crash.
   */
  protected readonly plot = computed<Plot | null>(() => {
    const lines = this.series();
    const fit = this.scale() === 'fit';
    const largest = fit ? this.fittedLargest(lines) : this.largestAmount(lines);
    if (largest === null) {
      return null;
    }
    const extents = fit ? this.fitExtents(lines) : null;
    if (fit && extents === null) {
      return null;
    }

    // Two series within a hair of each other are drawn once and said once. Overlapping strokes
    // are indistinguishable from one line that is missing, which is the worse of the two readings.
    const answers = this.answers();
    const coincident =
      !fit &&
      answers.length > 1 &&
      answers.every((line) => this.coincide(answers[0], line, largest));

    // One axis for every line, in MONTHS rather than in point indices.
    //
    // This is not a nicety. Two series of different lengths — a debt's own pace over 18 months
    // against the same debt at its minimum over 55 — drawn as "index out of count" each occupy
    // the full width, so the shorter one appears to reach zero at the far right. The chart then
    // says the debt clears in 2031 while the page beside it says 2027. Position is time.
    const span = this.axis(lines);
    if (span === null) {
      return null;
    }

    const plotted: PlottedLine[] = [];
    for (const line of coincident
      ? [...this.apartLines(), answers[0], ...this.baselines()]
      : lines) {
      const points = this.polyline(line.points, span, (amount) =>
        extents === null ? this.zeroScaled(amount, largest) : this.fitted(amount, extents),
      );
      if (points !== null) {
        plotted.push({
          id: line.id,
          name: line.name,
          points,
          compared: line.role === 'compared',
          baseline: line.role === 'baseline',
          tone: line.tone ?? null,
          color: line.color ?? null,
        });
      }
    }
    if (plotted.length === 0) {
      return null;
    }

    return {
      fit,
      zeroY:
        extents !== null && extents.lo < 0 && extents.hi > 0 ? this.fitted('0', extents) : null,
      yLabels: extents === null ? [] : this.yLabels(lines, extents),
      lines: plotted,
      firstLabel: span.firstLabel,
      lastLabel: span.lastLabel,
      markerX: this.markerPosition(span),
      markers: this.placedMarkers(span),
      coincident,
    };
  });

  /**
   * Each marker on the plot's month scale, in order. On the plot a marker is labelled with its
   * number in the list under it, since names run into each other at a phone's width. Marks within
   * {@link SHARED_MARK} of each other share one label ("4, 5"); labels alternate between two rows.
   */
  private placedMarkers(span: Axis): PlacedMarker[] {
    const placed: { x: number; number: number; text: string }[] = [];
    this.markers().forEach((mark, index) => {
      const ordinal = markOrdinal(mark, span.day);
      if (ordinal === null || ordinal < span.from || ordinal > span.from + span.months) {
        return;
      }
      placed.push({
        x: round(((ordinal - span.from) / span.months) * 100),
        number: index + 1,
        text: mark.short ?? String(index + 1),
      });
    });
    placed.sort((left, right) => left.x - right.x || left.number - right.number);
    const result: PlacedMarker[] = [];
    let groups = 0;
    for (let i = 0; i < placed.length;) {
      let j = i + 1;
      while (j < placed.length && placed[j].x - placed[i].x < SHARED_MARK) {
        j++;
      }
      const shared = placed.slice(i, j);
      const label = shared.map((mark) => mark.text).join(', ');
      const row = groups++ % 2;
      shared.forEach((mark, k) => result.push({ x: mark.x, label, labelled: k === 0, row }));
      i = j;
    }
    return result;
  }

  /**
   * The month range every line is drawn against, and the labels for its two ends.
   *
   * `null` when no point carries a month this can place, which is the same answer as "nothing to
   * draw" — a line without a time axis has no shape.
   */
  private axis(lines: readonly ChartSeries[]): Axis | null {
    let first: { ordinal: number; label: string } | null = null;
    let last: { ordinal: number; label: string } | null = null;
    // By day only when every point of every line says which day it is; one without drops the lot
    // back to months, so a line is never half on one scale and half on another.
    const day =
      lines.some((line) => line.points.length > 0) &&
      lines.every((line) => line.points.every((point) => dayOrdinal(point.day) !== null));
    for (const line of lines) {
      for (const point of line.points) {
        const ordinal = day ? pointOrdinal(point) : monthOrdinal(point.month);
        if (ordinal === null) {
          continue;
        }
        if (first === null || ordinal < first.ordinal) {
          first = { ordinal, label: point.label };
        }
        if (last === null || ordinal > last.ordinal) {
          last = { ordinal, label: point.label };
        }
      }
    }
    if (first === null || last === null || first.ordinal === last.ordinal) {
      return null;
    }
    return {
      day,
      from: first.ordinal,
      months: last.ordinal - first.ordinal,
      firstLabel: first.label,
      lastLabel: last.label,
    };
  }

  /**
   * Whether two lines are the same line at this chart's scale.
   *
   * Compared as **fractions of the largest value**, not as amounts: the question is whether the
   * two strokes land on the same pixels, and a $48 gap means one thing on a $300 chart and another
   * on a $26,000 one. A line of a different length is never collapsed — a plan that runs longer is
   * a visible difference whatever its balances do.
   */
  private coincide(left: ChartSeries, right: ChartSeries, largest: string): boolean {
    if (left === right) {
      return true;
    }
    if (left.points.length !== right.points.length || left.points.length < 2) {
      return false;
    }
    for (let index = 0; index < left.points.length; index += 1) {
      // Same month as well as same height: two lines that agree on balances at different dates
      // are not one line, they are two lines that happen to share a shape.
      if (left.points[index].month !== right.points[index].month) {
        return false;
      }
      const here = amountFraction(left.points[index].amount, largest);
      const there = amountFraction(right.points[index].amount, largest);
      if (here === null || there === null || Math.abs(here - there) > COINCIDENT_TOLERANCE) {
        return false;
      }
    }
    return true;
  }

  /** The largest amount anywhere on the chart, as a string. `null` when there is nothing to scale by. */
  private largestAmount(lines: readonly ChartSeries[]): string | null {
    let largest: string | null = null;
    for (const line of lines) {
      for (const point of line.points) {
        if (!isAmount(point.amount)) {
          continue;
        }
        if (largest === null || (compareAmounts(point.amount, largest) ?? 0) > 0) {
          largest = point.amount;
        }
      }
    }
    // A chart whose largest value is zero has no shape: every point would sit on the baseline.
    return largest !== null && (compareAmounts(largest, '0') ?? 0) > 0 ? largest : null;
  }

  /**
   * Zero-based: a fraction of the largest value, clamped at the baseline. An overpaid debt goes
   * below zero, and the chart shows it reaching zero rather than drawing outside its own box. The
   * figure itself is reported in words.
   */
  private zeroScaled(amount: string, largest: string): number | null {
    const fraction = amountFraction(amount, largest);
    return fraction === null ? null : 100 - Math.max(0, Math.min(1, fraction)) * 100;
  }

  /** Fitted: where the amount falls between the scale's lowest and highest, signs allowed. */
  private fitted(amount: string, extents: { lo: number; hi: number }): number | null {
    const value = plotValue(amount);
    return value === null
      ? null
      : round(100 - ((value - extents.lo) / (extents.hi - extents.lo)) * 100);
  }

  /** Any plottable amount at all: a fitted chart has a shape even when every value is negative. */
  private fittedLargest(lines: readonly ChartSeries[]): string | null {
    return this.extremes(lines)?.max ?? null;
  }

  /** The highest and lowest amounts on the chart, as the strings the server sent. */
  private extremes(lines: readonly ChartSeries[]): { min: string; max: string } | null {
    let min: string | null = null;
    let max: string | null = null;
    for (const line of lines) {
      for (const point of line.points) {
        if (!isAmount(point.amount)) {
          continue;
        }
        if (min === null || (compareAmounts(point.amount, min) ?? 0) < 0) {
          min = point.amount;
        }
        if (max === null || (compareAmounts(point.amount, max) ?? 0) > 0) {
          max = point.amount;
        }
      }
    }
    return min === null || max === null ? null : { min, max };
  }

  /**
   * The fitted scale: the values' range padded by a tenth each way and rounded outwards to a
   * readable step (1, 2 or 5 times a power of ten). It never reaches across zero unless the values
   * do, so an all-positive line does not grow a zero line. Display geometry, not money.
   */
  private fitExtents(lines: readonly ChartSeries[]): { lo: number; hi: number } | null {
    const found = this.extremes(lines);
    const min = found === null ? null : plotValue(found.min);
    const max = found === null ? null : plotValue(found.max);
    if (min === null || max === null) {
      return null;
    }
    const spread = max - min;
    const pad = spread > 0 ? spread * 0.1 : Math.max(Math.abs(max) * 0.1, 1);
    const rawLo = min - pad;
    const rawHi = max + pad;
    const step = niceStep((rawHi - rawLo) / 4);
    let lo = Math.floor(rawLo / step) * step;
    let hi = Math.ceil(rawHi / step) * step;
    if (min >= 0) {
      lo = Math.max(lo, 0);
    }
    if (max <= 0) {
      hi = Math.min(hi, 0);
    }
    return { lo, hi };
  }

  /** The highest and lowest values written beside a fitted plot, and zero where it is crossed. */
  private yLabels(lines: readonly ChartSeries[], extents: { lo: number; hi: number }): YLabel[] {
    const found = this.extremes(lines);
    if (found === null) {
      return [];
    }
    const format = this.yFormat();
    const labels: YLabel[] = [];
    const top = this.fitted(found.max, extents);
    const bottom = this.fitted(found.min, extents);
    if (top !== null) {
      labels.push({ y: top, text: format(found.max) });
    }
    if (bottom !== null && found.min !== found.max) {
      labels.push({ y: bottom, text: format(found.min) });
    }
    // Zero is labelled unless a value label already sits where its own words would collide.
    if (extents.lo < 0 && extents.hi > 0) {
      const zero = this.fitted('0', extents);
      if (zero !== null && labels.every((label) => Math.abs(label.y - zero) > 10)) {
        labels.push({ y: zero, text: format('0') });
      }
    }
    return labels;
  }

  /** The left edge of a label at `x` percent along the plot, which a fitted plot starts after its gutter. */
  protected markLeft(x: number): string {
    return this.scale() === 'fit' && !this.compact()
      ? `calc(var(--gutter) + (100% - var(--gutter)) * ${x / 100})`
      : `${x}%`;
  }

  /** `"0,12 3.4,18 …"` — the `points` attribute, or `null` for a line that cannot be drawn. */
  private polyline(
    points: readonly ChartPoint[],
    span: Axis,
    yOf: (amount: string) => number | null,
  ): string | null {
    if (points.length < 2) {
      return null;
    }
    const drawn: string[] = [];
    points.forEach((point) => {
      const y = yOf(point.amount);
      const ordinal = span.day ? pointOrdinal(point) : monthOrdinal(point.month);
      if (y === null || ordinal === null) {
        return;
      }
      const x = ((ordinal - span.from) / span.months) * 100;
      drawn.push(`${round(x)},${round(y)}`);
    });
    return drawn.length < 2 ? null : drawn.join(' ');
  }

  /**
   * Where the marker's month falls along the axis, or `null` when it is off the chart.
   *
   * The same month scale the lines use, so a payoff marker lands on the month it names rather
   * than on whichever point happened to sit at that index.
   */
  private markerPosition(span: Axis): number | null {
    const mark = this.marker();
    const ordinal = mark === null ? null : markOrdinal(mark, span.day);
    if (ordinal === null || ordinal < span.from || ordinal > span.from + span.months) {
      return null;
    }
    return round(((ordinal - span.from) / span.months) * 100);
  }
}

/**
 * `"2027-04"` as a count of months, for placing a point along the axis.
 *
 * Date arithmetic, not money arithmetic: it decides where a line is drawn, never what it says.
 * `null` for anything that is not a month, which leaves that point out rather than guessing one.
 */
function monthOrdinal(month: string): number | null {
  if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) {
    return null;
  }
  const [year, inYear] = month.split('-');
  return Number(year) * 12 + Number(inYear) - 1;
}

/** `"2027-04-09"` as a count of days, for placing a point along a day axis. `null` if it is not one. */
function dayOrdinal(day: string | undefined): number | null {
  if (day === undefined || !/^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/.test(day)) {
    return null;
  }
  const [year, month, date] = day.split('-').map(Number);
  return Math.round(Date.UTC(year, month - 1, date) / 86_400_000);
}

/** A point's place on a day axis: its instant, in fractional days, when it has one. */
function pointOrdinal(point: ChartPoint): number | null {
  const whole = dayOrdinal(point.day);
  if (whole === null || point.at === undefined) {
    return whole;
  }
  const instant = Date.parse(point.at);
  return Number.isNaN(instant) ? whole : instant / 86_400_000;
}

/** A marker's place on whichever axis the chart uses: its day if it has one, else its month's first. */
function markOrdinal(mark: ChartMarker, byDay: boolean): number | null {
  if (!byDay) {
    return monthOrdinal(mark.month);
  }
  return dayOrdinal(mark.day ?? `${mark.month}-01`);
}

/** The step for about four divisions of a range: 1, 2 or 5 times a power of ten. */
function niceStep(rough: number): number {
  const magnitude = 10 ** Math.floor(Math.log10(rough));
  const ratio = rough / magnitude;
  return (ratio <= 1 ? 1 : ratio <= 2 ? 2 : ratio <= 5 ? 5 : 10) * magnitude;
}

/** Two decimal places is a hundredth of the plot's width — well under a pixel. */
function round(value: number): number {
  return Math.round(value * 100) / 100;
}
