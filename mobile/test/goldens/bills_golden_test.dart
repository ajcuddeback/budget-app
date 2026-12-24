import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/one_time_shape.dart';
import '../support/rules_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Bills & income, rendered from `bills.generated.json` (MobilePlansFixtureIT): the page in every
/// variant, its states, and its sheets. `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<void> _openBills(WidgetTester tester) => tapText(tester, 'Budget');

Future<TestPhone> billsPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'bills', open: _openBills, state: state, who: who);

final List<Scenario> scenarios = [
  const Scenario('bills', everyWay, billsPhone),

  // #98: "Looks like a bill", with one steady charge answered by hand (`rules_shape.dart`).
  Scenario('bills-suggestions', everyWay, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans');
    RulesServer().on(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openBills(tester);
    await scrollTo(tester, 'Looks like a bill');
    return phone;
  }),

  Scenario('bills-income', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Income');
    return phone;
  }),

  Scenario('bills-list', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Your bills');
    return phone;
  }),

  Scenario('bills-weekly', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Gym');
    return phone;
  }),

  Scenario('bills-retired-and-owed', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Retired bills');
    return phone;
  }),

  // An end date (#85): Gym ends next summer and says so; Electricity ended in July, so August
  // lists it under Ended bills with Edit and no Restore.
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
    await tapVisible(tester, below(tester, find.text('Edit'), 'Ended Jul 31, 2026'));
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -300));
    await settle(tester);
    return phone;
  }),

  Scenario('bills-paid-fold', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await revealIn(tester, find.textContaining('Paid ('));
    return phone;
  }),

  Scenario('bills-owed', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Owed');
    return phone;
  }),

  Scenario('bills-empty', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'empty');
    await scrollTo(tester, 'Income');
    return phone;
  }),

  Scenario('bills-viewer', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'viewer', who: 'viewer');
    await scrollTo(tester, 'Your bills');
    return phone;
  }),

  Scenario('bills-offline-stale', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('bills-error', bothThemes, (tester, v) {
    return errorPhone(tester, v, file: 'bills', beforeOpen: (_) async {}, open: _openBills);
  }),

  Scenario('bills-next-month', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, find.byTooltip('Next month'));
    return phone;
  }),

  Scenario('bills-correct-this', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await tapVisible(tester, find.textContaining('Paid ('));
    await scrollTo(tester, 'Phone');
    await tapVisible(tester, below(tester, find.text('Correct this'), 'Phone'));
    return phone;
  }),

  Scenario('bills-paid-other-amount', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Aug 17, 2026');
    await tapVisible(tester, below(tester, find.text('Correct this'), 'Aug 17, 2026'));
    await tapText(tester, 'Paid a different amount…');
    return phone;
  }),

  Scenario('bills-paid-from', [light, dark, large], (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'paid-from');
    await tapVisible(tester, find.textContaining('Paid ('));
    await scrollTo(tester, 'Phone');
    return phone;
  }),

  Scenario('bills-irregular-record', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Window cleaner');
    await tapVisible(tester, find.byTooltip('Actions for Window cleaner'));
    await tapText(tester, 'Record a payment');
    return phone;
  }),

  Scenario('bill-add', everyWay, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Your bills');
    await tapText(tester, 'Add a bill');
    return phone;
  }),

  Scenario('bill-edit-varies', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Electricity');
    await tapVisible(tester, find.byTooltip('Actions for Electricity'));
    await tapText(tester, 'Edit');
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -500));
    await settle(tester);
    return phone;
  }),

  Scenario('income-edit-fortnightly', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Salary');
    await tapVisible(tester, find.byTooltip('Actions for Salary'));
    await tapText(tester, 'Edit');
    return phone;
  }),

  Scenario('income-add-hourly', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Income');
    await tapText(tester, 'Add an income source');
    await tapText(tester, 'Hourly');
    return phone;
  }),

  Scenario('bills-paycheck-received', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v, state: 'paycheck-received');
    await scrollTo(tester, 'Salary');
    return phone;
  }),

  // Received, with "Add to {account}" ticked (#87): the account, and the choice not to.
  Scenario('bills-paycheck-receive-sheet', bothThemes, (tester, v) async {
    final phone = await billsPhone(tester, v);
    await scrollTo(tester, 'Salary');
    await tapVisible(
      tester,
      below(tester, find.widgetWithText(FilledButton, 'Received'), 'Salary'),
    );
    return phone;
  }),

  // A received row whose deposit was recorded reads "In {account}" (#87).
  Scenario('bills-paycheck-recorded', bothThemes, (tester, v) async {
    final phone = await signedInPhone(tester, v, file: 'bills', state: 'plans');
    (phone.server as FixtureServer).transform = (path, body) {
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
    await _openBills(tester);
    await scrollTo(tester, 'Salary');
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
    await scrollTo(tester, 'Your bills');
    await tapText(tester, 'Add a bill');
    await tapVisible(tester, find.text('Every month').last);
    await tapVisible(tester, find.text('One time').last);
    return phone;
  }),

  Scenario('income-add-one-time', [light, dark, large], (tester, v) async {
    final phone = await _oneTimePhone(tester, v);
    await scrollTo(tester, 'Income');
    await tapText(tester, 'Add an income source');
    await tapVisible(tester, find.text('Every month').last);
    await tapVisible(tester, find.text('One time').last);
    return phone;
  }),
];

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
