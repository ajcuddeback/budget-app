import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/harness.dart';

/// Finders for the redesigned Bills & income tab (bills-and-income.md, *Redesign (A)*), shared by
/// the tests that drive it.

/// The *More* button of a row of [name]: it reads "More for {name}" to a screen reader. A weekly
/// bill has one per date, in the order the rows are laid out.
Finder more(String name) =>
    find.byWidgetPredicate((w) => w is Text && w.semanticsLabel == 'More for $name');

/// Opens *Show all* under Paid, when there are more paid rows than it shows.
Future<void> showAllPaid(WidgetTester tester) async {
  final all = find.textContaining('Show all ', skipOffstage: false);
  if (all.evaluate().isNotEmpty) await tapVisible(tester, all.first);
}
