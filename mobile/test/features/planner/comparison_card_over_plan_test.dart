import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/comparison_card.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// The planner's two new terms of Committed (ADR-0064, #108): rows beside the other parts, and
/// absent from an older server's comparison.
void main() {
  Map<String, Object?> figures({String? over, String? outside}) => {
    'income': '3200.0000',
    'billsExcludingDebts': '1450.0000',
    'envelopesAllocated': '600.0000',
    'debtPayments': '0.0000',
    'goalsSetAside': '0.0000',
    'committed': '2050.0000',
    'left': '1150.0000',
    'overPlan': ?over,
    'notInPlan': ?outside,
  };

  Comparison comparison({required bool withTerms}) => Comparison.fromJson({
    'month': '2026-08',
    'currency': 'USD',
    'real': figures(over: withTerms ? '0.0000' : null, outside: withTerms ? '40.0000' : null),
    'scenario': figures(over: withTerms ? '25.0000' : null, outside: withTerms ? '40.0000' : null),
    'difference': figures(over: withTerms ? '25.0000' : null, outside: withTerms ? '0.0000' : null),
    'bills': <Object?>[],
    'income': <Object?>[],
    'envelopes': <Object?>[],
    'debtPlanExtra': {'real': null, 'scenario': null, 'mark': null},
    'changes': <Object?>[],
  });

  Future<void> pump(WidgetTester tester, Comparison c) async {
    tester.view.physicalSize = const Size(400, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: SingleChildScrollView(
            child: ComparisonCard(comparison: c, monthName: 'August 2026'),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Show what makes up Committed'));
    await tester.pump();
  }

  testWidgets('shows both terms as rows beside the other parts', (tester) async {
    await pump(tester, comparison(withTerms: true));
    expect(find.text('Spent past envelopes'), findsOneWidget);
    expect(find.text('Spent outside your plan'), findsOneWidget);
    expect(find.text('Goals'), findsOneWidget);
  });

  testWidgets('an older server shows the parts it always did', (tester) async {
    await pump(tester, comparison(withTerms: false));
    expect(find.text('Spent past envelopes'), findsNothing);
    expect(find.text('Spent outside your plan'), findsNothing);
    expect(find.text('Goals'), findsOneWidget);
  });
}
