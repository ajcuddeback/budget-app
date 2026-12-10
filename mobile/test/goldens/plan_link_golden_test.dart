import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/plan_link_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart' show below;

/// Attaching a recorded transaction to a bill or paycheck (#112): the question card, linked and
/// unlinked, on the ledger and on Bills. The plan-link routes are hand-written ([PlanLinkShape]);
/// the ledger and the bills are the recordings. `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

const greenfield = 'row-2026-08-20-acc-0001-out-92.15';
const northwind = 'row-2026-08-01-acc-0001-in-3200';
const recorded = 'row-2026-08-20-acc-0001-out-4.5';

PlanLinkShape _question() => PlanLinkShape(
  candidates: {
    greenfield: billQuestion(greenfield, [
      billCandidate(
        suggested: true,
        suggestedBy: 'RULE_MATCH',
        overdue: true,
        amountMatches: false,
        debtName: 'Car loan',
      ),
      billCandidate(
        billId: 'bil-0004',
        name: 'Internet',
        dueDate: '2026-08-25',
        expected: '64.0000',
      ),
    ]),
    northwind: incomeQuestion(northwind, [incomeCandidate(suggested: true)]),
    recorded: billQuestion(recorded, [
      billCandidate(suggested: true, suggestedBy: 'AMOUNT_MATCH', expected: '4.5000'),
    ]),
  },
);

Future<TestPhone> _ledger(
  WidgetTester tester,
  Variant v,
  PlanLinkShape shape, {
  bool linked = false,
}) async {
  final server = FixtureServer.load('demo', state: 'demo');
  shape.on(server);
  if (linked) {
    server.transform = (path, body) {
      if (path != '/api/transactions' || body is! Map<String, Object?>) return null;
      for (final row in (body['content']! as List<Object?>).cast<Map<String, Object?>>()) {
        if (row['id'] == greenfield) {
          row['bill'] = {'billId': 'bil-0003', 'name': 'Electricity', 'dueDate': '2026-08-18'};
        }
        if (row['id'] == northwind) {
          row['income'] = {
            'incomeSourceId': 'inc-0001',
            'name': 'Northwind Systems',
            'payDate': '2026-08-01',
          };
        }
      }
      return body;
    };
  }
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await openTab(tester, 'Transactions');
  return phone;
}

final List<Scenario> scenarios = [
  // The question for an existing row, with every tag and both prompts (rule, debt).
  Scenario('plan-link-question', everyWay, (tester, v) async {
    final phone = await _ledger(tester, v, _question());
    await tapVisible(tester, find.text('Greenfield Market').first);
    await tapVisible(tester, find.text('Link to a bill'));
    await tester.pumpAndSettle();
    return phone;
  }),

  // Right after recording: an inline card above the ledger, never a modal.
  Scenario('plan-link-after-record', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, _question());
    await tester.ensureVisible(find.text('Everyday Checking •4417'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Everyday Checking •4417'));
    await settle(tester);
    await tester.tap(find.text('Record a transaction'));
    await settle(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '4.50');
    await tester.enterText(find.widgetWithText(TextFormField, 'Who it was with'), 'Corner Kitchen');
    await tester.pump(const Duration(milliseconds: 400));
    await settle(tester);
    await tapVisible(tester, find.byType(DropdownButtonFormField<String?>).first);
    await settle(tester);
    await tester.tap(find.text('Eating Out').last);
    await settle(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    await settle(tester);
    return phone;
  }),

  Scenario('plan-link-income', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, _question());
    await tapVisible(tester, find.text('Northwind Systems').first);
    await tapVisible(tester, find.text('Link to a paycheck'));
    await tester.pumpAndSettle();
    return phone;
  }),

  // A row a bill counts: the chip on the ledger.
  Scenario('plan-link-chips', [light, dark, large], (tester, v) async {
    final phone = await _ledger(tester, v, _question(), linked: true);
    await revealIn(tester, find.text('Paycheck: Northwind Systems'));
    await tester.drag(
      find.byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down).last,
      const Offset(0, 260),
    );
    await settle(tester);
    return phone;
  }),

  // What it counts as, with Unlink.
  Scenario('plan-link-linked', [light, dark, large], (tester, v) async {
    final phone = await _ledger(
      tester,
      v,
      PlanLinkShape(candidates: {greenfield: noQuestion(greenfield, 'ALREADY_PLANNED')}),
      linked: true,
    );
    await tapVisible(tester, find.text('Greenfield Market').first);
    await tapVisible(tester, find.text('See bill link'));
    await tester.pumpAndSettle();
    return phone;
  }),

  // Bills: "Use a transaction already recorded", with the cut-at-50 note and a debt bill.
  Scenario('bills-use-transaction', everyWay, (tester, v) async {
    final shape = PlanLinkShape(
      pickerRows: [
        pick(
          'txn-a',
          payee: 'Metro Power',
          date: '2026-08-15',
          amount: '-128.3000',
          daysFromDue: -3,
        ),
        pick(
          'txn-b',
          payee: 'Metro Power',
          date: '2026-08-19',
          amount: '-92.1500',
          accountId: 'acc-0003',
          accountName: 'Travel Card',
          daysFromDue: 1,
        ),
      ],
      pickerTruncated: true,
    );
    final server = FixtureServer.load('bills', state: 'plans');
    shape.on(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Budget');
    await tapVisible(tester, below(tester, find.text('Correct this'), 'Electricity'));
    await tapVisible(tester, find.text('Use a transaction already recorded'));
    return phone;
  }),

  Scenario('bills-use-transaction-debt', bothThemes, (tester, v) async {
    final shape = PlanLinkShape(
      pickerRows: [
        pick(
          'txn-c',
          payee: 'Lakeside Credit',
          date: '2026-09-04',
          amount: '-412.0000',
          daysFromDue: -1,
        ),
      ],
    );
    final server = FixtureServer.load('bills', state: 'plans');
    shape.on(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Budget');
    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    await tapVisible(tester, below(tester, find.text('Correct this'), 'Car payment'));
    await tapVisible(tester, find.text('Use a transaction already recorded'));
    return phone;
  }),
];
