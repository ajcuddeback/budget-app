import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/committed_parts.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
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

  group('planned extra rows carry Edit and Delete for members (#124)', () {
    final withRows = PeriodSummary.fromJson({
      'period': '2026-08',
      'income': '0.0000',
      'bills': '0.0000',
      'billsOutstanding': '0.0000',
      'billsOverdue': '0.0000',
      'envelopesAllocated': '0.0000',
      'owed': '0.0000',
      'debtCount': 1,
      'debtMinimums': '0.0000',
      'debtMinimumsNotInBills': '0.0000',
      'goalsSetAside': '0.0000',
      'goalsCounted': 0,
      'debtPlanExtraExceedsLeft': false,
      'left': '0.0000',
      'currency': 'USD',
      'committed': '540.0000',
      'breakdown': {
        'bills': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'envelopes': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'debtPayments': {
          'amount': '540.0000',
          'items': none,
          'notCounted': none,
          'plannedExtras': [
            {
              'id': 'pex-2',
              'debtId': 'deb-1',
              'debtName': 'Visa',
              'target': {'debtId': 'deb-1', 'name': 'Visa', 'reason': null},
              'amount': '500.0000',
              'counted': '500.0000',
            },
            {
              'id': 'pex-5',
              'debtId': null,
              'debtName': null,
              'target': {'debtId': 'deb-1', 'name': 'Visa', 'reason': null},
              'amount': '40.0000',
              'counted': '40.0000',
            },
          ],
        },
        'goals': {'amount': '0.0000', 'items': none, 'notCounted': none},
      },
    });

    Future<void> open(
      WidgetTester tester, {
      bool canWrite = true,
      bool pastMonth = false,
      List<String>? edited,
      List<String>? deleted,
    }) async {
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: SingleChildScrollView(
              child: CommittedParts(
                summary: withRows,
                canWrite: canWrite,
                pastMonth: pastMonth,
                onEditExtra: (extra) => edited?.add(extra.id),
                onDeleteExtra: (extra) => deleted?.add(extra.id),
              ),
            ),
          ),
        ),
      );
      await tester.tap(find.text('Debt payments'));
      await tester.pump();
    }

    testWidgets('a member can edit and delete each row, a debt-less one included', (tester) async {
      final edited = <String>[];
      final deleted = <String>[];
      await open(tester, edited: edited, deleted: deleted);

      expect(find.widgetWithText(OutlinedButton, 'Edit'), findsNWidgets(2));
      expect(find.widgetWithText(OutlinedButton, 'Delete'), findsNWidgets(2));
      await tester.tap(find.widgetWithText(OutlinedButton, 'Edit').last);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Delete').first);
      expect(edited, ['pex-5']);
      expect(deleted, ['pex-2']);
    });

    testWidgets('a viewer sees the rows and no control', (tester) async {
      await open(tester, canWrite: false);

      expect(find.text('Planned extra: Visa'), findsOneWidget);
      expect(find.byType(OutlinedButton), findsNothing);
    });

    testWidgets('a month that has passed can only delete', (tester) async {
      await open(tester, pastMonth: true);

      expect(find.widgetWithText(OutlinedButton, 'Edit'), findsNothing);
      expect(find.widgetWithText(OutlinedButton, 'Delete'), findsNWidgets(2));
    });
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

  group('spent past the plan (ADR-0064, #108)', () {
    Map<String, Object?> json({Map<String, Object?>? over, Map<String, Object?>? outside}) => {
      'period': '2026-08',
      'income': '3640.0000',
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
      'debtPlanExtraExceedsLeft': false,
      'left': '1000.0000',
      'currency': 'USD',
      'committed': '2640.0000',
      'breakdown': {
        'bills': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'envelopes': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'debtPayments': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'goals': {'amount': '0.0000', 'items': none, 'notCounted': none},
        'overPlan': ?over,
        'notInPlan': ?outside,
      },
    };

    final over = {
      'amount': '75.0000',
      'items': [
        {
          'id': 'ser-1',
          'name': 'Groceries',
          'allocated': '300.0000',
          'spent': '350.0000',
          'amount': '50.0000',
          'archived': false,
        },
        {
          'id': 'ser-2',
          'name': 'Old hobby',
          'allocated': '0.0000',
          'spent': '25.0000',
          'amount': '25.0000',
          'archived': true,
        },
      ],
    };
    final outside = {
      'amount': '120.0000',
      'items': [
        {
          'transactionId': 'txn-1',
          'date': '2026-08-15',
          'payeeName': 'Metro Power',
          'accountName': 'Everyday Checking',
          'amount': '128.3000',
        },
        {
          'transactionId': 'txn-2',
          'date': '2026-08-12',
          'payeeName': null,
          'accountName': 'Everyday Checking',
          'amount': '10.0000',
        },
      ],
      'itemCount': 5,
      'truncated': true,
      'refunds': '8.3000',
      'goalWithdrawals': '10.0000',
      'notCounted': [
        {'id': 'cat-1', 'name': 'Dining', 'reason': 'COVERED_BY_PLAN'},
        {'id': 'cat-2', 'name': 'Misc', 'reason': 'A_REASON_FROM_THE_FUTURE'},
      ],
    };

    Future<void> pumpJson(WidgetTester tester, Map<String, Object?> body, {bool dark = false}) =>
        tester.pumpWidget(
          ProviderScope(
            child: MaterialApp(
              theme: dark ? ThemeData.dark() : null,
              localizationsDelegates: AppLocalizations.localizationsDelegates,
              supportedLocales: AppLocalizations.supportedLocales,
              home: Scaffold(
                body: SingleChildScrollView(
                  child: CommittedParts(summary: PeriodSummary.fromJson(body)),
                ),
              ),
            ),
          ),
        );

    testWidgets('lists envelopes spent past, an archived one marked', (tester) async {
      await pumpJson(tester, json(over: over));
      expect(find.text('Spent past envelopes'), findsOneWidget);
      expect(find.text(r'$75.00'), findsOneWidget);
      expect(find.text('Groceries'), findsNothing);

      await tester.tap(find.text('Spent past envelopes'));
      await tester.pump();

      expect(find.text('Groceries'), findsOneWidget);
      expect(find.text(r'spent $350.00 of $300.00'), findsOneWidget);
      expect(find.text(r'$50.00'), findsOneWidget);
      expect(find.text('Old hobby (archived)'), findsOneWidget);
    });

    testWidgets(
      'lists unplanned transactions, "and N more" and goal withdrawals; ignores sent refunds and notCounted',
      (tester) async {
        await pumpJson(tester, json(outside: outside));
        expect(find.text('Spent outside your plan'), findsOneWidget);

        await tester.tap(find.text('Spent outside your plan'));
        await tester.pump();

        expect(find.text('Metro Power'), findsOneWidget);
        expect(find.text('No payee'), findsOneWidget);
        expect(find.text('Aug 15, 2026 · Everyday Checking'), findsOneWidget);
        expect(find.text('and 3 more'), findsOneWidget);
        expect(find.text('Less money taken from goals'), findsOneWidget);
        // A server that still sends refunds or notCounted is parsed, and nothing of it is drawn.
        expect(find.text('Less refunds'), findsNothing);
        expect(find.text(r'$8.30'), findsNothing);
        expect(find.text('Already covered by an envelope or bill'), findsNothing);
        expect(find.text('Dining'), findsNothing);
        expect(find.text('Misc'), findsNothing);
        // Each amount sits at the row's end, like the other breakdown lines.
        final rowEnd = tester.getTopRight(find.byType(CommittedParts)).dx;
        final amount = tester.getTopRight(find.text(r'$128.30'));
        expect(amount.dx, closeTo(rowEnd, 24));
        expect(tester.takeException(), isNull);
      },
    );

    testWidgets('shows nothing for a term at zero or absent (an older server)', (tester) async {
      const zeroOver = {'amount': '0.0000', 'items': <Object?>[]};
      const zeroOutside = {
        'amount': '0.0000',
        'items': <Object?>[],
        'itemCount': 0,
        'truncated': false,
        'refunds': '0.0000',
        'goalWithdrawals': '0.0000',
        'notCounted': <Object?>[],
      };
      await pumpJson(tester, json(over: zeroOver, outside: zeroOutside));
      expect(find.text('Spent past envelopes'), findsNothing);
      expect(find.text('Spent outside your plan'), findsNothing);

      await pumpJson(tester, json());
      expect(find.text('Spent past envelopes'), findsNothing);
      expect(find.text('Spent outside your plan'), findsNothing);
      expect(find.text('Goals'), findsOneWidget);
    });

    testWidgets('renders in dark mode with large text', (tester) async {
      tester.view.physicalSize = const Size(360, 800);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await pumpJson(tester, json(over: over, outside: outside), dark: true);
      await tester.tap(find.text('Spent outside your plan'));
      await tester.pump();
      expect(tester.takeException(), isNull);
    });

    test('parses the new fields, tolerantly', () {
      final s = PeriodSummary.fromJson({
        ...json(over: over, outside: outside),
        'overPlan': '75.0000',
        'notInPlan': '120.0000',
      });
      expect(s.overPlan, '75.0000');
      expect(s.notInPlan, '120.0000');
      expect(s.breakdown!.overPlan!.items.last.archived, isTrue);
      final n = s.breakdown!.notInPlan!;
      expect(n.items.first.transactionId, 'txn-1');
      expect(n.items.last.payeeName, isNull);
      expect(n.truncated, isTrue);
      expect(n.notCounted.map((i) => i.reason), contains('A_REASON_FROM_THE_FUTURE'));

      final older = PeriodSummary.fromJson(json());
      expect(older.overPlan, isNull);
      expect(older.notInPlan, isNull);
      expect(older.breakdown!.overPlan, isNull);
      expect(older.breakdown!.notInPlan, isNull);
    });

    group("which note a negative What's left gets", () {
      PeriodSummary with_({
        String income = '3000.0000',
        String committed = '3500.0000',
        String? over,
        String? outside,
      }) => PeriodSummary.fromJson({
        ...json(),
        'income': income,
        'committed': committed,
        'left': '-500.0000',
        'overPlan': ?over,
        'notInPlan': ?outside,
      });

      test('spent past the plan when income covers the rest', () {
        // Committed 3500 less 600 spent past is 2900, which 3000 income covers.
        expect(with_(over: '100.0000', outside: '500.0000').leftIsSpentPastPlan, isTrue);
      });

      test('the plan itself does not fit when income would not cover it without them', () {
        expect(with_(over: '100.0000', outside: '200.0000').leftIsSpentPastPlan, isFalse);
      });

      test('neither term above zero keeps the old note', () {
        expect(with_(over: '0.0000', outside: '0.0000').leftIsSpentPastPlan, isFalse);
      });

      test('an older server (fields absent) keeps the old note', () {
        expect(with_().leftIsSpentPastPlan, isFalse);
        expect(with_(over: '100.0000').leftIsSpentPastPlan, isFalse);
      });
    });
  });
}
