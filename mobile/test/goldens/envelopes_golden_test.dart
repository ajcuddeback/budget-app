import 'package:budget_owl/features/envelopes/presentation/budget_cards.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/budget_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import 'golden_harness.dart';

/// Budget, This month (More → Envelopes), from `envelopes.generated.json` (MobileAccountsFixtureIT):
/// light and dark, right-to-left and text 2.0 for the screen, the whole page at phone and tablet
/// width, the fresh month, and its `VIEWER`, offline-stale and error states. `tools/mobile-check.sh`
/// renders them; **read them**.
void main() => runGoldens(scenarios);

const List<Variant> _sheet = [light, dark, large];

/// The whole page, top to bottom, so every card is seen: a phone, and a tablet held upright.
const List<Variant> _wholePage = [
  Variant('phone', size: Size(390, 2600)),
  Variant('phone-dark', dark: true, size: Size(390, 2600)),
  Variant('tablet', size: Size(820, 1900)),
  Variant('tablet-dark', dark: true, size: Size(820, 1900)),
  large,
];

/// A month planned with bills, debts and goals, and its bills: Bills & income's recording of the
/// `plans` household's August (MobilePlansFixtureIT), served for the envelopes household's August so
/// the Still free bar and Bills this month are seen with something in them. Both bodies are
/// recordings; only which household they are shown beside is chosen here.
void _plannedMonth(FixtureServer server) {
  final summary = fixtureBody('bills', state: 'plans', path: '/api/periods/2026-08/summary');
  final bills = fixtureBody(
    'bills',
    state: 'plans',
    path: '/api/bills?period=2026-08&includeInactive=true',
  );
  server.intercept = (method, uri, body) => method != 'GET'
      ? null
      : uri.path == '/api/periods/2026-08/summary'
      ? (status: 200, body: summary)
      : uri.path == '/api/bills' && uri.queryParameters['period'] == '2026-08'
      ? (status: 200, body: bills)
      : null;
}

/// September, a month with no envelopes yet and August's four to repeat. Its summary is not
/// recorded: October's, which is as empty, is served under September's name, so the Still free
/// card reads as a fresh month's would rather than as a failed read.
void _freshMonth(FixtureServer server) {
  final october =
      fixtureBody('envelopes', state: 'envelopes', path: '/api/periods/2026-10/summary')!
          as Map<String, Object?>;
  server.intercept = (method, uri, body) =>
      method == 'GET' && uri.path == '/api/periods/2026-09/summary'
      ? (status: 200, body: {...october, 'period': '2026-09'})
      : null;
  answerUnrecordedMonths(server);
}

Future<TestPhone> _envelopes(
  WidgetTester tester,
  Variant v, {
  String state = 'envelopes',
  String who = 'owner',
  void Function(FixtureServer server)? arrange,
}) async {
  final server = FixtureServer.load('envelopes', state: state);
  arrange?.call(server);
  final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn(who));
  await openTab(tester, 'Budget');
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('envelopes', everyWay, _envelopes),

  const Scenario('budget-page', _wholePage, _envelopes),

  Scenario(
    'budget-planned',
    _wholePage,
    (tester, v) => _envelopes(tester, v, arrange: _plannedMonth),
  ),

  Scenario('budget-how', bothThemes, (tester, v) async {
    final phone = await _envelopes(tester, v, arrange: _plannedMonth);
    await tapText(tester, 'How is this worked out?');
    await revealIn(tester, find.text('How is this worked out?'));
    return phone;
  }),

  Scenario('budget-fresh', _wholePage, (tester, v) async {
    final phone = await _envelopes(tester, v, arrange: _freshMonth);
    await tester.tap(find.byTooltip('Next month'));
    await settle(tester);
    return phone;
  }),

  Scenario('envelopes-log', [light, dark, large], (tester, v) async {
    final phone = await _envelopes(tester, v);
    await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));
    return phone;
  }),

  Scenario('envelopes-viewer', bothThemes, (tester, v) {
    return _envelopes(tester, v, state: 'envelopes-viewer', who: 'viewer');
  }),

  Scenario('envelopes-archived', bothThemes, (tester, v) async {
    final phone = await _envelopes(tester, v);
    await tapText(tester, 'Show 1 archived');
    await revealIn(tester, find.text('Holiday'));
    return phone;
  }),

  Scenario('envelopes-offline-stale', bothThemes, (tester, v) async {
    final phone = await _envelopes(tester, v);
    (phone.server as FixtureServer).offline = true;
    phone.now = demoNow.add(const Duration(hours: 2));
    await tester.fling(find.byType(ListView).last, const Offset(0, 400), 1000);
    await settle(tester);
    return phone;
  }),

  Scenario('envelopes-error', bothThemes, (tester, v) async {
    final phone = await signedInPhone(tester, v, file: 'envelopes', state: 'envelopes');
    (phone.server as FixtureServer).offlineAfter = 'GET /api/envelopes/periods';
    await openTab(tester, 'Budget');
    return phone;
  }),

  Scenario('envelope-quick-add', _sheet, (tester, v) async {
    final phone = await _envelopes(tester, v);
    await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));
    await tapText(tester, 'Log spend');
    return phone;
  }),

  Scenario('envelope-add', bothThemes, (tester, v) async {
    final phone = await _envelopes(tester, v);
    await tapText(tester, 'Add an envelope');
    return phone;
  }),

  // Money flow (money-flow.md): what Paid with recorded, from both sides.
  Scenario('envelopes-paid-from', _sheet, (tester, v) async {
    final phone = await _envelopes(tester, v, state: 'paid-with');
    await tapVisible(tester, find.widgetWithText(EnvelopeCard, 'Groceries'));
    // At double text the line starts below the sheet's fold; `.first` throws on an empty finder,
    // so scroll the sheet until it is built, then bring the first one into view.
    final paid = find.text('Paid from Everyday Checking');
    for (var i = 0; i < 30 && paid.evaluate().isEmpty; i++) {
      await tester.drag(find.byType(Scrollable).last, const Offset(0, -200));
      await tester.pumpAndSettle();
    }
    await revealIn(tester, paid.first);
    return phone;
  }),

  Scenario('transactions-chips', _sheet, (tester, v) async {
    final phone = await ledgerPhone(tester, v, file: 'envelopes', state: 'paid-with');
    // Large type pushes the rows below the mascot note: bring the chips into view.
    if (v.textScale > 1) await revealIn(tester, find.text('Corner Kitchen').first);
    return phone;
  }),

  Scenario('transactions-put-in-envelope', _sheet, (tester, v) async {
    final phone = await ledgerPhone(tester, v, file: 'envelopes', state: 'paid-with');
    await openRow(tester, 'Corner Kitchen');
    await inSheet(tester, 'Put in an envelope');
    return phone;
  }),

  Scenario('transaction-add-envelope', _sheet, (tester, v) async {
    final phone = await ledgerPhone(tester, v, file: 'envelopes', state: 'put-in');
    await addSpending(tester);
    // The sheet's own list, not a text field's horizontal scrollable.
    await tester.scrollUntilVisible(
      find.text('Which envelope?'),
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await settle(tester);
    return phone;
  }),
];
