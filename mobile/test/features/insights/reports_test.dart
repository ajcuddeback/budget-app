import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/features/insights/presentation/income_chart.dart';
import 'package:budget_owl/features/insights/presentation/insights_screen.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';

/// Insights' own decisions: which months to ask for, how a change is said, and where a point sits.
/// None of them is money arithmetic.
void main() {
  final today = DateTime(2026, 8, 20, 12);
  Decimal d(String s) => Decimal.parse(s);
  Money usd(String s) => Money.fromWire(s, 'USD');

  test("the ranges end with the phone's own month", () {
    expect(RangeMonths.values, [RangeMonths.six, RangeMonths.twelve]);
    expect(lastMonths(RangeMonths.twelve, today), (from: '2025-09', to: '2026-08'));
    expect(lastMonths(RangeMonths.six, today), (from: '2026-03', to: '2026-08'));
    expect(lastMonths(RangeMonths.twelve, DateTime(2027, 1, 3)), (from: '2026-02', to: '2027-01'));
    expect(lastCompleteMonth(DateTime(2026, 1, 5)), '2025-12');
  });

  MonthFigures month(String period, {bool complete = true}) => MonthFigures(
    period: period,
    income: usd('1.0000'),
    spending: usd('1.0000'),
    uncategorisedIn: usd('0.0000'),
    uncategorisedOut: usd('0.0000'),
    kept: usd('0.0000'),
    complete: complete,
  );

  test('the unfinished month is the one the server calls open', () {
    expect(unfinishedMonth([month('2026-07'), month('2026-08', complete: false)]), '2026-08');
    expect(unfinishedMonth([month('2026-06'), month('2026-07')]), isNull);
  });

  SpendingByCategory report(String from, {bool complete = true}) => SpendingByCategory.fromJson({
    'from': from,
    'to': from,
    'comparedFrom': shiftPeriod(from, -1),
    'comparedTo': shiftPeriod(from, -1),
    'complete': complete,
    'currencies': [
      {
        'currency': 'USD',
        'spending': '1000.0000',
        'comparedSpending': '1000.0000',
        'uncategorised': {'spending': '0.0000', 'count': 0},
        'categories': [
          for (final (name, now, before) in [
            ('Groceries', '191.1500', '225.7500'),
            ('Dining', '84.4000', '72.0000'),
            ('Utilities', '120.0000', '120.0000'),
          ])
            {
              'categoryId': name,
              'name': name,
              'archived': false,
              'spending': now,
              'comparedSpending': before,
              'change': null,
              'share': null,
              'children': <Object?>[],
            },
        ],
      },
    ],
  });

  test('the last complete month is compared with the one before, exactly', () {
    final rows = comparedRows(report('2026-07'), 'USD', today)!;
    expect(
      [for (final r in rows) (r.name, r.movement, r.difference.amount)],
      [
        ('Groceries', Movement.less, d('34.6')),
        ('Dining', Movement.more, d('12.4')),
        ('Utilities', Movement.same, Decimal.zero),
      ],
    );
  });

  test('the month in progress is never compared', () {
    // The current month, even one a server wrongly calls complete.
    expect(comparedRows(report('2026-08'), 'USD', today), isNull);
    expect(comparedRows(report('2026-08', complete: false), 'USD', today), isNull);
    // The right month that the server still counts as open.
    expect(comparedRows(report('2026-07', complete: false), 'USD', today), isNull);
    // An older month is not "the month before" either.
    expect(comparedRows(report('2026-06'), 'USD', today), isNull);
    expect(comparedRows(null, 'USD', today), isNull);
    expect(comparedRows(report('2026-07'), 'EUR', today), isNull);
  });

  test('a percentage is said without its sign, rounded in Decimal', () {
    final words = InsightWords.of(AppLocalizationsEn(), 'en_US');
    expect(words.percent(d('-0.2249')), '22%');
    expect(words.percent(d('0.1650')), '17%');
  });

  test('the file name holds the report and the two months, and only those', () {
    expect(
      csvFileName(ReportName.spendingByCategory, '2026-07', '2026-07'),
      'budget-owl-spending-by-category-2026-07-2026-07.csv',
    );
    expect(
      () => csvFileName(ReportName.incomeAndSpending, '2026-7', '2026-08'),
      throwsArgumentError,
    );
  });

  test('a point is a dimensionless ratio in ten-thousandths; below zero sits on the baseline', () {
    expect(heightRatio(usd('1825.0000'), d('3650')), 5000);
    expect(heightRatio(usd('3650.0000'), d('3650')), 10000);
    expect(heightRatio(usd('-20.0000'), d('3650')), 0);
    expect(heightRatio(usd('10.0000'), Decimal.zero), 0);
    // The largest amount the API sends keeps its place exactly: no double on the way.
    expect(heightRatio(usd('999999999999999.9999'), d('999999999999999.9999')), 10000);
    expect(
      heightRatio(usd('499999999999999.99995'.substring(0, 20)), d('999999999999999.9999')),
      5000,
    );
  });
}
