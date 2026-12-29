import 'package:budget_owl/core/json/json.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../goldens/plans_golden_helpers.dart' show settlePreview;
import '../../support/debt_history_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/planned_extras_shape.dart';
import '../plans_harness.dart';
import '../recorded.dart';

/// Planned extra payments and Pay extra (#68, ADR-0057) through the widget tree: the debt's
/// Payments tab, the Budget page, the plan and the log-a-payment sheet. The plan, the debts and
/// the budget are recorded from the real API; `/api/debt-plan/planned-extras` is a hand-written
/// shape (`planned_extras_shape.dart`), so a server a release behind (404) is what a test that
/// sets none gets, and what every other screen's test already sees.
void main() {
  late PlannedExtrasShape shape;

  void withExtras(FixtureServer s, {List<Map<String, Object?>>? rows}) {
    shape = PlannedExtrasShape(rows ?? demoPlannedExtras());
    s.plannedExtras = shape.answer;
  }

  /// The Payments tab of the Visa, the debt on rung 1.
  Future<Plans> payments(
    WidgetTester tester, {
    void Function(FixtureServer server)? prepare,
    String state = 'plans',
    String who = 'owner',
  }) async {
    final p = await Plans.open(
      tester,
      file: 'debt',
      state: state,
      who: who,
      prepare: prepare ?? withExtras,
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
      },
    );
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await p.tap('Payments');
    return p;
  }

  /// Answers the previews and the payment itself by hand: Pay extra's amounts are not ones the
  /// recording logged, and what matters here is the body the phone sent.
  void answerPayments(FixtureServer s) {
    s.intercept = (method, uri, body) {
      if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments/preview') {
        return (status: 404, body: {'code': 'not-found'});
      }
      if (method == 'POST' && uri.path == '/api/debts/deb-0001/payments') {
        final sent = body! as Map<String, Object?>;
        return (
          status: 201,
          body: {
            'id': 'pay-new',
            'debtId': 'deb-0001',
            'paidDate': sent['paidDate'],
            'currency': 'USD',
            'amount': '${sent['amount']}.0000',
            'interest': '0.0000',
            'principal': '${sent['amount']}.0000',
            'balanceAfter': '5000.0000',
            'provenance': 'USER_LOGGED',
            'transactionId': null,
            'billOccurrenceId': null,
            'paidFromAccountId': null,
            'note': null,
            'plannedExtraId': sent['plannedExtraId'],
            'plannedExtraPart': sent['plannedExtraPart'] == null
                ? null
                : '${sent['plannedExtraPart']}.0000',
            'version': 0,
          },
        );
      }
      return null;
    };
  }

  /// Taps the control a screen reader would name [label].
  Future<void> tapLabelled(WidgetTester tester, String label) async {
    final control = find.bySemanticsLabel(label);
    await revealIn(tester, control);
    await tester.tap(control);
    await settle(tester);
  }

  Finder text(String value) => find.text(value, skipOffstage: false);

  Future<void> type(WidgetTester tester, String label, String value) async {
    final field = find.widgetWithText(TextFormField, label);
    await revealIn(tester, field);
    await tester.enterText(field, value);
    await tester.pump();
  }

  String fieldText(WidgetTester tester, String label) =>
      tester.widget<TextFormField>(find.widgetWithText(TextFormField, label)).controller!.text;

  group('the Planned extra payments card', () {
    testWidgets("lists the debt's own rows, this month and later first, then history", (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await payments(tester);

      expect(
        p.server.served.where((s) => s.startsWith('GET /api/debt-plan/planned-extras?')),
        isNotEmpty,
      );
      expect(
        p.server.served.firstWhere((s) => s.startsWith('GET /api/debt-plan/planned-extras?')),
        contains('debtId=deb-0001'),
      );
      expect(text('Planned extra payments'), findsOneWidget);
      expect(text(r'Paid $200.00 of $500.00'), findsOneWidget);
      expect(text('Tax refund'), findsOneWidget);
      expect(text('Not paid yet'), findsOneWidget);
      // A month that has passed is history, and says so.
      expect(text('Paid'), findsOneWidget);
      expect(text('A month that has passed'), findsOneWidget);
      // The order: this month, later, then the past.
      double top(String t) => tester.getTopLeft(find.text(t)).dy;
      expect(top(r'Paid $200.00 of $500.00'), lessThan(top('Not paid yet')));
      expect(top('Not paid yet'), lessThan(top('A month that has passed')));
      // Each control is named for its month.
      expect(find.bySemanticsLabel('Edit the planned extra for August 2026'), findsOneWidget);
      expect(find.bySemanticsLabel('Edit the planned extra for December 2026'), findsOneWidget);
      expect(find.bySemanticsLabel('Edit the planned extra for June 2026'), findsNothing);
      expect(find.bySemanticsLabel('Delete the planned extra for June 2026'), findsOneWidget);
      // A past row is deletable and never editable: two Edit buttons, three Delete.
      expect(find.widgetWithText(OutlinedButton, 'Edit', skipOffstage: false), findsNWidgets(2));
      expect(find.widgetWithText(OutlinedButton, 'Delete', skipOffstage: false), findsNWidgets(3));
      handle.dispose();
    });

    testWidgets('adds a row for this debt in the month chosen, and says what it did', (
      tester,
    ) async {
      final p = await payments(tester);

      await p.tap('Add a planned extra');
      await type(tester, 'Amount', '1500');
      await type(tester, 'Note', 'Bonus');
      await p.tap('Save');

      expect(p.writes, ['POST /api/debt-plan/planned-extras']);
      expect(shape.writes.single.body, {
        'debtId': 'deb-0001',
        'month': '2026-08',
        'amount': '1500',
        'note': 'Bonus',
      });
      expect(
        find.text('Planned extra added. The plan now counts it for that month.'),
        findsOneWidget,
      );
      // The page read again, and the new row is on it.
      expect(text('Bonus'), findsOneWidget);
    });

    testWidgets('an amount that is not above zero is refused before anything is sent', (
      tester,
    ) async {
      final p = await payments(tester);

      await p.tap('Add a planned extra');
      await type(tester, 'Amount', '0');
      await p.tap('Save');

      expect(find.textContaining('Enter an amount using digits and a dot'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets('changes only what changed, with the version that was read', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await payments(tester);

      await tapLabelled(tester, 'Edit the planned extra for December 2026');
      expect(fieldText(tester, 'Amount'), '2000');
      await type(tester, 'Amount', '2500');
      await p.tap('Save');

      expect(shape.writes.single.method, 'PATCH');
      expect(shape.writes.single.id, 'pex-3');
      expect(shape.writes.single.body, {'version': 0, 'amount': '2500'});
      expect(find.text('Planned extra saved.'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('a change of nothing sends nothing', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await payments(tester);

      await tapLabelled(tester, 'Edit the planned extra for December 2026');
      await p.tap('Save');

      expect(p.writes, isEmpty);
      handle.dispose();
    });

    testWidgets("a row with payments counted toward it says so, and the server's reason is shown", (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await payments(tester);

      await tapLabelled(tester, 'Edit the planned extra for August 2026');
      expect(find.textContaining('Payments count toward this'), findsOneWidget);
      expect(find.textContaining(r'$200.00 is already paid toward this'), findsOneWidget);
      shape.refuse = (
        status: 422,
        code: 'planned-extra-has-payments',
        params: {'reason': 'below-paid'},
      );
      await type(tester, 'Amount', '100');
      await p.tap('Save');

      expect(
        find.text(
          "Payments are counted toward this planned extra, so it can't be less than what is paid.",
        ),
        findsOneWidget,
      );
      // The sheet stays open on the refusal, with what was typed.
      expect(fieldText(tester, 'Amount'), '100');
      handle.dispose();
    });

    testWidgets('a past month is refused in the server\'s words, never "something went wrong"', (
      tester,
    ) async {
      final p = await payments(tester);

      await p.tap('Add a planned extra');
      shape.refuse = (status: 422, code: 'planned-extra-month-past', params: <String, Object?>{});
      await type(tester, 'Amount', '10');
      await p.tap('Save');

      expect(find.text('A planned extra has to be for this month or a later one.'), findsOneWidget);
    });

    testWidgets('deletes after asking, a past row too', (tester) async {
      final handle = tester.ensureSemantics();
      await payments(tester);

      await tapLabelled(tester, 'Delete the planned extra for June 2026');
      expect(find.text('Delete this planned extra?'), findsOneWidget);
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(shape.writes.single.method, 'DELETE');
      expect(shape.writes.single.id, 'pex-1');
      expect(
        find.text('Planned extra deleted. Payments counted toward it stay, unlinked.'),
        findsOneWidget,
      );
      expect(text('June 2026'), findsNothing);
      handle.dispose();
    });

    testWidgets('a VIEWER reads every row and has no control', (tester) async {
      final p = await payments(tester, state: 'viewer', who: 'viewer');

      expect(text('Planned extra payments'), findsOneWidget);
      expect(text('December 2026'), findsOneWidget);
      for (final control in ['Add a planned extra', 'Edit', 'Delete', 'Pay extra']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(p.writes, isEmpty);
    });

    testWidgets('a server a release behind has no card, and the page still works', (tester) async {
      final p = await payments(tester, prepare: (_) {});

      expect(text('Planned extra payments'), findsNothing);
      expect(text('Log a payment'), findsWidgets);
      expect(p.writes, isEmpty);
    });
  });

  group('Pay extra and the link', () {
    Future<Plans> detail(WidgetTester tester, {List<Map<String, Object?>>? rows}) async {
      final p = await Plans.open(
        tester,
        file: 'debt',
        prepare: (s) {
          withExtras(s, rows: rows);
          answerPayments(s);
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );
      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
      return p;
    }

    testWidgets("is titled for the debt, and starts from what is left of this month's row", (
      tester,
    ) async {
      final p = await detail(tester);

      await p.tap('Pay extra');
      await settlePreview(tester);

      expect(find.text('Pay extra on Visa'), findsOneWidget);
      expect(fieldText(tester, 'Amount paid'), '300');
      expect(find.text("Counts toward August 2026's planned extra"), findsOneWidget);
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isTrue);
      expect(fieldText(tester, 'How much of this payment counts toward it'), '300');
      // Neither one-tap amount of the regular payment is offered.
      expect(find.textContaining('Use '), findsNothing);

      await p.tap('Record it');

      expect(shape.writes, isEmpty, reason: "the link is the payment's, not a planned-extra write");
      final sent = p.server.handBodies.last! as Map<String, Object?>;
      expect(sent['amount'], '300');
      expect(sent['plannedExtraId'], 'pex-2');
      expect(sent['plannedExtraPart'], '300');
    });

    testWidgets('Pay extra offers "Take it out of {account}" too, ticked, once one is chosen', (
      tester,
    ) async {
      final p = await detail(tester);

      await p.tap('Pay extra');
      await settlePreview(tester);
      await tapVisible(tester, find.text('Not tracked here'));
      await tapVisible(tester, find.textContaining('Everyday Checking').last);
      expect(find.text('Take it out of Everyday Checking'), findsOneWidget);
      await p.tap('Record it');

      final sent = p.server.handBodies.last! as Map<String, Object?>;
      expect(sent['recordTransaction'], isTrue);
      expect(sent['paidFromAccountId'], isNotNull);
    });

    testWidgets('the part follows the amount, capped at the payment, until it is edited', (
      tester,
    ) async {
      final p = await detail(tester);

      await p.tap('Pay extra');
      await type(tester, 'Amount paid', '120.50');
      expect(fieldText(tester, 'How much of this payment counts toward it'), '120.5');
      await type(tester, 'How much of this payment counts toward it', '100');
      await type(tester, 'Amount paid', '250');
      expect(fieldText(tester, 'How much of this payment counts toward it'), '100');
      await settlePreview(tester);
      await p.tap('Record it');

      final sent = p.server.handBodies.last! as Map<String, Object?>;
      expect(sent['amount'], '250');
      expect(sent['plannedExtraPart'], '100');
    });

    testWidgets('with no planned extra this month it is blank — never the regular payment', (
      tester,
    ) async {
      final p = await detail(tester, rows: [demoPlannedExtras().last]);

      await p.tap('Pay extra');
      await settlePreview(tester);

      expect(find.text('Pay extra on Visa'), findsOneWidget);
      expect(fieldText(tester, 'Amount paid'), '');
      expect(find.byType(CheckboxListTile), findsNothing);
      await type(tester, 'Amount paid', '75');
      await settlePreview(tester);
      await p.tap('Record it');

      final sent = p.server.handBodies.last! as Map<String, Object?>;
      expect(sent.containsKey('plannedExtraId'), isFalse);
      expect(sent.containsKey('plannedExtraPart'), isFalse);
    });

    testWidgets('a link the household turns off is not sent', (tester) async {
      final p = await detail(tester);

      await p.tap('Pay extra');
      await tapVisible(tester, find.byType(CheckboxListTile));
      expect(find.text('How much of this payment counts toward it'), findsNothing);
      await settlePreview(tester);
      await p.tap('Record it');

      final sent = p.server.handBodies.last! as Map<String, Object?>;
      expect(sent['amount'], '300');
      expect(sent.containsKey('plannedExtraId'), isFalse);
    });

    testWidgets('a plain Log a payment offers the link and leaves it off', (tester) async {
      final p = await detail(tester);

      await p.tap('Log a payment');
      await settlePreview(tester);

      expect(find.text('Log a payment to Visa'), findsWidgets);
      expect(fieldText(tester, 'Amount paid'), '445');
      expect(find.text("Counts toward August 2026's planned extra"), findsOneWidget);
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isFalse);
      expect(find.text('How much of this payment counts toward it'), findsNothing);
    });

    testWidgets("a server's refusal of the link is said in its reason", (tester) async {
      final p = await detail(tester);

      await p.tap('Pay extra');
      await settlePreview(tester);
      p.server.intercept = (method, uri, body) {
        if (method == 'POST' && uri.path.endsWith('/payments')) {
          return (
            status: 422,
            body: {
              'code': 'planned-extra-link-invalid',
              'params': {'reason': 'exceeds-planned-extra'},
            },
          );
        }
        return (status: 404, body: {'code': 'not-found'});
      };
      await p.tap('Record it');

      expect(find.text('That is more than is left of the planned extra.'), findsOneWidget);
    });

    testWidgets('is hidden from a VIEWER', (tester) async {
      final viewer = await payments(tester, state: 'viewer', who: 'viewer');
      expect(find.text('Pay extra', skipOffstage: false), findsNothing);
      expect(viewer.writes, isEmpty);
    });

    testWidgets("on a debt read from its card's ledger is Pay extra, never Log a payment (#172)", (
      tester,
    ) async {
      final p = await Plans.open(
        tester,
        file: 'debt',
        prepare: (s) {
          withExtras(s);
          s.transform = (path, body) {
            if (path != '/api/debts/deb-0001' || body is! Map) return null;
            final debt = (body as JsonMap)['debt']! as JsonMap;
            return {
              ...body,
              'debt': {...debt, 'balanceFromAccount': true},
            };
          };
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );
      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));

      // Pay extra opens Pay a card for the card (#172); a card is never logged as a debt payment.
      expect(find.text('Pay extra'), findsOneWidget);
      expect(find.text('Log a payment'), findsNothing);
      expect(p.writes, isEmpty);
    });
  });

  group('the debt plan', () {
    /// The plan with this month's part-paid row, December's, and one that no debt can take.
    Object? withUpcoming(String path, Object? body) {
      if (path != '/api/debt-plan' || body is! Map) return null;
      return {
        ...(body as JsonMap),
        'plannedExtras': [
          plannedExtraJson(
            id: 'pex-2',
            month: '2026-08',
            amount: '500.0000',
            paid: '200.0000',
            remaining: '300.0000',
          ),
          plannedExtraJson(
            id: 'pex-4',
            month: '2026-12',
            amount: '2000.0000',
            debtId: null,
            debtName: null,
            target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          ),
          plannedExtraJson(
            id: 'pex-5',
            month: '2027-01',
            amount: '40.0000',
            debtId: null,
            debtName: null,
            target: {'debtId': null, 'name': null, 'reason': 'no-rung'},
            notNeeded: true,
          ),
        ],
      };
    }

    Future<Plans> plan(
      WidgetTester tester, {
      String state = 'plans',
      String who = 'owner',
      bool history = false,
    }) => Plans.open(
      tester,
      file: 'debt',
      state: state,
      who: who,
      prepare: (s) {
        s.transform = withUpcoming;
        if (history) {
          final base = planHistoryShape();
          s.planHistory = (range) {
            final answer = base(range);
            final body = Map<String, Object?>.of(answer.body! as JsonMap);
            final paid = [for (final m in body['paidByMonth']! as List<Object?>) m! as JsonMap];
            body['paidByMonth'] = [
              for (var i = 0; i < paid.length; i++)
                if (i == paid.length - 1) {...paid[i], 'plannedExtra': '250.0000'} else paid[i],
            ];
            return (status: answer.status, body: body);
          };
        }
        withExtras(s);
        answerPayments(s);
      },
      on: (p) async {
        await p.tap('More');
        await p.tap('Debt plan');
      },
    );

    testWidgets('lists the planned extras in their own card', (tester) async {
      await plan(tester);

      expect(text('Planned extras'), findsOneWidget);
      expect(text(r'$500.00 to Visa'), findsOneWidget);
      expect(text(r'Planned for August 2026 · $200.00 of $500.00 paid'), findsOneWidget);
      expect(
        text(r"When a $300.00 payment reaches Visa, Nightjar Budget asks if it's this one."),
        findsOneWidget,
      );
      expect(text('Let the plan decide (Visa in December 2026)'), findsOneWidget);
      expect(text('Let the plan decide'), findsOneWidget);
      expect(text('Not needed'), findsOneWidget);
      expect(text('No debt is left to take it, so the plan does not count it.'), findsOneWidget);
    });

    testWidgets("says which part of a month's payments was a planned extra", (tester) async {
      await plan(tester, history: true);
      await tapVisible(tester, find.text('More about this plan', skipOffstage: false));

      expect(find.textContaining(r'of which planned extra $250.00'), findsOneWidget);
    });

    testWidgets('Pay extra on a row opens the form titled for that debt', (tester) async {
      final p = await plan(tester);

      await p.press('Pay extra');
      await settlePreview(tester);

      expect(find.text('Pay extra on Visa'), findsOneWidget);
      expect(fieldText(tester, 'Amount paid'), '300');
    });

    testWidgets('a VIEWER has no Pay extra on any row', (tester) async {
      final p = await plan(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Pay extra', skipOffstage: false), findsNothing);
      expect(p.writes, isEmpty);
    });

    testWidgets('a VIEWER has no Edit or Delete on an upcoming row (#124)', (tester) async {
      final p = await plan(tester, state: 'viewer', who: 'viewer');

      expect(text('Planned extras'), findsOneWidget);
      for (final control in ['Change', 'Delete', "I've paid it", 'Plan one']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(p.writes, isEmpty);
    });

    testWidgets('every row has Change and Delete, named for its month (#124)', (tester) async {
      final handle = tester.ensureSemantics();
      await plan(tester);

      expect(find.bySemanticsLabel('Change the planned extra for August 2026'), findsOne);
      expect(find.bySemanticsLabel('Change the planned extra for December 2026'), findsOne);
      expect(find.bySemanticsLabel('Delete the planned extra for January 2027'), findsOne);
      handle.dispose();
    });

    testWidgets('Edit opens the sheet filled in, a debt-less row on Let the plan decide', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      await plan(tester);

      await tapLabelled(tester, 'Change the planned extra for December 2026');

      expect(find.text('Change a planned extra payment'), findsOneWidget);
      expect(fieldText(tester, 'Amount'), '2000');
      expect(find.textContaining('Let the plan decide ('), findsWidgets);
      handle.dispose();
    });

    testWidgets('Edit saves a changed amount, with the version, and the plan re-reads', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await plan(tester);
      final reads = p.server.served.where((s) => s == 'GET /api/debt-plan').length;

      await tapLabelled(tester, 'Change the planned extra for August 2026');
      expect(fieldText(tester, 'Amount'), '500');
      await type(tester, 'Amount', '600');
      await p.tap('Save');

      expect(shape.writes.single.method, 'PATCH');
      expect(shape.writes.single.id, 'pex-2');
      expect(shape.writes.single.body, {'version': 0, 'amount': '600'});
      expect(find.text('Planned extra saved.'), findsOneWidget);
      expect(p.server.served.where((s) => s == 'GET /api/debt-plan').length, greaterThan(reads));
      handle.dispose();
    });

    testWidgets('Delete asks first, then deletes a debt-less row and says so', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await plan(tester);

      await tapLabelled(tester, 'Delete the planned extra for December 2026');
      expect(find.text('Delete this planned extra?'), findsOneWidget);
      expect(shape.writes, isEmpty);
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(shape.writes.single.method, 'DELETE');
      expect(shape.writes.single.id, 'pex-4');
      expect(
        find.text('Planned extra deleted. Payments counted toward it stay, unlinked.'),
        findsOneWidget,
      );
      expect(p.writes, ['DELETE /api/debt-plan/planned-extras/pex-4']);
      handle.dispose();
    });

    testWidgets("a refused delete is said in the server's words, and nothing is lost", (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      await plan(tester);

      shape.refuse = (status: 409, code: 'planned-extra-has-payments', params: <String, Object?>{});
      await tapLabelled(tester, 'Delete the planned extra for August 2026');
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(
        find.textContaining("Payments are counted toward this planned extra, so it can't"),
        findsOneWidget,
      );
      expect(text('Planned extras'), findsOneWidget);
      handle.dispose();
    });

    testWidgets("I've paid it on this month's extra opens Pay extra on its debt", (tester) async {
      final handle = tester.ensureSemantics();
      final p = await plan(tester);

      await tapLabelled(tester, r"I've paid it: $500.00 to Visa");
      await settlePreview(tester);

      expect(find.text('Pay extra on Visa'), findsOneWidget);
      // Only the sheet's preview of the split: nothing is recorded until the form is sent.
      expect(p.writes.where((write) => !write.endsWith('/preview')), isEmpty);
      handle.dispose();
    });

    testWidgets(
      "I've paid it counts toward the row it was tapped on, not the month's first (#186)",
      (tester) async {
        final handle = tester.ensureSemantics();
        final p = await Plans.open(
          tester,
          file: 'debt',
          prepare: (s) {
            // A second extra for Visa this month, on the plan and in the rows Pay extra reads.
            final bonus = plannedExtraJson(id: 'pex-6', month: '2026-08', amount: '60.0000');
            s.transform = (path, body) {
              final plan = withUpcoming(path, body) as JsonMap?;
              if (plan == null) return null;
              return {
                ...plan,
                'plannedExtras': [...plan['plannedExtras']! as List<Object?>, bonus],
              };
            };
            withExtras(s, rows: [...demoPlannedExtras(), bonus]);
            answerPayments(s);
          },
          on: (p) async {
            await p.tap('More');
            await p.tap('Debt plan');
          },
        );

        await tapLabelled(tester, r"I've paid it: $60.00 to Visa");
        await settlePreview(tester);
        expect(fieldText(tester, 'Amount paid'), '60');
        await p.tap('Record it');

        final sent = p.server.handBodies.last! as Map<String, Object?>;
        expect(sent['plannedExtraId'], 'pex-6');
        expect(sent['plannedExtraPart'], '60');
        handle.dispose();
      },
    );
  });

  group('the schedule', () {
    testWidgets('shows a planned extra only in the months that have one', (tester) async {
      final p = await Plans.open(
        tester,
        file: 'debt',
        prepare: (s) {
          withExtras(s);
          s.transform = (path, body) {
            if (path != '/api/debts/deb-0001/schedule' || body is! Map) return null;
            final years = [
              for (final y in (body as JsonMap)['years']! as List<Object?>) y! as JsonMap,
            ];
            final first = years.first;
            final months = [for (final m in first['months']! as List<Object?>) m! as JsonMap];
            months[1] = {...months[1], 'plannedExtra': '2000.0000'};
            return {
              ...body,
              'years': [
                {...first, 'months': months},
                ...years.skip(1),
              ],
            };
          };
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );
      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
      await p.tap('Schedule');
      await p.tap('Show the schedule');
      await tapVisible(tester, find.textContaining('2026: paid ').first);

      expect(find.text(r'Planned extra: $2,000.00', skipOffstage: false), findsOneWidget);
    });
  });

  group('the Budget page', () {
    const summary = '/api/periods/2026-08/summary';

    /// The month's breakdown with a Visa row and a *Let the plan decide* row nobody can take.
    Object? withRows(String path, Object? body) {
      if (path != summary || body is! Map) return null;
      final breakdown = Map<String, Object?>.of((body as JsonMap)['breakdown']! as JsonMap);
      final debt = Map<String, Object?>.of(breakdown['debtPayments']! as JsonMap);
      debt['plannedExtras'] = [
        {
          'id': 'pex-2',
          'debtId': 'deb-0001',
          'debtName': 'Visa',
          'target': {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          'amount': '500.0000',
          'counted': '500.0000',
        },
        {
          'id': 'pex-5',
          'debtId': null,
          'debtName': null,
          'target': {'debtId': null, 'name': null, 'reason': 'no-rung'},
          'amount': '40.0000',
          'counted': '0.0000',
        },
      ];
      breakdown['debtPayments'] = debt;
      return {...body, 'breakdown': breakdown};
    }

    final debts = Recorded('debt').answer('plans', '/api/debts?includeArchived=false');

    /// The debts list is the debt screens' recording; the budget's own has none.
    HistoryAnswer? answerDebts(String method, Uri uri, Object? body) {
      if (method == 'POST' && uri.path == '/api/debt-plan/planned-extras') return null;
      if (method == 'GET' && uri.path == '/api/debts') return (status: 200, body: debts);
      return null;
    }

    Future<Plans> budget(
      WidgetTester tester, {
      String state = 'plans',
      String who = 'owner',
      Object? Function(String path, Object? body)? transform,
    }) => Plans.open(
      tester,
      file: 'bills',
      state: state,
      who: who,
      prepare: (s) {
        withExtras(s);
        s
          ..intercept = answerDebts
          ..transform = transform ?? withRows;
      },
      on: (p) async {
        await p.openBills();
      },
    );

    testWidgets('lists each planned extra as its own row, at what the plan counts', (tester) async {
      final p = await budget(tester);

      await p.tap('Debt payments');

      expect(text('Planned extra: Visa'), findsOneWidget);
      expect(text('Planned extra: let the plan decide'), findsOneWidget);
      expect(text('No debt can take it, so it is not counted.'), findsOneWidget);
      expect(text(r'$500.00'), findsWidgets);
    });

    testWidgets('adds one for the month on screen, Let the plan decide first', (tester) async {
      final p = await budget(tester);

      await p.tap('Add a planned extra debt payment');
      expect(find.text('Add a planned extra payment'), findsOneWidget);
      expect(find.text('For August 2026.'), findsOneWidget);
      expect(find.textContaining('Let the plan decide ('), findsOneWidget);
      await type(tester, 'Amount', '2000');
      await p.tap('Save');

      expect(shape.writes.single.method, 'POST');
      expect(shape.writes.single.body, {'month': '2026-08', 'amount': '2000'});
      expect(
        find.text('Planned extra added. The plan now counts it for that month.'),
        findsOneWidget,
      );
    });

    testWidgets('names a debt when the household chooses one', (tester) async {
      final p = await budget(tester);

      await p.tap('Add a planned extra debt payment');
      await tapVisible(tester, find.textContaining('Let the plan decide ('));
      await tapVisible(tester, find.text('Visa').last);
      await type(tester, 'Amount', '75.50');
      await p.tap('Save');

      expect(shape.writes.single.body, {
        'debtId': 'deb-0001',
        'month': '2026-08',
        'amount': '75.50',
      });
    });

    /// Both Budget rows exist on the server too: the second is *Let the plan decide*, no debt.
    void bothRows(FixtureServer s) => withExtras(
      s,
      rows: [
        ...demoPlannedExtras(),
        plannedExtraJson(
          id: 'pex-5',
          month: '2026-08',
          amount: '40.0000',
          debtId: null,
          debtName: null,
          note: 'Spare',
          target: {'debtId': null, 'name': null, 'reason': 'no-rung'},
        ),
      ],
    );

    Future<Plans> budgetWithRows(WidgetTester tester) => Plans.open(
      tester,
      file: 'bills',
      prepare: (s) {
        bothRows(s);
        s
          ..intercept = answerDebts
          ..transform = withRows;
      },
      on: (p) async {
        await p.openBills();
        await p.tap('Debt payments');
      },
    );

    testWidgets('each row has Edit and Delete, named for its debt and month (#124)', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      await budgetWithRows(tester);

      expect(find.bySemanticsLabel('Edit the planned extra for Visa in August 2026'), findsOne);
      expect(
        find.bySemanticsLabel('Edit the planned extra for Let the plan decide in August 2026'),
        findsOne,
      );
      expect(
        find.bySemanticsLabel('Delete the planned extra for Let the plan decide in August 2026'),
        findsOne,
      );
      handle.dispose();
    });

    testWidgets('Edit on a debt-less row reads the whole row, and opens it filled in', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await budgetWithRows(tester);

      await tapLabelled(tester, 'Edit the planned extra for Let the plan decide in August 2026');

      // The breakdown row has no note or version: the list call supplied them.
      expect(
        p.server.served.where((s) => s.startsWith('GET /api/debt-plan/planned-extras?')),
        contains(predicate<String>((s) => s.contains('month=2026-08'))),
      );
      expect(find.text('Change a planned extra payment'), findsOneWidget);
      expect(fieldText(tester, 'Amount'), '40');
      expect(fieldText(tester, 'Note'), 'Spare');
      expect(find.textContaining('Let the plan decide ('), findsWidgets);
      await type(tester, 'Amount', '45');
      await p.tap('Save');

      expect(shape.writes.single.method, 'PATCH');
      expect(shape.writes.single.id, 'pex-5');
      expect(shape.writes.single.body, {'version': 0, 'amount': '45'});
      expect(find.text('Planned extra saved.'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('Edit on a row with payments says it is pinned', (tester) async {
      final handle = tester.ensureSemantics();
      await budgetWithRows(tester);

      await tapLabelled(tester, 'Edit the planned extra for Visa in August 2026');

      expect(find.textContaining('Payments count toward this'), findsOneWidget);
      expect(fieldText(tester, 'Amount'), '500');
      handle.dispose();
    });

    testWidgets('Delete asks first, deletes, and the Budget re-reads (#124)', (tester) async {
      final handle = tester.ensureSemantics();
      final p = await budgetWithRows(tester);
      final reads = p.server.served.where((s) => s.startsWith('GET $summary')).length;

      await tapLabelled(tester, 'Delete the planned extra for Let the plan decide in August 2026');
      expect(find.text('Delete this planned extra?'), findsOneWidget);
      expect(shape.writes, isEmpty);
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(shape.writes.single.method, 'DELETE');
      expect(shape.writes.single.id, 'pex-5');
      expect(
        find.text('Planned extra deleted. Payments counted toward it stay, unlinked.'),
        findsOneWidget,
      );
      expect(p.server.served.where((s) => s.startsWith('GET $summary')).length, greaterThan(reads));
      handle.dispose();
    });

    testWidgets('cancelling the confirm deletes nothing', (tester) async {
      final handle = tester.ensureSemantics();
      await budgetWithRows(tester);

      await tapLabelled(tester, 'Delete the planned extra for Visa in August 2026');
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Cancel')),
      );

      expect(shape.writes, isEmpty);
      handle.dispose();
    });

    testWidgets("a delete the server refuses is said in the server's words", (tester) async {
      final handle = tester.ensureSemantics();
      await budgetWithRows(tester);

      shape.refuse = (status: 409, code: 'planned-extra-has-payments', params: <String, Object?>{});
      await tapLabelled(tester, 'Delete the planned extra for Visa in August 2026');
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(
        find.textContaining("Payments are counted toward this planned extra, so it can't"),
        findsOneWidget,
      );
      handle.dispose();
    });

    testWidgets('a VIEWER has no Edit or Delete on a Budget row (#124)', (tester) async {
      final p = await budget(tester, state: 'viewer', who: 'viewer');
      await p.tap('Debt payments');

      expect(text('Planned extra: Visa'), findsOneWidget);
      for (final control in ['Edit', 'Delete']) {
        expect(
          find.widgetWithText(OutlinedButton, control, skipOffstage: false),
          findsNothing,
          reason: control,
        );
      }
      expect(p.writes, isEmpty);
    });

    testWidgets('a VIEWER is offered nothing', (tester) async {
      final p = await budget(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Add a planned extra debt payment', skipOffstage: false), findsNothing);
      expect(p.writes, isEmpty);
    });

    testWidgets('a server a release behind sends no list, so there is nothing to add to', (
      tester,
    ) async {
      final p = await budget(
        tester,
        transform: (path, body) {
          if (path != summary || body is! Map) return null;
          final breakdown = Map<String, Object?>.of((body as JsonMap)['breakdown']! as JsonMap);
          final debt = Map<String, Object?>.of(breakdown['debtPayments']! as JsonMap)
            ..remove('plannedExtras');
          return {
            ...body,
            'breakdown': {...breakdown, 'debtPayments': debt},
          };
        },
      );

      expect(find.text('Add a planned extra debt payment', skipOffstage: false), findsNothing);
      await p.tap('Debt payments');
      expect(find.textContaining('Planned extra:'), findsNothing);
    });
  });
}
