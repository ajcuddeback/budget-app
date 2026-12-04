import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { ChartMarker, ChartSeries, LineChartComponent } from './line-chart.component';

function points(amounts: readonly string[], from = 1): ChartSeries['points'] {
  return amounts.map((amount, index) => ({
    month: `2027-${String(from + index).padStart(2, '0')}`,
    label: `Month ${from + index}`,
    amount,
  }));
}

@Component({
  imports: [LineChartComponent],
  template: `
    <app-line-chart
      [series]="series"
      [marker]="marker"
      [markers]="markers"
      [markersLabel]="'When each debt clears'"
      [label]="'Balance to zero'"
      chartId="test-chart"
      [assumption]="assumption"
      [coincidentLabel]="coincidentLabel"
      [unavailable]="unavailable"
      [scale]="scale"
      [yFormat]="yFormat"
    />
  `,
})
class Host {
  series: readonly ChartSeries[] = [];
  marker: ChartMarker | null = null;
  markers: readonly ChartMarker[] = [];
  assumption = '';
  coincidentLabel = '';
  unavailable = '';
  scale: 'zero' | 'fit' = 'zero';
  yFormat = (amount: string): string => `$${amount}`;
}

describe('LineChartComponent', () => {
  let fixture: ComponentFixture<Host>;
  let host: Host;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [Host] });
    fixture = TestBed.createComponent(Host);
    host = fixture.componentInstance;
  });

  function render(series: readonly ChartSeries[]): HTMLElement {
    host.series = series;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const avalanche: ChartSeries = {
    id: 'a',
    name: 'Avalanche',
    said: 'Avalanche: £1,000.00 in Month 1, down to £0.00 in Month 3.',
    points: points(['1000.0000', '500.0000', '0.0000']),
    role: 'selected',
  };

  const snowball: ChartSeries = {
    id: 's',
    name: 'Snowball',
    said: 'Snowball: £1,000.00 in Month 1, down to £0.00 in Month 3.',
    points: points(['1000.0000', '750.0000', '0.0000']),
    role: 'compared',
  };

  it('scales each point against the largest figure on the chart, exactly', () => {
    const root = render([avalanche]);

    // 1000 is the top of the box and 0 the baseline, so 500 lands halfway. Computed from the
    // decimal strings in bigint minor units — no amount is ever handed to a double.
    expect(root.querySelector('polyline')?.getAttribute('points')).toBe('0,0 50,50 100,100');
  });

  it('draws both lines against one scale, so the two are comparable', () => {
    const root = render([avalanche, snowball]);

    const drawn = Array.from(root.querySelectorAll('polyline')).map((line) =>
      line.getAttribute('points'),
    );
    expect(drawn).toEqual(['0,0 50,50 100,100', '0,0 50,25 100,100']);
  });

  it('plots exactly the points it was given and never resamples them', () => {
    // A thinned line: the server kept every other month and said so with seriesMonthStride. A
    // component that interpolated would draw a shape the server did not compute.
    const root = render([{ ...avalanche, points: points(['800.0000', '400.0000']) }]);

    // Two points, two coordinates: 800 is the top of the box and 400 is half of it.
    expect(root.querySelector('polyline')?.getAttribute('points')).toBe('0,0 100,50');
  });

  it('distinguishes the compared line by dash as well as by colour', () => {
    const root = render([avalanche, snowball]);

    const lines = Array.from(root.querySelectorAll('polyline'));
    expect(lines[0].classList.contains('is-compared')).toBe(false);
    expect(lines[1].classList.contains('is-compared')).toBe(true);
  });

  it('is readable without being seen: an image role, a name, and the same figures in words', () => {
    host.marker = { month: '2027-03', label: 'Debt-free Month 3' };
    const root = render([avalanche, snowball]);

    const svg = root.querySelector('svg');
    expect(svg?.getAttribute('role')).toBe('img');
    expect(svg?.getAttribute('aria-label')).toBe('Balance to zero');
    expect(svg?.getAttribute('aria-describedby')).toBe('test-chart-description');

    const described = root.querySelector('#test-chart-description');
    expect(described?.textContent).toContain('£1,000.00 in Month 1');
    expect(described?.textContent).toContain('£0.00 in Month 3');
    expect(described?.textContent).toContain('Snowball');
    expect(described?.textContent).toContain('Debt-free Month 3');
  });

  it('labels both ends of the axis from the whole range, not from one line', () => {
    const root = render([
      { ...avalanche, points: points(['1000.0000', '0.0000']) },
      { ...snowball, points: points(['1000.0000', '600.0000', '300.0000', '0.0000']) },
    ]);

    const axis = root.querySelector('.chart-axis')?.textContent ?? '';
    expect(axis).toContain('Month 1');
    expect(axis).toContain('Month 4');
  });

  it('places every line on one axis of months, not on its own count of points', () => {
    // A short line and a long one are the same debt at two payments. Drawn "index out of count"
    // each would fill the width, and the short one would appear to reach zero at the far right —
    // the chart saying 2031 beside a page that says 2027.
    const root = render([
      { ...avalanche, points: points(['1000.0000', '0.0000']) },
      { ...snowball, points: points(['1000.0000', '600.0000', '300.0000', '0.0000']) },
    ]);

    const drawn = Array.from(root.querySelectorAll('polyline')).map((line) =>
      line.getAttribute('points'),
    );
    // Two months out of four: the short line stops a third of the way across.
    expect(drawn[0]).toBe('0,0 33.33,100');
    expect(drawn[1]).toBe('0,0 33.33,40 66.67,70 100,100');
  });

  it('puts the marker on the month it names, whichever line is longest', () => {
    host.marker = { month: '2027-03', label: 'Gone by Month 3' };
    const root = render([
      { ...avalanche, points: points(['1000.0000', '0.0000']) },
      { ...snowball, points: points(['1000.0000', '600.0000', '300.0000', '0.0000']) },
    ]);

    // Month 3 of a Month 1 – Month 4 axis is two thirds across, not "index 2 of the long line".
    expect(root.querySelector('.chart-mark')?.getAttribute('x1')).toBe('66.67');
  });

  it('is not fooled into collapsing two lines that agree on balances at different dates', () => {
    const shifted = {
      ...snowball,
      points: points(['1000.0000', '500.0000', '0.0000'], 4),
    };
    const root = render([avalanche, shifted]);

    expect(root.querySelectorAll('polyline')).toHaveLength(2);
  });

  it('places the marker on the month it names', () => {
    host.marker = { month: '2027-02', label: 'Halfway' };
    const root = render([avalanche]);

    expect(root.querySelector('.chart-mark')?.getAttribute('x1')).toBe('50');
    expect(root.querySelector('.chart-mark-label')?.textContent).toContain('Halfway');
  });

  it('marks nothing when the month it names is not on the chart', () => {
    host.marker = { month: '2099-01', label: 'Never' };
    const root = render([avalanche]);

    expect(root.querySelector('.chart-mark')).toBeNull();
  });

  it('names every line in the legend, so a line without a key cannot ship', () => {
    const root = render([avalanche, snowball]);

    expect(
      Array.from(root.querySelectorAll('.chart-legend li')).map((item) => item.textContent?.trim()),
    ).toEqual(['Avalanche', 'Snowball']);
  });

  it('draws nothing at all rather than an empty axis when there is nothing to plot', () => {
    const empty = render([{ ...avalanche, points: [] }]);
    expect(empty.querySelector('svg')).toBeNull();

    const flat = render([{ ...avalanche, points: points(['0.0000', '0.0000']) }]);
    expect(flat.querySelector('svg')).toBeNull();

    const single = render([{ ...avalanche, points: points(['1000.0000']) }]);
    expect(single.querySelector('svg')).toBeNull();
  });

  it('says why there is nothing to draw, and keys no lines it did not draw', () => {
    host.coincidentLabel = 'one line';
    host.assumption = 'Every line assumes £560.00 a month.';
    host.unavailable = 'There is no line to draw, because the payment never covers the interest.';
    const root = render([{ ...avalanche, points: [] }]);

    expect(root.querySelector('svg')).toBeNull();
    expect(root.querySelector('.chart-legend')).toBeNull();
    expect(root.querySelector('.chart-axis')).toBeNull();
    // The assumption described lines that are not there.
    expect(root.querySelector('figcaption')).toBeNull();
    expect(root.querySelector('.chart-unavailable')?.textContent).toContain('no line to draw');
  });

  it('still says in words what it could not draw', () => {
    const root = render([
      { ...avalanche, said: 'Avalanche: no line, because it never clears.', points: [] },
    ]);

    expect(root.querySelector('#test-chart-description')?.textContent).toContain('never clears');
  });

  it('holds an overpaid balance at the baseline rather than drawing outside its own box', () => {
    const root = render([{ ...avalanche, points: points(['1000.0000', '500.0000', '-20.0000']) }]);

    expect(root.querySelector('polyline')?.getAttribute('points')).toBe('0,0 50,50 100,100');
  });

  it('draws two lines as one when they are closer than the chart can show', () => {
    // Avalanche and snowball over three real debts differ by about 0.2% of the starting balance,
    // which is under a pixel at this plot's height. Two strokes on the same pixels read as one
    // line that failed to render.
    host.coincidentLabel = 'Avalanche and Snowball are one line here';
    const root = render([
      avalanche,
      { ...snowball, points: points(['1000.0000', '502.0000', '0.0000']) },
    ]);

    expect(root.querySelectorAll('polyline')).toHaveLength(1);
    // One key, naming both: dropping a name would be the same bug inverted.
    expect(
      Array.from(root.querySelectorAll('.chart-legend li')).map((item) => item.textContent?.trim()),
    ).toEqual(['Avalanche · Snowball']);
    expect(root.textContent).toContain('Avalanche and Snowball are one line here');
  });

  it('still states both lines’ own figures when it has drawn them as one', () => {
    host.coincidentLabel = 'Avalanche and Snowball are one line here';
    const root = render([
      avalanche,
      { ...snowball, points: points(['1000.0000', '502.0000', '0.0000']) },
    ]);

    // The second stroke is suppressed; the second set of figures is not.
    const described = root.querySelector('#test-chart-description')?.textContent ?? '';
    expect(described).toContain('Avalanche:');
    expect(described).toContain('Snowball:');
    expect(described).toContain('are one line here');
  });

  it('draws both when they are far enough apart to tell apart', () => {
    host.coincidentLabel = 'Avalanche and Snowball are one line here';
    const root = render([avalanche, snowball]);

    expect(root.querySelectorAll('polyline')).toHaveLength(2);
    expect(root.querySelectorAll('.chart-legend li')).toHaveLength(2);
  });

  it('collapses three lines that agree, not just two', () => {
    // Choosing Your own order from the avalanche order makes all three of the plan's lines the
    // same line, and that is the first thing a household sees after choosing it.
    host.coincidentLabel = 'These three are one line here';
    const root = render([
      { ...avalanche, name: 'Your own order' },
      {
        ...snowball,
        id: 's2',
        name: 'Avalanche',
        points: points(['1000.0000', '501.0000', '0.0000']),
      },
      {
        ...snowball,
        id: 's3',
        name: 'Snowball',
        points: points(['1000.0000', '499.0000', '0.0000']),
      },
    ]);

    expect(root.querySelectorAll('polyline')).toHaveLength(1);
    // One key, naming all three — and the explanation as prose beside it.
    expect(root.querySelectorAll('.chart-legend li')).toHaveLength(1);
    expect(root.querySelector('.chart-legend')?.textContent?.trim()).toBe(
      'Your own order · Avalanche · Snowball',
    );
    expect(root.textContent).toContain('These three are one line here');
  });

  it('still collapses two orders that agree when a baseline is drawn beside them', () => {
    // Minimums only is what the orders are measured against, not another order: it neither
    // stops two coinciding orders folding into one key nor folds in with them.
    host.coincidentLabel = 'one line';
    const root = render([
      avalanche,
      { ...snowball, points: points(['1000.0000', '502.0000', '0.0000']) },
      {
        ...snowball,
        id: 'm',
        name: 'Minimums only',
        role: 'baseline',
        points: points(['1000.0000', '800.0000', '600.0000', '300.0000', '0.0000']),
      },
    ]);

    expect(root.querySelectorAll('polyline')).toHaveLength(2);
    expect(root.querySelectorAll('polyline.is-baseline')).toHaveLength(1);
    expect(root.querySelectorAll('polyline.is-compared')).toHaveLength(0);
    expect(
      Array.from(root.querySelectorAll('.chart-legend li')).map((item) => item.textContent?.trim()),
    ).toEqual(['Avalanche · Snowball', 'Minimums only']);
    expect(root.querySelector('.chart-legend .chart-swatch.is-baseline')).not.toBeNull();
  });

  it('collapses none of three when one of them diverges', () => {
    // A subset would key two together and leave the third keyed separately over the same pixels,
    // which is the original confusion rearranged.
    host.coincidentLabel = 'one line';
    const root = render([
      avalanche,
      { ...snowball, id: 's2', points: points(['1000.0000', '501.0000', '0.0000']) },
      { ...snowball, id: 's3', points: points(['1000.0000', '900.0000', '0.0000']) },
    ]);

    expect(root.querySelectorAll('polyline')).toHaveLength(3);
    expect(root.querySelectorAll('.chart-legend li')).toHaveLength(3);
  });

  it('never collapses two lines of different lengths, however close their balances', () => {
    // A plan that runs longer is a visible difference whatever the balances do.
    host.coincidentLabel = 'one line';
    const root = render([
      avalanche,
      { ...snowball, points: points(['1000.0000', '667.0000', '333.0000', '0.0000']) },
    ]);

    expect(root.querySelectorAll('polyline')).toHaveLength(2);
  });

  it('shows the assumption the lines were drawn under', () => {
    host.assumption = 'Every line assumes £560.00 a month.';
    const root = render([avalanche]);

    expect(root.querySelector('figcaption')?.textContent).toContain('£560.00 a month');
  });

  it('colours two peer lines by tone and still tells them apart by dash and weight', () => {
    // Income and spending (docs/features/reporting.md): neither is the other's alternative, so
    // each takes a tone, and the role still decides which one is dashed.
    const root = render([
      { ...avalanche, id: 'income', name: 'Income', tone: 'accent-2' },
      { ...snowball, id: 'spending', name: 'Spending', tone: 'accent' },
    ]);

    const [income, spending] = Array.from(root.querySelectorAll('polyline'));
    expect(income.classList).toContain('tone-accent-2');
    expect(income.classList).not.toContain('is-compared');
    expect(spending.classList).toContain('tone-accent');
    expect(spending.classList).toContain('is-compared');
    const swatches = Array.from(root.querySelectorAll('.chart-swatch'));
    expect(swatches[0].classList).toContain('tone-accent-2');
    expect(swatches[1].classList).toContain('is-compared');
  });

  it('labels markers with their list number, close ones sharing one, and lists every one', () => {
    host.markers = [
      { month: '2027-02', label: 'Visa · Feb 2027' },
      { month: '2027-04', label: 'Car · Apr 2027' },
      { month: '2027-04', label: 'Tesla · Apr 2027' },
      { month: '2027-03', label: 'Loan · Mar 2027' },
    ];
    const year = Array.from({ length: 12 }, (_, index) => `${(11 - index) * 100}.0000`);
    const root = render([{ ...avalanche, points: points(year) }]);

    const labels = Array.from(root.querySelectorAll<HTMLElement>('.chart-marker-label'));
    // In month order; the two in April share one label.
    expect(labels.map((label) => label.textContent?.trim())).toEqual(['1', '4', '2, 3']);
    // Neighbouring labels never share a row.
    expect(labels.map((label) => label.style.insetBlockStart)).toEqual(['0rem', '1.25rem', '0rem']);
    expect(
      Array.from(root.querySelectorAll('.chart-markers li')).map((item) => item.textContent),
    ).toEqual(['Visa · Feb 2027', 'Car · Apr 2027', 'Tesla · Apr 2027', 'Loan · Mar 2027']);
    expect(root.querySelector('.chart-markers')?.getAttribute('aria-label')).toBe(
      'When each debt clears',
    );
  });

  it('applies no tone to a line that asks for none', () => {
    const root = render([avalanche]);

    expect(root.querySelector('polyline')?.getAttribute('class')).not.toContain('tone-');
  });

  it('writes a marker’s short label on the plot, and its full label in the list', () => {
    host.markers = [
      { month: '2027-02', label: 'Visa paid off · Feb 6, 2027' },
      { month: '2027-04', day: '2027-04-01', label: 'Today', short: 'Today' },
    ];
    const year = Array.from({ length: 12 }, (_, index) => `${(11 - index) * 100}.0000`);
    const root = render([{ ...avalanche, points: points(year) }]);

    const labels = Array.from(root.querySelectorAll<HTMLElement>('.chart-marker-label'));
    expect(labels.map((label) => label.textContent?.trim())).toEqual(['1', 'Today']);
    expect(
      Array.from(root.querySelectorAll('.chart-markers li')).map((item) => item.textContent),
    ).toEqual(['Visa paid off · Feb 6, 2027', 'Today']);
  });

  it('shares one label between a short mark and a numbered one that sit together', () => {
    host.markers = [
      { month: '2027-04', label: 'Visa paid off', day: '2027-04-01' },
      { month: '2027-04', label: 'Today', day: '2027-04-02', short: 'Today' },
    ];
    const root = render([
      {
        ...avalanche,
        points: points(['400.0000', '300.0000', '200.0000', '100.0000', '0.0000'], 1).map(
          (point, index) => ({ ...point, day: `2027-0${index + 1}-01` }),
        ),
      },
    ]);

    const labels = Array.from(root.querySelectorAll('.chart-marker-label'));
    expect(labels.map((label) => label.textContent?.trim())).toEqual(['1, Today']);
  });

  it('keeps a line that is apart out of the coincidence check, and keys it on its own', () => {
    const same = ['300.0000', '200.0000', '100.0000', '0.0000'];
    const actual: ChartSeries = {
      id: 'actual',
      name: 'Actual',
      said: 'Actual: 400 to 300.',
      role: 'selected',
      apart: true,
      tone: 'accent-2',
      points: points(['500.0000', '400.0000', '300.0000'], 1),
    };
    host.coincidentLabel = 'Both orders are drawn as one line.';
    const root = render([
      actual,
      { ...avalanche, id: 'a', points: points(same, 3) },
      { ...avalanche, id: 's', name: 'Snowball', role: 'compared', points: points(same, 3) },
    ]);

    // The two orders agree and fold into one key; the Actual line is neither folded in nor lost.
    expect(root.querySelectorAll('polyline').length).toBe(2);
    const keys = Array.from(root.querySelectorAll('.chart-legend li')).map((item) =>
      item.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(keys).toContain('Actual');
    expect(keys.some((key) => key?.includes('Avalanche') && key.includes('Snowball'))).toBe(true);
  });

  describe('a fitted scale and day placement', () => {
    const daily = (amounts: readonly string[], days: readonly string[]): ChartSeries => ({
      id: 'nw',
      name: 'Net worth',
      said: 'Net worth.',
      role: 'selected',
      points: amounts.map((amount, index) => ({
        month: days[index].slice(0, 7),
        day: days[index],
        label: days[index],
        amount,
      })),
    });
    const pairs = (root: HTMLElement): string[] =>
      (root.querySelector('polyline')?.getAttribute('points') ?? '').split(' ');
    const ys = (root: HTMLElement): number[] =>
      pairs(root).map((pair) => Number(pair.split(',')[1]));
    const xs = (root: HTMLElement): number[] =>
      pairs(root).map((pair) => Number(pair.split(',')[0]));

    it('leaves the default scale alone: a baseline, no y labels, no zero line', () => {
      const root = render([avalanche]);

      expect(root.querySelector('.chart-baseline')).not.toBeNull();
      expect(root.querySelector('.chart-zero')).toBeNull();
      expect(root.querySelector('.chart-y-label')).toBeNull();
      expect(root.querySelector('figure')?.classList.contains('is-fit')).toBe(false);
    });

    it('fits a narrow positive band instead of drawing it flat, and labels the ends', () => {
      host.scale = 'fit';
      const root = render([
        daily(['9000.0000', '9100.0000', '9200.0000'], ['2027-01-01', '2027-01-02', '2027-01-03']),
      ]);

      const heights = ys(root);
      expect(heights[0]).toBeGreaterThan(50);
      expect(heights[2]).toBeLessThan(50);
      expect(root.querySelector('.chart-zero')).toBeNull();
      expect(root.querySelector('.chart-baseline')).toBeNull();
      const labels = Array.from(root.querySelectorAll('.chart-y-label')).map((l) => l.textContent);
      expect(labels).toEqual(['$9200.0000', '$9000.0000']);
    });

    it('allows negatives and draws a labelled zero line where the range crosses zero', () => {
      host.scale = 'fit';
      const root = render([
        daily(
          ['-4000.0000', '-1000.0000', '2000.0000'],
          ['2027-01-01', '2027-01-02', '2027-01-03'],
        ),
      ]);

      const zero = root.querySelector('.chart-zero');
      expect(zero).not.toBeNull();
      const zeroY = Number(zero?.getAttribute('y1'));
      const heights = ys(root);
      expect(heights[0]).toBeGreaterThan(zeroY);
      expect(heights[2]).toBeLessThan(zeroY);
      const labels = Array.from(root.querySelectorAll('.chart-y-label')).map((l) => l.textContent);
      expect(labels).toContain('$0');
      expect(labels).toContain('$-4000.0000');
    });

    it('draws an all-negative line without a zero line', () => {
      host.scale = 'fit';
      const root = render([daily(['-4000.0000', '-3000.0000'], ['2027-01-01', '2027-01-02'])]);

      expect(root.querySelector('.chart-zero')).toBeNull();
      expect(root.querySelector('polyline')).not.toBeNull();
    });

    it('places points by day across the span when every point has one', () => {
      const root = render([
        daily(['1.0000', '2.0000', '3.0000'], ['2027-01-01', '2027-01-02', '2027-01-11']),
      ]);

      expect(xs(root)).toEqual([0, 10, 100]);
    });

    it('falls back to months if any point lacks a day', () => {
      const series = daily(
        ['1.0000', '2.0000', '3.0000'],
        ['2027-01-01', '2027-01-02', '2027-03-01'],
      );
      const mixed: ChartSeries = {
        ...series,
        points: series.points.map((point, index) =>
          index === 1 ? { ...point, day: undefined } : point,
        ),
      };

      expect(xs(render([mixed]))).toEqual([0, 0, 100]);
    });

    it('places a marker on its day, and on the first of its month without one', () => {
      host.markers = [
        { month: '2027-01', day: '2027-01-06', label: 'Today' },
        { month: '2027-01', label: 'Month' },
      ];
      const root = render([
        daily(['1.0000', '2.0000', '3.0000'], ['2027-01-01', '2027-01-06', '2027-01-11']),
      ]);

      const lines = Array.from(root.querySelectorAll('.chart-mark.is-many')).map((line) =>
        line.getAttribute('x1'),
      );
      expect(lines).toEqual(['0', '50']);
    });
  });

  it('places points by their instant when they have one, so a day of readings is not a column', () => {
    const at = (iso: string, amount: string) => ({
      month: iso.slice(0, 7),
      day: iso.slice(0, 10),
      at: iso,
      label: iso,
      amount,
    });
    const root = render([
      {
        id: 'gold',
        name: 'Gold',
        said: 'Gold',
        role: 'selected',
        points: [
          at('2027-01-01T00:00:00Z', '100'),
          at('2027-01-01T12:00:00Z', '110'),
          at('2027-01-02T00:00:00Z', '120'),
        ],
      },
    ]);

    const xs = (root.querySelector('polyline')?.getAttribute('points') ?? '')
      .split(' ')
      .map((pair) => pair.split(',')[0]);
    expect(xs).toEqual(['0', '50', '100']);
  });
});
