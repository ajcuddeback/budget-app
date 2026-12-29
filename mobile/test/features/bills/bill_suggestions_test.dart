import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../../support/rules_shape.dart';
import '../plans_harness.dart';

/// "Looks like a bill" (#98) on Bills & income, against `bills.generated.json` with the suggestions
/// answered by hand (`rules_shape.dart`): offered, never added by itself, and every answer sent.
void main() {
  final l = AppLocalizationsEn();

  Future<RulesServer> open(WidgetTester tester) async {
    final rules = RulesServer();
    await Plans.open(tester, file: 'bills', prepare: rules.on, on: (p) => p.openBills());
    return rules;
  }

  testWidgets('a steady charge is offered with its amount, cadence and next date', (tester) async {
    final rules = await open(tester);

    await revealIn(tester, find.text(l.bills_suggest_heading));
    expect(find.text('NETFLIX.COM'), findsOneWidget);
    expect(find.textContaining('monthly, next about'), findsOneWidget);
    // Under the summary, in the same detail text.
    expect(find.textContaining(l.bills_suggest_seen('3', 'Checking')), findsOneWidget);
    expect(rules.writes, isEmpty, reason: 'nothing is added by itself');
    // What Add it moves: a plan, never money.
    expect(find.text(l.bills_suggest_note(r'$15.49', 'monthly')), findsOneWidget);
  });

  testWidgets('Not a bill is sent, and Undo takes it back', (tester) async {
    final rules = await open(tester);

    await revealIn(tester, find.text(l.bills_suggest_notABill));
    await tapVisible(tester, find.text(l.bills_suggest_notABill));
    expect(find.text(l.bills_suggest_dismissed('NETFLIX.COM')), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(TextButton, l.bills_suggest_undo));

    expect(rules.writes.map((w) => w.$1), [
      'POST /api/bill-suggestions/dismissals',
      'DELETE /api/bill-suggestions/dismissals/payee-netflix',
    ]);
    expect(rules.writes.first.$2, {'payeeId': 'payee-netflix'});
  });

  testWidgets('Add it opens the bill sheet filled in', (tester) async {
    await open(tester);

    await revealIn(tester, find.text(l.bills_suggest_add));
    await tapVisible(tester, find.text(l.bills_suggest_add));

    expect(find.widgetWithText(TextFormField, 'NETFLIX.COM'), findsOneWidget);
    expect(find.widgetWithText(TextFormField, '15.49'), findsOneWidget);
  });
}
