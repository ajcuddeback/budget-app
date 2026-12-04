import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';

/// The chart's geometry: the fitted signed scale, day placement and markers, and that a chart that
/// opts into none of it is drawn exactly as before.
void main() {
  ChartSeries line(List<ChartPoint> points) =>
      ChartSeries(id: 'a', name: 'a', said: 'a', points: points, compared: false);

  ChartPoint day(String iso, String amount) => ChartPoint(iso.substring(0, 7), amount, day: iso);

  group('a fitted scale', () {
    // -3000 .. 500: padded by a tenth (-3350 .. 850), a step of 2000, so the scale runs -4000 .. 2000.
    final crossing = [
      day('2026-01-01', '-3000.0000'),
      day('2026-01-02', '-1000.0000'),
      day('2026-01-03', '500.0000'),
    ];

    test('places values between its own lowest and highest, negatives included', () {
      final plot = plotOf([line(crossing)], null, scale: ChartScale.fit)!;
      final y = [for (final p in plot.lines.single.points) p.dy];

      expect(plot.fit, isTrue);
      expect(y[0], closeTo(1 - 1000 / 6000, 1e-9)); // -3000: a sixth up from the bottom
      expect(y[1], closeTo(1 - 3000 / 6000, 1e-9));
      expect(y[2], closeTo(1 - 4500 / 6000, 1e-9));
    });

    test('draws a zero line only because the range crosses zero, at the height of zero', () {
      final plot = plotOf([line(crossing)], null, scale: ChartScale.fit)!;

      expect(plot.zeroY, closeTo(1 - 4000 / 6000, 1e-9));
      // Zero sits between the value above it and the one below.
      final y = [for (final p in plot.lines.single.points) p.dy];
      expect(y[2], lessThan(plot.zeroY!));
      expect(y[1], greaterThan(plot.zeroY!));
    });

    test("labels the highest, the lowest and zero, with the server's own strings", () {
      // -3000 .. 2000 runs the scale -4000 .. 4000: zero is mid-plot, clear of both ends.
      final plot = plotOf(
        [
          line([day('2026-01-01', '-3000.0000'), day('2026-01-02', '2000.0000')]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect([for (final l in plot.yLabels) l.amount], ['2000.0000', '-3000.0000', '0']);
      expect(plot.yLabels.last.y, closeTo(0.5, 1e-9));
    });

    test('drops the zero label, not the line, when a value label already sits there', () {
      // 500 is a twelfth of the plot above zero: its own label stands, and zero's would collide.
      final plot = plotOf([line(crossing)], null, scale: ChartScale.fit)!;

      expect([for (final l in plot.yLabels) l.amount], ['500.0000', '-3000.0000']);
      expect(plot.zeroY, isNotNull, reason: 'the line is still drawn');
    });

    test('has no zero line or zero label when every value is positive', () {
      final plot = plotOf(
        [
          line([
            day('2026-01-01', '8200.0000'),
            day('2026-01-02', '8300.0000'),
            day('2026-01-03', '8650.0000'),
          ]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect(plot.zeroY, isNull);
      expect([for (final l in plot.yLabels) l.amount], ['8650.0000', '8200.0000']);
      // Fitted, not from zero: the lowest value is not at the floor.
      expect(plot.lines.single.points.first.dy, lessThan(1));
      expect(plot.lines.single.points.first.dy, greaterThan(0.5));
    });

    test('draws a chart whose every value is negative, with no zero line', () {
      final plot = plotOf(
        [
          line([day('2026-01-01', '-900.0000'), day('2026-01-02', '-100.0000')]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect(plot.zeroY, isNull);
      expect(plot.lines, hasLength(1));
      expect(plot.lines.single.points.last.dy, lessThan(plot.lines.single.points.first.dy));
    });

    test('draws a flat line in the middle of a scale, with one label', () {
      final plot = plotOf(
        [
          line([day('2026-01-01', '500.0000'), day('2026-01-02', '500.0000')]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect({for (final p in plot.lines.single.points) p.dy}, hasLength(1));
      expect(plot.yLabels, hasLength(1));
    });

    test('refuses a chart with nothing to plot', () {
      expect(
        plotOf(
          [
            line([day('2026-01-01', '5.0000')]),
          ],
          null,
          scale: ChartScale.fit,
        ),
        isNull,
      );
      expect(plotOf([line(const [])], null, scale: ChartScale.fit), isNull);
    });
  });

  group('day placement', () {
    test('puts each point where its day falls, not where its month does', () {
      final plot = plotOf([
        line([
          day('2026-01-01', '1.0000'),
          day('2026-01-02', '2.0000'),
          day('2026-01-11', '3.0000'),
        ]),
      ], null)!;

      expect(plot.byDay, isTrue);
      expect([for (final p in plot.lines.single.points) p.dx], [0, closeTo(0.1, 1e-9), 1]);
      expect(plot.firstDay!.iso, '2026-01-01');
      expect(plot.lastDay!.iso, '2026-01-11');
    });

    test('spans months by their real lengths, leap day included', () {
      final plot = plotOf([
        line([
          day('2028-02-28', '1.0000'),
          day('2028-02-29', '2.0000'),
          day('2028-03-01', '3.0000'),
        ]),
      ], null)!;

      expect([for (final p in plot.lines.single.points) p.dx], [0, 0.5, 1]);
    });

    test('goes back to months when any point has no day, so no line is half on each scale', () {
      final plot = plotOf([
        line([day('2026-01-15', '1.0000'), const ChartPoint('2026-03', '2.0000')]),
      ], null)!;

      expect(plot.byDay, isFalse);
      expect([for (final p in plot.lines.single.points) p.dx], [0, 1]);
    });

    test('puts a "Today" marker on its day, and on the first of its month without one', () {
      final points = [
        day('2026-01-01', '1.0000'),
        day('2026-01-06', '2.0000'),
        day('2026-01-11', '3.0000'),
      ];
      final onDay = plotOf([
        line(points),
      ], const ChartMarker('2026-01', 'Today', day: '2026-01-06'))!;
      final onMonth = plotOf([line(points)], const ChartMarker('2026-01', 'Today'))!;
      final off = plotOf([line(points)], const ChartMarker('2026-02', 'Later', day: '2026-02-01'))!;

      expect(onDay.markerX, closeTo(0.5, 1e-9));
      expect(onMonth.markerX, 0);
      expect(off.markerX, isNull);
    });

    test('places the list of markers by day too', () {
      final plot = plotOf(
        [
          line([day('2026-01-01', '1.0000'), day('2026-01-11', '3.0000')]),
        ],
        null,
        markers: const [ChartMarker('2026-01', 'Today', day: '2026-01-06')],
      )!;

      expect(plot.markers.single.x, closeTo(0.5, 1e-9));
    });

    test('refuses a day that is not one', () {
      final plot = plotOf([
        line([day('2026-02-30', '1.0000'), day('2026-03-01', '2.0000')]),
      ], null)!;

      expect(plot.byDay, isFalse);
    });
  });

  group('a short label and a line kept apart (#73)', () {
    final year = [
      for (var i = 0; i < 12; i++)
        day('2027-${(i + 1).toString().padLeft(2, '0')}-01', '${(11 - i) * 100}.0000'),
    ];

    test("writes a marker's short label on the plot, and numbers the rest", () {
      final plot = plotOf(
        [line(year)],
        null,
        markers: const [
          ChartMarker('2027-02', 'Visa paid off · Feb 6, 2027', day: '2027-02-06'),
          ChartMarker('2027-08', 'Today', day: '2027-08-01', short: 'Today'),
        ],
      )!;

      expect([for (final m in plot.markers) m.label], ['1', 'Today']);
    });

    test('shares one label between a short mark and a numbered one that sit together', () {
      final plot = plotOf(
        [line(year)],
        null,
        markers: const [
          ChartMarker('2027-04', 'Visa paid off', day: '2027-04-01'),
          ChartMarker('2027-04', 'Today', day: '2027-04-02', short: 'Today'),
        ],
      )!;

      expect(
        [for (final m in plot.markers) (m.label, m.labelled)],
        [('1, Today', true), ('1, Today', false)],
      );
    });

    test('keeps a line that is apart out of the coincidence check, and draws it on its own', () {
      final same = ['300.0000', '200.0000', '100.0000', '0.0000'];
      ChartSeries order(String id, {bool apart = false}) => ChartSeries(
        id: id,
        name: id,
        said: id,
        compared: false,
        apart: apart,
        accent2: apart,
        points: [for (var i = 0; i < same.length; i++) day('2027-0${i + 1}-01', same[i])],
      );
      final actual = ChartSeries(
        id: 'actual',
        name: 'Actual',
        said: 'Actual',
        compared: false,
        apart: true,
        accent2: true,
        points: [
          day('2026-11-01', '500.0000'),
          day('2026-12-01', '400.0000'),
          day('2027-01-01', '300.0000'),
        ],
      );

      final plot = plotOf([actual, order('avalanche'), order('snowball')], null)!;

      // The two orders agree and fold into one stroke; the line that happened is neither folded in
      // nor lost, and keeps its own tone.
      expect(plot.coincident, isTrue);
      expect([for (final l in plot.lines) l.id], ['actual', 'avalanche']);
      expect(plot.lines.first.apart, isTrue);
      expect(plot.lines.first.accent2, isTrue);
      expect(plot.lines.last.apart, isFalse);
    });

    test('a line apart that happens to equal the only order is not a coincidence', () {
      ChartSeries one(String id, {required bool apart}) => ChartSeries(
        id: id,
        name: id,
        said: id,
        compared: false,
        apart: apart,
        points: [day('2027-01-01', '300.0000'), day('2027-02-01', '200.0000')],
      );

      final plot = plotOf([one('actual', apart: true), one('plan', apart: false)], null)!;

      expect(plot.coincident, isFalse, reason: 'one order cannot coincide with itself');
      expect(plot.lines, hasLength(2));
    });
  });

  group('the defaults', () {
    final monthly = [
      const ChartPoint('2027-01', '1200.0000'),
      const ChartPoint('2027-02', '900.0000'),
      const ChartPoint('2027-04', '0.0000'),
    ];

    test('are unchanged: from zero, by month, no labels, a floor, no zero line', () {
      final plot = plotOf([line(monthly)], const ChartMarker('2027-02', 'x'))!;

      expect(plot.fit, isFalse);
      expect(plot.byDay, isFalse);
      expect(plot.zeroY, isNull);
      expect(plot.yLabels, isEmpty);
      expect(plot.firstDay, isNull);
      expect([for (final p in plot.lines.single.points) p.dx], [0, closeTo(1 / 3, 1e-9), 1]);
      expect([for (final p in plot.lines.single.points) p.dy], [0, closeTo(0.25, 1e-9), 1]);
      expect(plot.markerX, closeTo(1 / 3, 1e-9));
      expect(plot.firstMonth.wire, '2027-01');
      expect(plot.lastMonth.wire, '2027-04');
    });

    test('still draw nothing for a chart whose largest value is zero', () {
      expect(
        plotOf([
          line([const ChartPoint('2027-01', '0.0000'), const ChartPoint('2027-02', '0.0000')]),
        ], null),
        isNull,
      );
    });

    test('still clamp a negative value at the floor', () {
      final plot = plotOf([
        line([const ChartPoint('2027-01', '100.0000'), const ChartPoint('2027-02', '-50.0000')]),
      ], null)!;

      expect(plot.lines.single.points.last.dy, 1);
    });
  });

  group('placed by instant', () {
    ChartPoint reading(String at, String amount) =>
        ChartPoint(at.substring(0, 7), amount, day: at.substring(0, 10), at: at);

    test('puts readings of one day at their time of day, not in one column', () {
      final plot = plotOf(
        [
          line([
            reading('2026-08-19T00:00:00Z', '10.0000'),
            reading('2026-08-19T12:00:00Z', '20.0000'),
            reading('2026-08-20T00:00:00Z', '30.0000'),
          ]),
        ],
        null,
        scale: ChartScale.fit,
      )!;
      final x = [for (final p in plot.lines.single.points) p.dx];

      expect(x, [0, 0.5, 1]);
      // The axis still writes dates.
      expect(plot.firstDay!.iso, '2026-08-19');
      expect(plot.lastDay!.iso, '2026-08-20');
    });

    test('reads an offset as the instant it names', () {
      final plot = plotOf(
        [
          line([
            reading('2026-08-19T00:00:00Z', '10.0000'),
            reading('2026-08-19T14:00:00+02:00', '20.0000'),
            reading('2026-08-20T00:00:00Z', '30.0000'),
          ]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect(plot.lines.single.points[1].dx, 0.5);
    });

    test('falls back to days when one reading has no instant', () {
      final plot = plotOf(
        [
          line([
            reading('2026-08-19T00:00:00Z', '10.0000'),
            day('2026-08-19', '20.0000'),
            reading('2026-08-21T00:00:00Z', '30.0000'),
          ]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect([for (final p in plot.lines.single.points) p.dx], [0, 0, 1]);
    });

    test('does not trust an instant with no zone', () {
      final plot = plotOf(
        [
          line([
            reading('2026-08-19T00:00:00', '10.0000'),
            reading('2026-08-19T12:00:00', '20.0000'),
            reading('2026-08-21T00:00:00', '30.0000'),
          ]),
        ],
        null,
        scale: ChartScale.fit,
      )!;

      expect([for (final p in plot.lines.single.points) p.dx], [0, 0, 1]);
    });
  });
}
