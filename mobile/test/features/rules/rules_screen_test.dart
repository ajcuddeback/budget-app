import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/features/rules/data/rules.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/rules_shape.dart';

/// Rules (#97, #196) from More → Categories → Manage rules and from More itself, against
/// `categories.generated.json` with the rules answered by hand (`rules_shape.dart`).
void main() {
  final l = AppLocalizationsEn();

  Future<(FixtureServer, RulesServer)> open(
    WidgetTester tester, {
    String who = 'owner',
    RulesServer? with_,
  }) async {
    final server = FixtureServer.load(
      'categories',
      state: who == 'viewer' ? 'categories-viewer' : 'categories',
    );
    final rules = (with_ ?? RulesServer())..on(server);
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
    expect(find.text(l.rules_section_categorise.toUpperCase()), findsOneWidget);
    expect(find.textContaining('Matched 3 rows in 90 days. Latest: Kroger, '), findsOneWidget);
    expect(find.text(l.rules_recentNone('90')), findsOneWidget);
    expect(find.text(l.rules_section_bills.toUpperCase()), findsNothing);
  });

  testWidgets('More lists Rules under Every week, with its count, and opens the same screen', (
    tester,
  ) async {
    final server = FixtureServer.load('categories', state: 'categories');
    RulesServer().on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tapVisible(tester, find.text('More').last);

    expect(find.text(l.place_rules), findsOneWidget);
    expect(find.text(l.more_rules('2')), findsOneWidget);
    await tapVisible(tester, find.text(l.place_rules));
    expect(find.text('Payee contains KROGER'), findsOneWidget);
    expect(find.byTooltip(l.rules_back), findsNothing);
  });

  testWidgets('More leaves Rules out with no bank and no rule', (tester) async {
    final server = FixtureServer.load('categories', state: 'categories');
    RulesServer(rules: []).on(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tapVisible(tester, find.text('More').last);

    expect(find.text(l.place_rules), findsNothing);
  });

  testWidgets('every kind is listed, and a bill rule says it records the payment', (tester) async {
    await open(
      tester,
      with_: RulesServer(
        billNames: [RulesServer.volta, RulesServer.carLoan],
        bankRows: [RulesServer.outside],
      ),
    );

    expect(find.text(l.rules_section_bills.toUpperCase()), findsOneWidget);
    expect(find.text('Payee contains VOLTA PIONEER'), findsOneWidget);
    expect(find.text(l.rules_bill_paysRange('VOLTA', r'$60.00', r'$80.00')), findsOneWidget);
    expect(find.text(l.rules_bill_records), findsNWidgets(2));
    expect(find.text(l.rules_bill_paysDown('Honda')), findsOneWidget);
    expect(find.text(l.rules_bill_remembered), findsOneWidget);
    expect(find.text(l.rules_section_bankRows.toUpperCase()), findsOneWidget);
    expect(find.text('PAYMENT THANK YOU'), findsOneWidget);
    expect(find.text(l.rules_bank_OUTSIDE), findsOneWidget);
  });

  testWidgets('a bill rule is edited through its own route, sending no other name', (tester) async {
    final (_, rules) = await open(
      tester,
      with_: RulesServer(
        billNames: [
          {...RulesServer.volta, 'id': 'name-plain', 'matchKind': 'EXACT', 'matchText': 'VOLTA'},
          RulesServer.volta,
        ],
      ),
    );

    await tapVisible(tester, find.text('Payee contains VOLTA PIONEER'));
    await tapVisible(tester, find.text(l.rules_edit));
    await tester.enterText(find.widgetWithText(TextFormField, l.rules_matchText), 'VOLTA GAS');
    await tapVisible(tester, find.widgetWithText(FilledButton, l.common_save));

    expect(rules.writes.map((w) => w.$1), [
      'PATCH /api/bills/bill-volta/statement-names/name-volta',
    ]);
    expect(rules.writes.single.$2, {
      'matchText': 'VOLTA GAS',
      'matchKind': 'CONTAINS',
      'accountId': 'acct-checking',
    });
    expect(find.text(l.rules_bill_saved), findsOneWidget);
  });

  testWidgets('a bill rule is deleted through its own route, after asking', (tester) async {
    final (_, rules) = await open(tester, with_: RulesServer(billNames: [RulesServer.volta]));

    await tapVisible(tester, find.text('Payee contains VOLTA PIONEER'));
    await tapVisible(tester, find.text(l.rules_remove));
    expect(rules.writes, isEmpty);
    await tapVisible(tester, find.text(l.rules_remove).last);

    expect(rules.writes.map((w) => w.$1), [
      'DELETE /api/bills/bill-volta/statement-names/name-volta',
    ]);
    expect(find.text(l.rules_bill_removed), findsOneWidget);
  });

  testWidgets('a card bill says the card payment marks it, not the name', (tester) async {
    await open(
      tester,
      with_: RulesServer(
        billNames: [
          {...RulesServer.carLoan, 'billName': 'Citi', 'debtName': 'Citi', 'paysACard': true},
        ],
      ),
    );

    expect(find.text(l.rules_bill_byCard), findsOneWidget);
    expect(find.text(l.rules_bill_records), findsNothing);
    expect(find.text(l.rules_bill_paysDown('Citi')), findsNothing);
  });

  testWidgets('Ask again takes back a bank-row answer, after asking', (tester) async {
    final (_, rules) = await open(tester, with_: RulesServer(bankRows: [RulesServer.outside]));

    await tapVisible(tester, find.text('PAYMENT THANK YOU'));
    await tapVisible(tester, find.text(l.rules_bank_askAgain));
    expect(rules.writes, isEmpty);
    await tapVisible(tester, find.text(l.rules_bank_askAgain).last);

    expect(rules.writes.map((w) => w.$1), ['DELETE /api/bank-pairs/rows/txn-outside/answer']);
    expect(find.text(l.rules_bank_asked), findsOneWidget);
  });

  testWidgets('with no rule of any kind, one empty state says what rules are', (tester) async {
    await open(tester, with_: RulesServer(rules: []));

    expect(find.text(l.rules_emptyHeading.toUpperCase()), findsOneWidget);
    expect(find.text(l.rules_emptyAll), findsOneWidget);
    expect(find.text(l.rules_section_categorise.toUpperCase()), findsNothing);
  });

  testWidgets('a server a release behind shows the categorise rules alone', (tester) async {
    await open(tester, with_: RulesServer(overview: false));

    expect(find.text('Payee contains KROGER'), findsOneWidget);
    expect(find.text(l.rules_recentNone('90')), findsNothing);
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
