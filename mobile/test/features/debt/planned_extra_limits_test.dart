import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/planned_extras_shape.dart';
import '../plans_harness.dart';
import '../recorded.dart';

/// What a month can take of a planned extra (#128): the limits read, the debts hidden once cleared,
/// the "At most" line, the over-balance check and the server's own 422. Amounts are strings.
Future<void> type(WidgetTester tester, String label, String value) async {
  final field = find.widgetWithText(TextFormField, label);
  await revealIn(tester, field);
  await tester.enterText(field, value);
  await tester.pump();
}

void main() {
  group('the limits body', () {
    test('is read with Let the plan decide first and amounts kept as strings', () {
      final limits = plannedExtraLimitsFromJson({
        'month': '2026-09',
        'limits': [
          limitJson(null, '2400.0000'),
          limitJson('deb-0001', '0.0000'),
          limitJson('deb-0002', '1234.5000'),
        ],
      });

      expect(limits.map((l) => l.debtId), [null, 'deb-0001', 'deb-0002']);
      expect(limits.map((l) => l.maximum), ['2400.0000', '0.0000', '1234.5000']);
      expect(limits.map((l) => l.cleared), [false, true, false]);
      expect(limits.map((l) => l.targetName), [null, null, null]);
    });

    test('carries where Let the plan decide pays that month, absent when no rung owes', () {
      final limits = plannedExtraLimitsFromJson({
        'month': '2027-06',
        'limits': [
          limitJson(null, '2400.0000', targetDebtId: 'deb-0002', targetName: 'Erica Discover'),
          limitJson('deb-0002', '1234.5000'),
        ],
      });

      expect(limits.first.targetDebtId, 'deb-0002');
      expect(limits.first.targetName, 'Erica Discover');
      expect(limits.last.targetName, isNull);
    });
  });

  group('the limits read', () {
    testWidgets('is null on a server a release behind (404)', (tester) async {
      final c = await _container(tester, shape: PlannedExtrasShape(demoPlannedExtras()));

      final read = c.read(plannedExtraLimitsReaderProvider);

      expect(await tester.runAsync(() => read('2026-09')), isNull);
    });

    testWidgets('sends the month and, when editing, the row to leave out', (tester) async {
      final shape = PlannedExtrasShape(demoPlannedExtras())
        ..limits = (month, exclude) => [limitJson(null, '900.0000'), limitJson('deb-0001', '500')];
      final c = await _container(tester, shape: shape);

      final read = c.read(plannedExtraLimitsReaderProvider);
      final adding = await tester.runAsync(() => read('2026-09'));
      await tester.runAsync(() => read('2026-09', excludeId: 'pex-2'));

      expect(adding!.first.maximum, '900.0000');
      expect(shape.limitReads, ['2026-09', '2026-09 excluding pex-2']);
    });
  });

  group('the sheet', () {
    late PlannedExtrasShape shape;
    final debts = Recorded('debt').answer('plans', '/api/debts?includeArchived=false');

    /// Visa is cleared by 2026-10; the plan can take 1,500; Car loan 800; Student loan 300.
    List<Map<String, Object?>> limitsFor(String month, String? exclude) => [
      limitJson(null, '1500.0000'),
      limitJson('deb-0001', month.compareTo('2026-10') >= 0 ? '0.0000' : '1200.0000'),
      limitJson('deb-0002', '800.0000'),
      limitJson('deb-0003', '300.0000'),
    ];

    Future<Plans> open(
      WidgetTester tester, {
      bool withLimits = true,
      List<Map<String, Object?>>? rows,
      List<Map<String, Object?>> Function(String month, String? exclude)? limits,
    }) async {
      final p = await Plans.open(
        tester,
        file: 'bills',
        prepare: (s) {
          shape = PlannedExtrasShape(rows ?? demoPlannedExtras());
          if (withLimits) shape.limits = limits ?? limitsFor;
          s
            ..plannedExtras = shape.answer
            ..intercept = (method, uri, body) =>
                method == 'GET' && uri.path == '/api/debts' ? (status: 200, body: debts) : null;
        },
        on: (p) async {
          await p.tap('Budget');
          await p.tap('Debt payments');
        },
      );
      await p.tap('Add a planned extra debt payment');
      await tester.pumpAndSettle();
      return p;
    }

    HistoryAnswer? answerDebts(String method, Uri uri, Object? body) =>
        method == 'GET' && uri.path == '/api/debts' ? (status: 200, body: debts) : null;

    /// The Budget with two rows to edit: *Let the plan decide* (pex-5) and Visa (pex-6), unpaid.
    Future<Plans> openEdit(WidgetTester tester, String label) async {
      final rows = [
        ...demoPlannedExtras(),
        plannedExtraJson(
          id: 'pex-5',
          month: '2026-08',
          amount: '40.0000',
          debtId: null,
          debtName: null,
        ),
        plannedExtraJson(id: 'pex-6', month: '2026-08', amount: '50.0000'),
      ];
      final p = await Plans.open(
        tester,
        file: 'bills',
        prepare: (s) {
          shape = PlannedExtrasShape(rows)..limits = limitsFor;
          s
            ..plannedExtras = shape.answer
            ..intercept = answerDebts
            ..transform = (path, body) {
              if (path != '/api/periods/2026-08/summary' || body is! Map) return null;
              final breakdown = Map<String, Object?>.of((body as JsonMap)['breakdown']! as JsonMap);
              final debt = Map<String, Object?>.of(breakdown['debtPayments']! as JsonMap);
              debt['plannedExtras'] = [
                for (final (id, debtId, name, amount) in [
                  ('pex-5', null, null, '40.0000'),
                  ('pex-6', 'deb-0001', 'Visa', '50.0000'),
                ])
                  {
                    'id': id,
                    'debtId': debtId,
                    'debtName': name,
                    'target': {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
                    'amount': amount,
                    'counted': amount,
                  },
              ];
              breakdown['debtPayments'] = debt;
              return {...body, 'breakdown': breakdown};
            };
        },
        on: (p) async {
          await p.tap('Budget');
          await p.tap('Debt payments');
        },
      );
      final handle = tester.ensureSemantics();
      final control = find.bySemanticsLabel(label);
      await revealIn(tester, control);
      await tester.tap(control);
      await settle(tester);
      handle.dispose();
      return p;
    }

    Future<void> chooseMonth(WidgetTester tester, String month) async {
      await tapVisible(tester, find.byKey(const ValueKey('planned-extra-month')));
      await tapVisible(tester, find.text(month).last);
      await settle(tester);
    }

    Future<List<String>> debtChoices(WidgetTester tester) async {
      await tapVisible(tester, find.byKey(const ValueKey('planned-extra-debt')));
      final names = [
        for (final name in ['Visa', 'Car loan', 'Student loan'])
          if (find.text(name).evaluate().isNotEmpty) name,
      ];
      await tester.tapAt(const Offset(5, 5));
      await settle(tester);
      return names;
    }

    testWidgets('a debt cleared by the month chosen is no longer offered, and the read leaves '
        'the row out', (tester) async {
      await openEdit(tester, 'Edit the planned extra for Let the plan decide in August 2026');
      expect(await debtChoices(tester), ['Visa', 'Car loan', 'Student loan']);

      await chooseMonth(tester, 'December 2026');

      expect(shape.limitReads, ['2026-08 excluding pex-5', '2026-12 excluding pex-5']);
      expect(await debtChoices(tester), ['Car loan', 'Student loan']);
    });

    testWidgets('Let the plan decide names the rung that owes in the month chosen (#134)', (
      tester,
    ) async {
      await openEdit(tester, 'Edit the planned extra for Let the plan decide in August 2026');
      // The month the top rung is still owing in: today's rung, with no month.
      shape.limits = (month, exclude) => [
        limitJson(
          null,
          '1500.0000',
          targetDebtId: month == '2026-08' ? 'deb-0001' : 'deb-0002',
          targetName: month == '2026-08' ? 'Visa' : 'Car loan',
        ),
      ];

      await chooseMonth(tester, 'December 2026');

      expect(find.text('Let the plan decide (Car loan in December 2026)'), findsOneWidget);
    });

    testWidgets("the row's own debt stays on offer even when cleared by then", (tester) async {
      await openEdit(tester, 'Edit the planned extra for Visa in August 2026');

      await chooseMonth(tester, 'December 2026');

      expect(await debtChoices(tester), contains('Visa'));
      expect(find.text(r'At most $0.00: that clears Visa that month.'), findsOneWidget);
    });

    testWidgets('reads the limits for the month and says the most the plan can take', (
      tester,
    ) async {
      await open(tester);

      expect(shape.limitReads, ['2026-08']);
      expect(
        find.text(r'At most $1,500.00: that clears every debt in the plan that month.'),
        findsOneWidget,
      );
    });

    testWidgets('names the debt the plan pays when Let the plan decide is capped', (tester) async {
      await open(
        tester,
        limits: (month, exclude) => [
          limitJson(null, '900.0000', targetDebtId: 'deb-0001', targetName: 'Visa'),
        ],
      );

      expect(find.text(r'At most $900.00: that clears Visa that month.'), findsOneWidget);
    });

    testWidgets("shows the server's figures for the debt chosen, and the pool target's", (
      tester,
    ) async {
      await open(
        tester,
        limits: (month, exclude) => [
          limitJson(
            null,
            '1200.0000',
            targetDebtId: 'deb-0001',
            targetName: 'Visa',
            figures: figuresJson('1500.0000', '25.5000', '300.0000', '25.5000'),
          ),
          limitJson('deb-0002', '700.0000', figures: figuresJson('800.0000', '0.0000', '100.0000')),
        ],
      );

      expect(find.text('Visa in August 2026, before this extra'), findsOneWidget);
      for (final said in [
        'Owed at the start of the month',
        r'$1,500.00',
        r'+ $25.50',
        r'− $300.00',
        'Your other planned extras',
        r'− $25.50',
        'Still owed',
        r'$1,200.00',
      ]) {
        expect(find.text(said), findsOneWidget, reason: said);
      }

      await tapVisible(tester, find.textContaining('Let the plan decide ('));
      await tapVisible(tester, find.text('Car loan').last);

      expect(find.text('Car loan in August 2026, before this extra'), findsOneWidget);
      expect(find.text(r'$700.00'), findsOneWidget);
      // No other planned extras: that line is left out.
      expect(find.text('Your other planned extras'), findsNothing);
    });

    testWidgets('shows no breakdown from a server that sends no figures', (tester) async {
      await open(tester);

      expect(find.byKey(const ValueKey('planned-extra-figures')), findsNothing);
    });

    testWidgets('names the debt chosen, with what clears it', (tester) async {
      await open(tester);

      await tapVisible(tester, find.textContaining('Let the plan decide ('));
      await tapVisible(tester, find.text('Car loan').last);

      expect(find.text(r'At most $800.00: that clears Car loan that month.'), findsOneWidget);
    });

    testWidgets('an amount over the maximum is refused in words, and Save is off', (tester) async {
      final p = await open(tester);

      await type(tester, 'Amount', '1500.01');
      await tester.pumpAndSettle();

      expect(
        find.text(r"That's more than is owed in August 2026. Plan at most $1,500.00."),
        findsOneWidget,
      );
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save')).onPressed,
        isNull,
      );
      expect(p.writes, isEmpty);
    });

    testWidgets('the maximum itself is allowed', (tester) async {
      final p = await open(tester);

      await type(tester, 'Amount', '1500');
      await tester.pumpAndSettle();
      await p.tap('Save');

      expect(shape.writes.single.body, {'month': '2026-08', 'amount': '1500'});
    });

    testWidgets("the server's 422 is said at the amount, with its maximum", (tester) async {
      final p = await open(tester);
      // The phone thinks it is fine; the server knows better.
      shape.refuse = (
        status: 422,
        code: 'planned-extra-over-balance',
        params: {'field': 'amount', 'maximum': '1100.0000', 'month': '2026-08'},
      );

      await type(tester, 'Amount', '1400');
      await p.tap('Save');
      await tester.pumpAndSettle();

      expect(
        find.text(r"That's more than is owed in August 2026. Plan at most $1,100.00."),
        findsOneWidget,
      );
      expect(find.text('Add a planned extra payment'), findsOneWidget);
      // Typing again clears the refusal.
      await type(tester, 'Amount', '1000');
      await tester.pumpAndSettle();
      expect(find.textContaining('Plan at most'), findsNothing);
    });

    testWidgets('behaves as before on a server without limits', (tester) async {
      await open(tester, withLimits: false);

      expect(find.textContaining('At most'), findsNothing);
      await type(tester, 'Amount', '999999');
      await tester.pumpAndSettle();
      expect(find.textContaining('Plan at most'), findsNothing);
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save')).onPressed,
        isNotNull,
      );
    });
  });
}

Future<ProviderContainer> _container(
  WidgetTester tester, {
  required PlannedExtrasShape shape,
}) async {
  await Plans.open(
    tester,
    file: 'bills',
    prepare: (s) => s.plannedExtras = shape.answer,
    on: (p) async {},
  );
  final element = tester.element(find.byType(Scaffold).first);
  return ProviderScope.containerOf(element);
}
