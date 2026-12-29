import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/comparison_run.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// The next 12 months (#86): a block a month with the server's difference in words, and the
/// debt-free months only when both sides have one.
void main() {
  Map<String, Object?> figures(String left) => {
    'income': '3200.0000',
    'billsExcludingDebts': '1450.0000',
    'envelopesAllocated': '600.0000',
    'debtPayments': '0.0000',
    'goalsSetAside': '0.0000',
    'committed': '2050.0000',
    'left': left,
  };

  ComparisonRun run({String? realDebtFree, String? scenarioDebtFree}) => ComparisonRun.fromJson({
    'currency': 'USD',
    'months': [
      for (var m = 9; m <= 20; m++)
        {
          'month': m <= 12 ? '2026-${'$m'.padLeft(2, '0')}' : '2027-${'${m - 12}'.padLeft(2, '0')}',
          'real': figures('1150.0000'),
          'scenario': figures(m == 9 ? '1150.0000' : '1550.0000'),
          'difference': figures(m == 9 ? '0.0000' : '400.0000'),
        },
    ],
    'realDebtFree': realDebtFree,
    'scenarioDebtFree': scenarioDebtFree,
  });

  Future<void> pump(WidgetTester tester, ComparisonRun r) async {
    tester.view.physicalSize = const Size(400, 6000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: SingleChildScrollView(child: ComparisonRunCard(run: r)),
        ),
      ),
    );
  }

  testWidgets('lists the 12 months with each difference in words', (tester) async {
    await pump(tester, run());
    // The blocks are behind Show as a table; the chart alone labels its axis.
    expect(find.text('January 2027'), findsNothing);
    await tester.tap(find.text('Show as a table'));
    await tester.pump();

    // Each month names its block; the first and last also label the chart's axis.
    expect(find.text('September 2026'), findsNWidgets(2));
    expect(find.text('August 2027'), findsNWidgets(2));
    expect(find.text('January 2027'), findsOneWidget);
    expect(find.text('No change'), findsOneWidget);
    expect(find.text(r'+$400.00 more left'), findsNWidgets(11));
  });

  testWidgets('draws this scenario solid in chart-1 and the real budget dashed in chart-3', (
    tester,
  ) async {
    await pump(tester, run());

    final chart = tester.widget<MonthsLineChart>(find.byType(MonthsLineChart));
    final scenario = chart.series.firstWhere((s) => s.id == 'scenario');
    final real = chart.series.firstWhere((s) => s.id == 'real');
    expect(scenario.compared, isFalse);
    expect(real.compared, isTrue, reason: 'dashed');
    expect(scenario.name, 'This scenario');
    expect(real.name, 'Real budget');
    expect(scenario.color, isNot(real.color));
  });

  testWidgets('says both debt-free months when both sides clear every debt', (tester) async {
    await pump(tester, run(realDebtFree: '2027-12', scenarioDebtFree: '2027-08'));

    expect(
      find.text('Debt-free in August 2027. Without these changes, December 2027.'),
      findsOneWidget,
    );
  });

  testWidgets('says no debt-free month when a side never clears or there is no debt', (
    tester,
  ) async {
    await pump(tester, run(realDebtFree: '2027-12'));
    expect(find.textContaining('Debt-free'), findsNothing);

    await pump(tester, run());
    expect(find.textContaining('Debt-free'), findsNothing);
  });
}
