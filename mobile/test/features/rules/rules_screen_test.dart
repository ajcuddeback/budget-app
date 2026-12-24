import 'package:budget_owl/features/rules/data/rules.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/rules_shape.dart';

/// Rules (#97) from More → Categories → Manage rules, against `categories.generated.json` with the
/// rules answered by hand (`rules_shape.dart`).
void main() {
  final l = AppLocalizationsEn();

  Future<(FixtureServer, RulesServer)> open(WidgetTester tester, {String who = 'owner'}) async {
    final server = FixtureServer.load(
      'categories',
      state: who == 'viewer' ? 'categories-viewer' : 'categories',
    );
    final rules = RulesServer()..on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('More').last);
    await tapVisible(tester, find.text('Categories').last);
    await tapVisible(tester, find.text(l.rules_manage));
    return (server, rules);
  }

  testWidgets('the rules are listed in order with what each does', (tester) async {
    await open(tester);

    expect(find.text('Payee contains KROGER'), findsOneWidget);
    expect(find.text('Payee starts with SQ *BLUE'), findsOneWidget);
    expect(find.text(l.rules_filesUnder('Groceries')), findsNWidgets(2));
    expect(find.text('${l.rules_renamesTo} Kroger'), findsOneWidget);
    expect(find.textContaining('10.00'), findsOneWidget);
  });

  testWidgets('moving a rule down sends the whole new order', (tester) async {
    final (_, rules) = await open(tester);

    await tapVisible(tester, find.text('Payee contains KROGER'));
    await tapVisible(tester, find.text(l.rules_moveDown));

    expect(rules.writes.map((w) => w.$1), ['PUT /api/rules/order']);
    expect(rules.writes.single.$2, {
      'ids': ['rule-blue', 'rule-kroger'],
    });
  });

  testWidgets('Apply to past rows asks first, files, and can be undone', (tester) async {
    final (_, rules) = await open(tester);

    await tapVisible(tester, find.text('Payee contains KROGER'));
    await tapVisible(tester, find.text(l.rules_apply));
    expect(rules.writes.map((w) => w.$1), ['POST /api/rules/rule-kroger/apply-preview']);
    expect(find.text(l.rules_applyHeading), findsOneWidget);

    await tapVisible(tester, find.text(l.rules_applyConfirm));
    expect(find.text(l.rules_applied('2')), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, l.rules_undo));

    expect(rules.writes.map((w) => w.$1), [
      'POST /api/rules/rule-kroger/apply-preview',
      'POST /api/rules/rule-kroger/apply',
      'POST /api/rule-runs/run-1/undo',
    ]);
    expect(find.text(l.rules_undone('2')), findsOneWidget);
  });

  testWidgets('a VIEWER reads the rules and is offered nothing', (tester) async {
    final (_, rules) = await open(tester, who: 'viewer');

    expect(find.text('Payee contains KROGER'), findsOneWidget);
    expect(find.text(l.rules_add), findsNothing);
    await tapVisible(tester, find.text('Payee contains KROGER'));
    expect(find.text(l.rules_moveDown), findsNothing);
    expect(rules.writes, isEmpty);
  });

  test('a rule body leaves out every blank field and keeps amounts as typed', () {
    expect(
      ruleBody(
        const RuleForm(
          matchKind: 'EXACT',
          matchText: '  NETFLIX ',
          amountMin: '0.10',
          renameTo: ' ',
          categoryId: 'cat-1',
        ),
      ),
      {'matchKind': 'EXACT', 'matchText': 'NETFLIX', 'amountMin': '0.10', 'categoryId': 'cat-1'},
    );
  });
}
