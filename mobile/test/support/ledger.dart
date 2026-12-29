import 'package:budget_owl/features/transactions/presentation/transaction_detail_sheet.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'harness.dart';

/// The redesigned ledger's ways in (transactions.md, *Redesign (A)*), taken as a person takes them:
/// a tap on a row opens the detail sheet, whose rows lead on to the edit form, Match and the rest.

final _l = AppLocalizationsEn();

/// [finder], inside the open detail sheet only: the ledger behind it is still built.
Finder inDetail(Finder finder) =>
    find.descendant(of: find.byType(TransactionDetailSheet), matching: finder);

/// Taps the first row showing [text], opening its detail sheet.
Future<void> openRow(WidgetTester tester, String text) => tapVisible(tester, find.text(text).first);

/// Taps the detail sheet's row or button that says [label].
Future<void> inSheet(WidgetTester tester, String label) =>
    tapVisible(tester, inDetail(find.text(label)));

/// Opens the edit form for the first row showing [text], through *Split, tags or a note*.
Future<void> editRow(WidgetTester tester, String text) async {
  await openRow(tester, text);
  await inSheet(tester, _l.transactions_panel_extras);
}

/// Opens *Add spending* from the screen's floating button.
/// Presses the shell's + (its tooltip is *Add spending*), which opens the form on the ledger.
Future<void> addSpending(WidgetTester tester) =>
    tapVisible(tester, find.byTooltip(_l.shell_addSpending));

/// Opens the app bar's ⋯ menu and picks [label] (Move money, Pay a card, Import a file).
Future<void> moreAction(WidgetTester tester, String label) async {
  await tester.tap(find.byTooltip(_l.transactions_moreActions));
  await settle(tester);
  await tester.tap(find.text(label).last);
  await settle(tester);
}

/// Opens *Add spending*'s fold: category or split, tags, note and status.
Future<void> openAddMore(WidgetTester tester) =>
    tapVisible(tester, find.text('+ ${_l.transactions_add_more}'));

/// Picks [label] from the account filter chip's menu.
Future<void> filterAccount(WidgetTester tester, String label) async {
  final chip = find.byTooltip(_l.transactions_allAccounts);
  // Large type can push the chip off the end of its row: scroll it in only then, so the row
  // otherwise stays where a person would see it.
  if (chip.hitTestable().evaluate().isEmpty) await revealIn(tester, chip);
  await tester.tap(chip);
  await settle(tester);
  await tester.tap(find.text(label).last);
  await settle(tester);
}

/// Picks the account on *Add spending* (*Paid with*, or *Into* for money in) whose label starts
/// with [label]: the form opens on the one this phone used last, else the first listed.
Future<void> payWith(WidgetTester tester, String label, {bool into = false}) async {
  await tapVisible(
    tester,
    find.widgetWithText(
      DropdownButtonFormField<String>,
      into ? _l.transactions_add_into : _l.transactions_add_paidWith,
    ),
  );
  await tester.tap(find.textContaining(label).last);
  await settle(tester);
}

/// Scrolls the front-most **vertical** list (a form's, not a row of chips inside it) until
/// [finder] is built and on screen, then taps it.
Future<void> tapInForm(WidgetTester tester, Finder finder) async {
  if (finder.evaluate().isEmpty) {
    await tester.scrollUntilVisible(
      finder,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
      maxScrolls: 40,
    );
  }
  await tester.ensureVisible(finder);
  await tester.pumpAndSettle();
  await tester.tap(finder);
  await settle(tester);
}

/// Opens the app bar's ⋯ menu and leaves it open, to read what it offers. [closeMenu] shuts it.
Future<void> openMoreMenu(WidgetTester tester) async {
  await tester.tap(find.byTooltip(_l.transactions_moreActions));
  await settle(tester);
}

/// Shuts an open popup menu, choosing nothing.
Future<void> closeMenu(WidgetTester tester) async {
  await tester.tapAt(const Offset(4, 4));
  await settle(tester);
}
