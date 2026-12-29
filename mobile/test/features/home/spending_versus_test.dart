import 'package:budget_owl/features/home/domain/home_cards.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/shared/widgets/spending_by_category.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../shared/widgets/component_harness.dart';

/// Spending by category's *this month against last* (dashboard.md, 0.9.1): two bars on one scale,
/// the larger the full track, from `spending` and `comparedSpending` alone; nothing when last
/// month had no spending.
void main() {
  SpendingByCategory report({required String now, required String before}) =>
      SpendingByCategory.fromJson({
        'from': '2026-08',
        'to': '2026-08',
        'comparedFrom': '2026-07',
        'comparedTo': '2026-07',
        'complete': false,
        'currencies': [
          {
            'currency': 'USD',
            'spending': now,
            'comparedSpending': before,
            'uncategorised': {'spending': '0.0000', 'count': 0},
            'categories': [
              if (now != '0.0000')
                {
                  'categoryId': 'groceries',
                  'name': 'Groceries',
                  'archived': false,
                  'spending': now,
                  'comparedSpending': before,
                  'change': null,
                  'share': '1.0000',
                  'children': <Object?>[],
                },
            ],
          },
        ],
      });

  final august = YearMonth(2026, 8);

  Future<void> pump(WidgetTester tester, SpendingByCategory r, {bool dark = false}) =>
      pumpComponent(
        tester,
        SpendingByCategoryView(report: r, period: august),
        dark: dark,
      );

  double width(WidgetTester tester, String key) => tester.getSize(find.byKey(Key(key))).width;

  group('spendingVersus', () {
    test('the larger month is the full track', () {
      final group = report(now: '500.0000', before: '2000.0000').currencies.first;
      final versus = spendingVersus(group)!;
      expect(versus.now, closeTo(0.25, 1e-9));
      expect(versus.before, 1);
    });

    test('nothing last month: no comparison', () {
      expect(spendingVersus(report(now: '50.0000', before: '0.0000').currencies.first), isNull);
    });

    test('nothing yet this month: an empty bar beside last month', () {
      final versus = spendingVersus(report(now: '0.0000', before: '80.0000').currencies.first)!;
      expect((versus.now, versus.before), (0.0, 1.0));
    });
  });

  testWidgets('two bars on one scale, each beside its month, hidden from semantics', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    await pump(tester, report(now: '2400.0000', before: '1200.0000'));

    expect(find.byKey(const Key('spending-versus')), findsOneWidget);
    expect(find.text('August 2026'), findsOneWidget);
    expect(find.text('July 2026'), findsOneWidget);
    expect(width(tester, 'versus-last') / width(tester, 'versus-this'), closeTo(0.5, 0.01));
    // The sentences above carry both figures; the drawing is not read twice.
    expect(find.bySemanticsLabel('July 2026'), findsNothing);
    semantics.dispose();
  });

  testWidgets('last month had no spending: nothing is drawn', (tester) async {
    await pump(tester, report(now: '2400.0000', before: '0.0000'));

    expect(find.byKey(const Key('spending-versus')), findsNothing);
    expect(find.textContaining('July 2026'), findsNothing);
  });

  testWidgets('no spending at all: the empty sentence and no bars', (tester) async {
    await pump(tester, report(now: '0.0000', before: '0.0000'));

    expect(find.text('No spending yet in August 2026'), findsOneWidget);
    expect(find.byKey(const Key('spending-versus')), findsNothing);
  });

  testWidgets('dark mode draws both bars', (tester) async {
    await pump(tester, report(now: '100.0000', before: '400.0000'), dark: true);

    expect(tester.takeException(), isNull);
    expect(width(tester, 'versus-this') / width(tester, 'versus-last'), closeTo(0.25, 0.01));
  });
}
