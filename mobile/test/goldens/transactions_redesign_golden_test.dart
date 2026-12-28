import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/balance_correction_shape.dart';
import '../support/bank_shape.dart' show withSyncedRow;
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/ledger.dart';
import '../support/plan_link_shape.dart';
import 'golden_harness.dart';

final AppLocalizationsEn _l = AppLocalizationsEn();

const String _greenfield = 'row-2026-08-20-acc-0001-out-92.15';

/// The redesigned ledger (transactions.md, *Redesign (A)*), where screens_golden_test.dart does
/// not already hold it: the list and the detail sheet at a tablet's width, the sheet for a
/// transfer and for a balance correction, Match from the sheet, the edit form of a bank row with
/// its lock, Add spending's fold open, and the empty ledger of a first account. The list, the
/// sheet of an ordinary row, Add spending and the no-account state at 390 are screens_golden's
/// `transactions`, `transactions-row-actions`, `transaction-add` and `transactions-empty`.
void main() => runGoldens(scenarios);

/// The demo, with the server's suggestion for Greenfield, so Match names a bill.
Future<TestPhone> _demo(
  WidgetTester tester,
  Variant v, {
  Object? Function(String path, Object? body)? transform,
}) async {
  final server = FixtureServer.load('demo', state: 'demo')..transform = transform;
  PlanLinkShape(
    candidates: {
      _greenfield: billQuestion(_greenfield, [billCandidate(suggested: true)]),
    },
  ).on(server);
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await openTab(tester, 'Transactions');
  return phone;
}

final List<Scenario> scenarios = [
  // At a tablet's width: one column of rows, the four filter chips in one line.
  const Scenario('ledger-redesign', [tablet], ledgerPhone),

  Scenario('transaction-detail', [light, dark, tablet], (tester, v) async {
    final phone = await _demo(tester, v);
    await openRow(tester, 'Greenfield Market');
    return phone;
  }),

  // Each day's header ends in the server's total for the day (0.9.0), and large type wraps it under
  // the heading rather than clipping either. The list's own goldens are screens_golden's.
  Scenario('transactions-day-total', [light, dark, large], (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await revealIn(tester, find.text('Metro Power'));
    return phone;
  }),

  // What was it? at large type: the payee's earlier category as a chip, then Other….
  Scenario('transaction-detail-payee', [large], (tester, v) async {
    final phone = await _demo(tester, v);
    await openRow(tester, 'Greenfield Market');
    await revealIn(tester, inDetail(find.widgetWithText(ActionChip, 'Groceries')));
    return phone;
  }),

  // A transfer is one row, and its sheet says both sides.
  Scenario('transaction-detail-transfer', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await openRow(tester, 'Moved to Emergency Fund');
    return phone;
  }),

  Scenario('transaction-detail-correction', bothThemes, (tester, v) async {
    final phone = await _demo(
      tester,
      v,
      transform: (path, body) => withCorrection(path, body, note: 'Bank statement 20 Aug'),
    );
    await openRow(tester, 'Balance correction');
    return phone;
  }),

  // Match to a bill or debt, from the sheet: What did this pay?
  Scenario('transaction-match', bothThemes, (tester, v) async {
    final phone = await _demo(tester, v);
    await openRow(tester, 'Greenfield Market');
    await inSheet(tester, _l.transactions_panel_match);
    return phone;
  }),

  // A row the bank sent: what the bank said is locked, with the way to change it anyway.
  Scenario('transaction-edit-locked', [light, dark, large], (tester, v) async {
    final phone = await _demo(tester, v, transform: withSyncedRow);
    await editRow(tester, 'Greenfield Market');
    return phone;
  }),

  // Add spending with its fold open: category or split, tags, note and status.
  Scenario('add-spending-more', bothThemes, (tester, v) async {
    final phone = await ledgerPhone(tester, v);
    await addSpending(tester);
    await openAddMore(tester);
    // The form's own list, not a text field's horizontal scrollable.
    await tester.scrollUntilVisible(
      find.text(_l.common_save),
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await settle(tester);
    return phone;
  }),

  // An account, nothing recorded yet: the ledger says so, and Add spending is there.
  Scenario('transactions-first-account', bothThemes, (tester, v) {
    return ledgerPhone(tester, v, file: 'first-run', state: 'first-account');
  }),
];
