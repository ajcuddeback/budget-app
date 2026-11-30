import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/committed_parts.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// "Committed this month" (bills-and-income.md, ADR-0049): four parts that open to their items,
/// and a part at zero that says why.
void main() {
  const none = <Object?>[];
  final summary = PeriodSummary.fromJson({
    'period': '2026-08',
    'income': '3640.0000',
    'bills': '2301.1000',
    'billsOutstanding': '0.0000',
    'billsOverdue': '0.0000',
    'envelopesAllocated': '0.0000',
    'owed': '0.0000',
    'debtCount': 2,
    'debtMinimums': '527.0000',
    'debtMinimumsNotInBills': '185.0000',
    'goalsSetAside': '0.0000',
    'goalsCounted': 0,
    'debtPlanExtra': null,
    'debtPlanExtraExceedsLeft': false,
    'left': '1153.9000',
    'currency': 'USD',
    'committed': '2486.1000',
    'breakdown': {
      'bills': {'amount': '1959.1000', 'items': none, 'notCounted': none},
      'envelopes': {'amount': '0.0000', 'items': none, 'notCounted': none},
      'debtPayments': {
        'amount': '527.0000',
        'items': [
          {
            'id': 'deb-1',
            'name': 'Car loan',
            'amount': '342.0000',
            'billId': 'bil-1',
            'billName': 'Car payment',
          },
          {'id': 'deb-2', 'name': 'Visa', 'amount': '185.0000', 'billId': null, 'billName': null},
        ],
        'notCounted': none,
      },
      'goals': {
        'amount': '0.0000',
        'items': none,
        'notCounted': [
          {'id': 'gol-1', 'name': 'Lisbon', 'reason': 'OTHER_CURRENCY'},
        ],
      },
    },
  });

  Future<void> pump(WidgetTester tester) => tester.pumpWidget(
    MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: CommittedParts(summary: summary)),
    ),
  );

  testWidgets('opens a part to its items, a debt named with the bill that pays it', (tester) async {
    await pump(tester);
    expect(find.text('Car loan · paid by Car payment'), findsNothing);

    await tester.tap(find.text('Debt payments'));
    await tester.pump();

    expect(find.text('Car loan · paid by Car payment'), findsOneWidget);
    expect(find.text('Visa'), findsOneWidget);
  });

  testWidgets("lists the debt plan's extra as its own row of the debt payments", (tester) async {
    final withExtra = PeriodSummary.fromJson({
      'period': '2026-08',
      'income': '3640.0000',
      'bills': '0.0000',
      'billsOutstanding': '0.0000',
      'billsOverdue': '0.0000',
      'envelopesAllocated': '0.0000',
      'owed': '0.0000',
      'debtCount': 1,
      'debtMinimums': '185.0000',
      'debtMinimumsNotInBills': '185.0000',
      'goalsSetAside': '0.0000',
      'goalsCounted': 0,
      'debtPlanExtra': '1000.0000',
      'debtPlanExtraExceedsLeft': false,
      'left': '2455.0000',
      'currency': 'USD',
      'committed': '1185.0000',
      'breakdown': {
        'bills': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'envelopes': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'debtPayments': {
          'amount': '1185.0000',
          'planExtra': '1000.0000',
          'items': [
            {'id': 'deb-2', 'name': 'Visa', 'amount': '185.0000', 'billId': null, 'billName': null},
          ],
          'notCounted': none,
        },
        'goals': {'amount': '0.0000', 'items': none, 'notCounted': none},
      },
    });
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: CommittedParts(summary: withExtra)),
      ),
    );

    await tester.tap(find.text('Debt payments'));
    await tester.pump();

    expect(find.text('Debt plan extra'), findsOneWidget);
    expect(find.text(r'$1,000.00'), findsOneWidget);
    expect(find.text('Visa'), findsOneWidget);
  });

  testWidgets('says why a part at zero counts nothing, and only where items lie behind it', (
    tester,
  ) async {
    await pump(tester);

    // Goals is zero with a goal behind it; Envelopes is zero with nothing behind it.
    expect(find.text('Nothing counts here this month:'), findsOneWidget);
    expect(find.text('Lisbon'), findsOneWidget);
    expect(find.text('in another currency'), findsOneWidget);
  });

  testWidgets('envelopes at zero say so for the month, and when a repeat starts', (tester) async {
    PeriodSummary july(List<Object?> notCounted) => PeriodSummary.fromJson({
      'period': '2026-07',
      'income': '0.0000',
      'bills': '0.0000',
      'billsOutstanding': '0.0000',
      'billsOverdue': '0.0000',
      'envelopesAllocated': '0.0000',
      'owed': '0.0000',
      'debtCount': 0,
      'debtMinimums': '0.0000',
      'debtMinimumsNotInBills': '0.0000',
      'goalsSetAside': '0.0000',
      'goalsCounted': 0,
      'debtPlanExtra': null,
      'debtPlanExtraExceedsLeft': false,
      'left': '0.0000',
      'currency': 'USD',
      'committed': '0.0000',
      'breakdown': {
        'bills': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'envelopes': {'amount': '0.0000', 'items': none, 'notCounted': notCounted},
        'debtPayments': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'goals': {'amount': '0.0000', 'items': none, 'notCounted': none},
      },
    });
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: CommittedParts(
            summary: july([
              {
                'id': 'ser-1',
                'name': 'Groceries',
                'reason': 'NOTHING_THIS_MONTH',
                'repeatsFrom': '2026-08',
              },
            ]),
          ),
        ),
      ),
    );

    expect(find.text('No envelopes for July 2026.'), findsOneWidget);
    expect(find.widgetWithText(TextButton, 'Add one'), findsOneWidget);
    expect(find.widgetWithText(TextButton, 'Groceries repeats from August 2026'), findsOneWidget);
  });

  test('an older server sends no committed figure, and the summary still reads', () {
    final older = PeriodSummary.fromJson({
      'period': '2026-08',
      'income': '0',
      'bills': '0',
      'billsOutstanding': '0',
      'billsOverdue': '0',
      'envelopesAllocated': '0',
      'owed': '0',
      'debtCount': 0,
      'debtMinimums': '0',
      'debtMinimumsNotInBills': '0',
      'goalsSetAside': '0',
      'goalsCounted': 0,
      'debtPlanExtraExceedsLeft': false,
      'left': '0',
      'currency': 'USD',
    });
    expect(older.committed, isNull);
    expect(older.breakdown, isNull);
  });
}
