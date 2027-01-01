import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../features/bills_finders.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import '../support/overdue_week.dart';
import '../support/plan_link_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart' show below;

final AppLocalizationsEn _l = AppLocalizationsEn();

/// Attaching a recorded transaction to a bill or paycheck (#112): the question card, linked and
/// unlinked, on the ledger and on Bills; and what #115 added: the entry form's "Pays a bill" field,
/// "Already recorded?", and Mark paid that records or links. The plan-link routes are hand-written ([PlanLinkShape]);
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
      billCandidate(suggested: true, suggestedBy: 'NAME_MATCH', expected: '4.5000'),
    ]),
  },
);

/// The owner's case (0.10.2): the deposit is more than its paycheck planned, and another paycheck
/// was marked received by hand with a deposit of its own, which one more stays (edited).
PlanLinkShape _incomeShape() => PlanLinkShape(
  candidates: {
    northwind: incomeQuestion(
      northwind,
      [incomeCandidate(planned: '3000.0000', amountDifference: '200.0000')],
      received: [
        receivedPaycheck(name: 'Bonus', payDate: '2026-08-03', received: '3200.0000'),
        receivedPaycheck(
          sourceId: 'inc-0002',
          name: 'Consulting',
          payDate: '2026-07-30',
          received: '3150.0000',
          notReplaceable: 'EDITED',
        ),
      ],
    ),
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

Future<TestPhone> _form(
  WidgetTester tester,
  Variant v,
  PlanLinkShape shape, {
  bool open = false,
  bool save = false,
}) async {
  final phone = await _ledger(tester, v, shape);
  // Add spending opens on the account the ledger is filtered to.
  await filterAccount(tester, 'Everyday Checking •4417');
  await addSpending(tester);
  await tester.enterText(find.widgetWithText(TextFormField, 'How much?'), '92.15');
  await tester.enterText(find.widgetWithText(TextFormField, 'Where?'), 'Corner Kitchen');
  await tester.pump(const Duration(seconds: 1));
  await settle(tester);
  final scrollable = find
      .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
      .last;
  Future<void> reveal(Finder f) async {
    await tester.scrollUntilVisible(f, 200, scrollable: scrollable, maxScrolls: 30);
    await tester.ensureVisible(f);
    await tester.pumpAndSettle();
  }

  if (open) {
    await reveal(find.text('Pays a bill'));
    await tester.tap(find.text('Pays a bill'));
    await settle(tester);
  } else {
    await reveal(find.text('Pays a bill'));
  }
  if (save) {
    await reveal(find.widgetWithText(FilledButton, 'Save'));
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await settle(tester);
  }
  return phone;
}

PlanLinkShape _formShape({List<Map<String, Object?>>? duplicates}) =>
    PlanLinkShape(answerSaves: true)
      ..duplicates = duplicates
      ..form = formQuestion(
        bills: [
          billCandidate(suggested: true, suggestedBy: 'NAME_MATCH', debtName: 'Car loan'),
          billCandidate(
            billId: 'bil-0004',
            name: 'Internet',
            dueDate: '2026-08-25',
            expected: '64.0000',
            amountMatches: false,
          ),
          billCandidate(
            billId: 'bil-0001',
            name: 'Rent',
            dueDate: '2026-08-01',
            expected: '1450.0000',
            paidWithoutTransaction: true,
          ),
        ],
      );

Future<TestPhone> _bills(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  PlanLinkShape? shape,
  void Function(FixtureServer server)? prepare,
}) async {
  final server = FixtureServer.load('bills', state: state);
  (shape ?? PlanLinkShape(answerPuts: true)).on(server);
  prepare?.call(server);
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await openBillsTab(tester);
  return phone;
}

Future<TestPhone> _overdue(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('check-in', state: 'draft');
  answerOverdueWeek(server, PlanLinkShape(), []);
  final phone = TestPhone(server: server)
    ..signedIn('owner')
    ..now = DateTime.utc(2026, 8, 21, 12);
  await pumpPhone(tester, v, phone);
  await tester.tap(find.text('More'));
  await settle(tester);
  await tester.tap(find.text('Check-in'));
  await settle(tester);
  return phone;
}

final List<Scenario> scenarios = [
  // The question for an existing row, with every tag and both prompts (rule, debt).
  Scenario('plan-link-question', everyWay, (tester, v) async {
    final phone = await _ledger(tester, v, _question());
    await openRow(tester, 'Greenfield Market');
    await inSheet(tester, _l.transactions_panel_match);
    await tester.pumpAndSettle();
    return phone;
  }),

  Scenario('plan-link-income', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, _question());
    await openRow(tester, 'Northwind Systems');
    await inSheet(tester, _l.transactions_panel_matchIncome);
    await tester.pumpAndSettle();
    return phone;
  }),

  // 0.10.2: the deposit's detail sheet names the nearest paycheck, under "Match to a paycheck".
  Scenario('plan-link-income-line', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, _incomeShape());
    await openRow(tester, 'Northwind Systems');
    await tester.pumpAndSettle();
    return phone;
  }),

  // 0.10.2: a deposit larger than planned, chosen: the tag and what linking counts; and a paycheck
  // marked received by hand that this deposit can replace, beside one whose deposit stays.
  Scenario('plan-link-income-differs', bothThemes, (tester, v) async {
    final phone = await _ledger(tester, v, _incomeShape());
    await openRow(tester, 'Northwind Systems');
    await inSheet(tester, _l.transactions_panel_matchIncome);
    await tapVisible(tester, find.textContaining('Northwind Systems ·').first);
    await tester.pumpAndSettle();
    return phone;
  }),

  // 0.10.2: nothing near the date, with the way forward.
  Scenario('plan-link-income-none', bothThemes, (tester, v) async {
    final phone = await _ledger(
      tester,
      v,
      PlanLinkShape(candidates: {northwind: incomeQuestion(northwind, [])}),
    );
    await openRow(tester, 'Northwind Systems');
    await inSheet(tester, _l.transactions_panel_matchIncome);
    await tester.pumpAndSettle();
    return phone;
  }),

  // A row a bill counts: the chip on the ledger.
  Scenario('plan-link-chips', [light, dark, large], (tester, v) async {
    final phone = await _ledger(tester, v, _question(), linked: true);
    final chip = find.text(_l.transactions_chip_received('Northwind Systems'));
    await revealIn(tester, chip);
    // Mid-screen, clear of the Add spending button.
    await Scrollable.ensureVisible(tester.element(chip), alignment: 0.5);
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
    await openRow(tester, 'Greenfield Market');
    await inSheet(tester, _l.transactions_panel_match);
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
    await openBillsTab(tester);
    await tapVisible(tester, more('Electricity').first);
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
    await openBillsTab(tester);
    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    await tapVisible(tester, more('Car payment').first);
    await tapVisible(tester, find.text('Use a transaction already recorded'));
    return phone;
  }),

  // The entry form's "Pays a bill": collapsed, pre-filled with the server's suggestion (by name),
  // and the reason as its hint.
  Scenario('pays-a-bill-suggestion', everyWay, (tester, v) => _form(tester, v, _formShape())),

  // Nothing due near the date: the field stays, off, and says so.
  Scenario(
    'pays-a-bill-none',
    bothThemes,
    (tester, v) => _form(tester, v, PlanLinkShape(answerSaves: true)..form = formQuestion()),
  ),

  // Opened on the pre-filled bill: every candidate with its tags, "remember this payee" and the
  // debt option.
  Scenario('pays-a-bill-open', [
    light,
    dark,
    large,
  ], (tester, v) => _form(tester, v, _formShape(), open: true)),

  // "Already recorded?" before a new save.
  Scenario(
    'already-recorded',
    [light, dark, large, rtl],
    (tester, v) => _form(
      tester,
      v,
      _formShape(
        duplicates: [
          duplicateRow(),
          duplicateRow(id: 'b', date: '2026-08-21'),
        ],
      ),
      save: true,
    ),
  ),

  // Mark paid on Budget with no account to record from: how was it paid?
  Scenario('mark-paid-sheet', everyWay, (tester, v) async {
    final phone = await _bills(tester, v);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    return phone;
  }),

  // A payment already recorded (#115): offered first, chosen, so one tap links it.
  Scenario('mark-paid-recorded', everyWay, (tester, v) async {
    final phone = await _bills(
      tester,
      v,
      shape: PlanLinkShape(
        answerPuts: true,
        pickerRows: [
          pick(
            'txn-a',
            payee: 'Metro Power',
            date: '2026-08-19',
            amount: '-92.1500',
            daysFromDue: 1,
            suggestedBy: 'RULE_MATCH',
          ),
        ],
      ),
    );
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    return phone;
  }),

  // A bill that pays a debt (#127): the box, ticked, beneath Paid from.
  Scenario('mark-paid-debt-sheet', everyWay, (tester, v) async {
    final phone = await _bills(tester, v);
    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Car payment'));
    // Pick the account, so the box reads as it does once the payment can be recorded: ticked.
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining('Everyday Checking').last);
    await settle(tester);
    return phone;
  }),

  // Cash only: no spending account, so it says to add one.
  Scenario('mark-paid-no-account', bothThemes, (tester, v) async {
    final phone = await _bills(
      tester,
      v,
      prepare: (server) => server.transform = (path, body) {
        if (path == '/api/accounts' && body is Map<String, Object?>) {
          return {...body, 'content': <Object?>[], 'totalElements': 0};
        }
        return null;
      },
    );
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Electricity'));
    return phone;
  }),

  // A bill marked paid with nothing behind it: said plainly on the row, with a way to link one in
  // its More.
  Scenario('paid-no-transaction', [light, dark, large], (tester, v) async {
    final phone = await _bills(tester, v);
    await tapVisible(tester, more('Phone').first);
    expect(find.text('Link a transaction'), findsOneWidget);
    return phone;
  }),

  // A paycheck received: where the deposit goes, and the way to use one already recorded.
  Scenario('receive-paycheck', bothThemes, (tester, v) async {
    final phone = await _bills(tester, v, state: 'unmapped');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Salary'),
    );
    return phone;
  }),

  // A deposit already recorded (#115): offered first, chosen, so one confirm links it.
  Scenario('receive-paycheck-recorded', [light, dark, large], (tester, v) async {
    final phone = await _bills(
      tester,
      v,
      state: 'unmapped',
      shape: PlanLinkShape(answerPuts: true)
        ..depositRows = [
          pick(
            'dep-a',
            payee: 'Salary',
            date: '2026-08-14',
            amount: '1850.0000',
            suggestedBy: 'NAME_MATCH',
          ),
        ],
    );
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Salary'),
    );
    return phone;
  }),

  Scenario('receive-paycheck-no-account', bothThemes, (tester, v) async {
    final phone = await _bills(tester, v, state: 'unmapped');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Freelance'),
    );
    return phone;
  }),

  // No account and no deposit to use either: Received is off, and it says to record one first.
  Scenario('receive-paycheck-no-deposit', bothThemes, (tester, v) async {
    final phone = await _bills(
      tester,
      v,
      state: 'unmapped',
      shape: PlanLinkShape(answerPuts: true)..depositRows = <Map<String, Object?>>[],
    );
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Freelance'),
    );
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Use a deposit already recorded'));
    return phone;
  }),

  // The weekly check-in's Mark paid on an overdue bill: how was it paid?
  Scenario('check-in-paid-sheet', bothThemes, (tester, v) async {
    final phone = await _overdue(tester, v);
    await tapVisible(tester, find.text('Mark paid').first);
    return phone;
  }),

  // …and the choice shown once it is saved, read back from the answer.
  Scenario('check-in-paid-saved', bothThemes, (tester, v) async {
    final phone = await _overdue(tester, v);
    await tapVisible(tester, find.text('Mark paid').first);
    await tapVisible(tester, find.byType(DropdownButtonFormField<String>).first);
    await tester.tap(find.textContaining('Northbank').last);
    await settle(tester);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Mark paid'));
    return phone;
  }),
];
