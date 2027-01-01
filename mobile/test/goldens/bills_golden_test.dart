import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../features/bills_finders.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/one_time_shape.dart';
import '../support/rules_shape.dart';
import '../support/save_up_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Bills & income as the redesign's tab (bills-and-income.md, *Redesign (A)*), rendered from
/// `bills.generated.json` (MobilePlansFixtureIT): each section in every variant, the per-row More,
/// the states (empty, viewer, stale, a whole-page and a one-section failure) and the sheets.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<void> _openBills(WidgetTester tester) => openBillsTab(tester);

Future<TestPhone> billsPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'bills', open: _openBills, state: state, who: who);

/// Scrolls until the last [text] on the page (a section's heading, not the tile that shares its
/// words) is at the top of the view.
Future<void> scrollToLast(WidgetTester tester, String text) async {
  await revealIn(tester, find.text(text).last);
  await tester.drag(find.byType(Scrollable).last, const Offset(0, 120));
  await settle(tester);
  await revealIn(tester, find.text(text).last);
}

final List<Scenario> scenarios = [
  // The top of the tab: the month, the three tiles, and the first rows of Still to pay.
  const Scenario('bills', everyWay, billsPhone),

  // Still to pay: overdue first, then by date, each with Mark paid and More.
  Scenario('bills-still-to-pay', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollToLast(tester, 'Still to pay');
    return phone;
  }),

  // Paid: the latest three, and Show all for the fourth.
  Scenario('bills-paid', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Paid');
    return phone;
  }),

  Scenario('bills-paid-all', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, find.text('Show all 4'));
    await scrollTo(tester, 'Paid');
    return phone;
  }),

  // Not due this month: Gym's skipped week, a yearly bill, an irregular one, and the retired.
  Scenario('bills-not-due', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Not due this month');
    return phone;
  }),

  // Coming in: each paycheck by date with Mark received; the retired source folded away.
  Scenario('bills-coming-in', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollToLast(tester, 'Coming in');
    return phone;
  }),

  // #98: "Looks like a bill", the shared inbox card, with one steady charge (`rules_shape.dart`).
  Scenario('bills-suggestions', everyWay, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    RulesServer().on(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openBills(tester);
    await scrollTo(tester, 'Looks like a bill');
    return phone;
  }),

  // What's left and the cards that explain it, under one quiet heading.
  Scenario('bills-adds-up', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'How the month adds up');
    return phone;
  }),

  Scenario('bills-owed', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Owed');
    return phone;
  }),

  // A due row's More: the bill's facts, every correction, and the bill's own controls.
  Scenario('bills-more', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Electricity'));
    return phone;
  }),

  // A paid row's More: who recorded it, when, and Mark as due and Forget.
  Scenario('bills-more-paid', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Phone'));
    return phone;
  }),

  // A paycheck's More: the source's facts, Expected this month among them, and its controls.
  Scenario('bills-more-income', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Salary').first);
    return phone;
  }),

  // A VIEWER: every figure and fact, no Add, Mark paid, Mark received or answers.
  Scenario('bills-viewer', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'viewer', who: 'viewer');
    await scrollToLast(tester, 'Still to pay');
    return phone;
  }),

  Scenario('bills-viewer-more', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'viewer', who: 'viewer');
    await tapVisible(tester, more('Electricity'));
    return phone;
  }),

  Scenario('bills-empty', everyWay, (tester, v) => billsPhone(tester, v, state: 'empty')),

  Scenario('bills-offline-stale', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),

  // Nothing could be read at all: one true message and Try again.
  Scenario('bills-error', bothThemes, (tester, v) {
    return errorPhone(tester, v, file: 'bills', beforeOpen: (_) async {}, open: _openBills);
  }),

  // Only the income read fails: its section says so with its own Try again; the rest stays.
  Scenario('bills-section-error', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans')
      ..intercept = (method, uri, body) => method == 'GET' && uri.path == '/api/income'
          ? (status: 500, body: <String, Object?>{'status': 500, 'code': 'internal-error'})
          : null;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openBills(tester);
    await scrollTo(tester, 'Not due this month');
    return phone;
  }),

  Scenario('bills-next-month', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, find.byTooltip('Next month'));
    return phone;
  }),

  // An end date (#85): Gym ends next summer and says so in its More; Electricity ended in July,
  // so August lists it under Ended bills with Edit and no Restore.
  Scenario('bills-ended', everyWay, (tester, v) async {
    final phone = await _endsPhone(tester, v);
    await _openBills(tester);
    await scrollTo(tester, 'Ended bills');
    return phone;
  }),

  Scenario('bill-edit-ends-on', bothThemes, (tester, v) async {
    final phone = await _endsPhone(tester, v);
    await _openBills(tester);
    await scrollTo(tester, 'Ended bills');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Edit').first);
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -300));
    await settle(tester);
    return phone;
  }),

  Scenario('bills-paid-other-amount', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Gym').first);
    await tapText(tester, 'Paid a different amount…');
    return phone;
  }),

  Scenario('bills-paid-from', [light, dark, large], (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'paid-from');
    await scrollTo(tester, 'Paid');
    return phone;
  }),

  // An irregular bill's Mark paid (#210) asks for the date, the amount and the account.
  Scenario('bills-irregular-record', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    final row = find.byKey(const ValueKey('no-date-bil-0008'));
    await revealIn(tester, row);
    await tapVisible(tester, find.descendant(of: row, matching: find.text('Mark paid')));
    return phone;
  }),

  Scenario('bill-add', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapText(tester, 'Add a bill');
    return phone;
  }),

  Scenario('bill-edit-varies', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Electricity'));
    await tapText(tester, 'Edit');
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -500));
    await settle(tester);
    return phone;
  }),

  Scenario('income-edit-fortnightly', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, more('Salary').first);
    await tapText(tester, 'Edit the whole schedule');
    return phone;
  }),

  // A paycheck that plans its own figure (a dated change of pay): its More says that date's
  // planned amount, and Change the planned amount opens on it, not the source's usual one.
  Scenario('bills-paycheck-own-plan', bothThemes, (tester, v) async {
    final phone = await _ownPlanPhone(tester, v);
    await tapVisible(tester, more('Salary').first);
    return phone;
  }),

  Scenario('bills-paycheck-planned-sheet', bothThemes, (tester, v) async {
    final phone = await _ownPlanPhone(tester, v);
    await tapVisible(tester, more('Salary').first);
    await tapText(tester, 'Change the planned amount');
    return phone;
  }),

  // A received one: what arrived and what was planned, and the change opens on what arrived.
  Scenario('bills-paycheck-change-received', bothThemes, (tester, v) async {
    final phone = await _ownPlanPhone(tester, v, receivedAmount: '2099.9800');
    await tapVisible(tester, more('Salary').first);
    // Below the facts: the sheet builds its choices as they scroll in.
    await tester.scrollUntilVisible(
      find.text('Change the amount received'),
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tapText(tester, 'Change the amount received');
    return phone;
  }),

  Scenario('income-add-hourly', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add'));
    await tapText(tester, 'Hourly');
    return phone;
  }),

  Scenario('bills-paycheck-received', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'paycheck-received');
    await scrollToLast(tester, 'Coming in');
    return phone;
  }),

  // Received, with where the deposit goes (#87).
  Scenario('bills-paycheck-receive-sheet', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollToLast(tester, 'Coming in');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Mark received'), 'Salary'),
    );
    return phone;
  }),

  // A received row whose deposit was recorded reads "In {account}" in its More (#87).
  // The answer is changed before the app starts, or Home's read of the month is what shows.
  Scenario('bills-paycheck-recorded', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans')
      ..transform = (path, body) {
        if (!path.startsWith('/api/income') || body is! Map<String, Object?>) return null;
        final content = body['content'];
        if (content is! List<Object?>) return null;
        for (final source in content.whereType<Map<String, Object?>>().where(
          (s) => s['id'] == 'inc-0001',
        )) {
          ((source['paychecks']! as List<Object?>).first! as Map<String, Object?>)
            ..['received'] = true
            ..['receivedAmount'] = '1850.0000'
            ..['transactionId'] = 'txn-1'
            ..['recordedTransaction'] = true;
        }
        return body;
      };
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await _openBills(tester);
    await tapVisible(tester, more('Salary').first);
    return phone;
  }),

  // One-time income and bills (#104): the page with one of each, and the two sheets with One time.
  Scenario('bills-one-time', [light, dark, large], (tester, v) async {
    final phone = await _oneTimePhone(tester, v);
    await scrollTo(tester, 'Tax refund · Aug 14, 2026');
    return phone;
  }),

  // Two one-time sources with the same name (#129): the date is what tells them apart.
  Scenario('bills-income-same-name', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    serveReleases(server, const ['0.7.0', '0.6.0']);
    server.transform = withSameNamedBonuses;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openBills(tester);
    await scrollTo(tester, 'Bonus · Aug 3, 2026');
    return phone;
  }),

  Scenario('bills-one-time-bill', [light, dark, large], (tester, v) async {
    final phone = await _oneTimePhone(tester, v);
    await revealIn(tester, find.text('Car registration'));
    return phone;
  }),

  Scenario('bill-add-one-time', [light, dark, large], (tester, v) async {
    final phone = await _oneTimePhone(tester, v);
    await tapText(tester, 'Add a bill');
    await tapVisible(tester, find.text('Every month').last);
    await tapVisible(tester, find.text('One time').last);
    return phone;
  }),

  Scenario('income-add-one-time', [light, dark, large], (tester, v) async {
    final phone = await _oneTimePhone(tester, v);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add'));
    await tapVisible(tester, find.text('Every month').last);
    await tapVisible(tester, find.text('One time').last);
    return phone;
  }),

  // Every few months (#210): the bill sheet with "Every [3] months" and First due.
  Scenario('bill-add-every-few-months', [light, dark, large], (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    serveReleases(server, const ['0.12.0', '0.11.0']);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openBills(tester);
    await tapText(tester, 'Add a bill');
    await tapVisible(tester, find.text('Every month').last);
    await tapVisible(tester, find.text('Every few months').last);
    return phone;
  }),

  // An irregular bill with the bills to pay (#210): "No set date · Not counted until paid", and
  // Mark paid, under the dated rows.
  // #212: Saving up, one short line per bill with Set aside, behind, and done.
  Scenario('bills-saving-up', everyWay, (tester, v) async {
    final phone = await _savingPhone(tester, v);
    await scrollTo(tester, 'Saving up');
    return phone;
  }),

  Scenario('bills-saving-up-behind', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v, figures: {'behind': '40.0000'});
    await scrollTo(tester, 'Saving up');
    return phone;
  }),

  Scenario('bills-set-aside', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v);
    await revealIn(tester, find.text('Saving up'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Set aside'));
    return phone;
  }),

  Scenario('bills-mark-paid-move', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v, due: true);
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Car insurance'));
    await revealIn(tester, find.textContaining('Also move'));
    return phone;
  }),

  // N8: the bank's transfer from savings the move back would link, on Mark paid and a paid row.
  Scenario('bills-mark-paid-link', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v, due: true, transfer: bankTransfer());
    await tapVisible(tester, below(tester, find.text('Mark paid'), 'Car insurance'));
    await revealIn(tester, find.textContaining("Link the bank's transfer"));
    return phone;
  }),

  Scenario('bills-paid-link', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v, paid: true, transfer: bankTransfer());
    await revealIn(tester, find.widgetWithText(OutlinedButton, "Link the bank's transfer"));
    // The row the action belongs to, above it, in view too.
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 200));
    await settle(tester);
    return phone;
  }),

  Scenario('bills-save-up-switch', bothThemes, (tester, v) async {
    final phone = await _savingPhone(tester, v);
    await tapVisible(tester, more('Car insurance'));
    await tapVisible(tester, find.text('Edit').last);
    await tester.scrollUntilVisible(
      find.text('Save up for it'),
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
      maxScrolls: 30,
    );
    await tester.drag(find.text('Save up for it'), const Offset(0, -200));
    await settle(tester);
    return phone;
  }),

  Scenario('bills-irregular', [light, dark], (tester, v) async {
    final phone = await billsPhone(tester, v);
    await revealIn(tester, find.text('Window cleaner').first);
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 240));
    await settle(tester);
    return phone;
  }),
];

/// A server that offers Save up for it, with Car insurance saving into Emergency Fund (#212).
Future<TestPhone> _savingPhone(
  WidgetTester tester,
  Variant v, {
  Map<String, Object?> figures = const {},
  bool due = false,
  bool paid = false,
  Map<String, Object?>? transfer,
}) async {
  final phone = TestPhone(
    server: FixtureServer.load('bills', state: 'plans')
      ..transform = withSavingUp(figures: figures, due: due, paid: paid, transfer: transfer),
  )..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await _openBills(tester);
  return phone;
}

/// A server that has One time: its release notes say so, and the month lists one of each.
Future<TestPhone> _oneTimePhone(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('bills', state: 'plans');
  serveReleases(server, const ['0.7.0', '0.6.0']);
  server.transform = withOneTimeItems;
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await _openBills(tester);
  return phone;
}

/// Signed in to a server whose bills carry [_withEnds] from the first read: Home reads the month's
/// bills too, and a transform set after it would leave the cached copy without them.
Future<TestPhone> _endsPhone(WidgetTester tester, Variant v) {
  final phone = TestPhone(
    server: FixtureServer.load('bills', state: 'plans')..transform = _withEnds,
  )..signedIn('owner');
  return pumpPhone(tester, v, phone);
}

/// Gym ends on 30 June 2027; Electricity ended on 31 July 2026, with nothing in August.
Object? _withEnds(String path, Object? body) {
  if (path == '/api/bills' && body is Map<String, Object?>) {
    final bills = body['content'];
    if (bills is List<Object?>) {
      for (final bill in bills.cast<Map<String, Object?>>()) {
        if (bill['name'] == 'Gym') {
          bill['endDate'] = '2027-06-30';
          bill['ended'] = false;
        }
        if (bill['name'] == 'Electricity') {
          bill['endDate'] = '2026-07-31';
          bill['ended'] = true;
          bill['occurrences'] = <Object?>[];
        }
      }
    }
  }
  return body;
}

/// Bills with Salary's Aug 14 paycheck planning $2,100 against the source's usual $1,850, received
/// for [receivedAmount] (its deposit recorded) when given.
///
/// The answer is changed before the app starts: Home reads the month's income first, and the
/// Budget tab shows what that read cached.
Future<TestPhone> _ownPlanPhone(WidgetTester tester, Variant v, {String? receivedAmount}) async {
  final server = FixtureServer.load('bills', state: 'plans')
    ..transform = (path, body) {
      if (!path.startsWith('/api/income') || body is! Map<String, Object?>) return null;
      final content = body['content'];
      if (content is! List<Object?>) return null;
      for (final source in content.whereType<Map<String, Object?>>().where(
        (s) => s['id'] == 'inc-0001',
      )) {
        final first = (source['paychecks']! as List<Object?>).first! as Map<String, Object?>;
        first['plannedAmount'] = '2100.0000';
        if (receivedAmount != null) {
          first
            ..['received'] = true
            ..['receivedAmount'] = receivedAmount
            ..['transactionId'] = 'txn-1'
            ..['recordedTransaction'] = true;
        }
      }
      return body;
    };
  final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
  await _openBills(tester);
  return phone;
}
