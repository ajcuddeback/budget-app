import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Cash back on a card (#148, money-flow.md "Cash back") against `cash-back.generated.json`: what
/// the section shows, what each write sends (the web's bodies), what a viewer is not offered, and
/// that a server a release behind leaves the section out.
void main() {
  Future<FixtureServer> open(
    WidgetTester tester, {
    String file = 'cash-back',
    String state = 'cash-back',
    String who = 'owner',
  }) async {
    final server = FixtureServer.load(file, state: state);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('Accounts').last);
    await showAccountsTab(tester, 'Credit cards');
    await tapVisible(tester, find.text('Travel Card •8820').last);
    if (who != 'viewer') await tapVisible(tester, find.text('Open the card').last);
    return server;
  }

  Future<void> reveal(WidgetTester tester, String text) async {
    await revealIn(tester, find.text(text).last);
    await settle(tester);
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  testWidgets('shows this year and last, the rate, and the estimate as moving no money', (
    tester,
  ) async {
    await open(tester);
    await reveal(tester, 'Cash back');

    expect(find.text('Earned in 2026'), findsOneWidget);
    expect(find.text(r'$24.68'), findsWidgets);
    expect(find.text('Earned in 2025'), findsOneWidget);
    expect(find.text(r'$131.20'), findsWidgets);
    expect(find.text('1.5%'), findsOneWidget);
    expect(find.text(r'About $1.55 this month'), findsOneWidget);
    expect(find.textContaining('It moves no money.'), findsOneWidget);
    expect(find.text('Statement credit'), findsWidgets);
    expect(find.text('Record cash back'), findsOneWidget);
  });

  testWidgets('a viewer reads cash back and is offered nothing to do', (tester) async {
    final server = await open(tester, state: 'cash-back-viewer', who: 'viewer');
    await reveal(tester, 'Cash back');

    expect(find.text(r'$131.20'), findsWidgets);
    expect(find.text('Record cash back'), findsNothing);
    expect(find.text('Change reward rate'), findsNothing);
    expect(find.text('Undo'), findsNothing);
    expect(writes(server), isEmpty);
  });

  testWidgets('a statement credit sends the amount and the date, and says it', (tester) async {
    final server = await open(tester);
    await reveal(tester, 'Record cash back');

    await tap(tester, 'Record cash back');
    await tester.enterText(field('Amount'), '12.40');
    await tester.pump();
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record cash back').last);

    expect(writes(server), ['POST /api/accounts/acc-travel-card/cash-back']);
    expect(server.state, 'cash-back-credited');
    // The page's notice line is at its top: back up there to read it.
    await tester.fling(find.byType(ListView).first, const Offset(0, 4000), 4000);
    await settle(tester);
    expect(find.text(r'Cash back of $12.40 recorded.'), findsOneWidget);
  });

  testWidgets('a deposit names the account it went into', (tester) async {
    final server = await open(tester, state: 'cash-back-credited');
    await reveal(tester, 'Record cash back');

    await tap(tester, 'Record cash back');
    await tester.enterText(field('Amount'), '50.00');
    await tap(tester, 'Deposit into an account');
    await tap(tester, 'Choose an account');
    await tap(tester, 'Everyday Checking •4417');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record cash back').last);

    expect(writes(server), ['POST /api/accounts/acc-travel-card/cash-back']);
    expect(server.state, 'cash-back-deposited');
  });

  testWidgets('a deposit with no account chosen sends nothing', (tester) async {
    final server = await open(tester);
    await reveal(tester, 'Record cash back');

    await tap(tester, 'Record cash back');
    await tester.enterText(field('Amount'), '50.00');
    await tap(tester, 'Deposit into an account');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record cash back').last);

    expect(writes(server), isEmpty);
    expect(find.text('This field is required.'), findsOneWidget);
  });

  testWidgets('the reward rate opens on the card’s own and refuses one out of range', (
    tester,
  ) async {
    final server = await open(tester, state: 'cash-back-deposited');
    await reveal(tester, 'Change reward rate');

    await tap(tester, 'Change reward rate');
    expect(find.widgetWithText(TextFormField, '1.5'), findsOneWidget);
    await tester.enterText(field('Cash back rate (%)'), '150');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save rate'));
    expect(writes(server), isEmpty);
    expect(find.textContaining('Enter a rate above 0'), findsOneWidget);

    await tester.enterText(field('Cash back rate (%)'), '2');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save rate'));
    expect(writes(server), ['PUT /api/accounts/acc-travel-card/cash-back-rate']);
    expect(server.state, 'cash-back-rated');
  });

  testWidgets('undo asks first, then removes the cash back', (tester) async {
    final server = await open(tester, state: 'cash-back-rated');
    await reveal(tester, 'Statement credit');

    await tapVisible(tester, find.widgetWithText(TextButton, 'Undo').at(1));
    expect(find.textContaining('is removed from Travel Card'), findsOneWidget);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo cash back'));

    expect(writes(server), [startsWith('DELETE /api/accounts/acc-travel-card/cash-back/')]);
    expect(server.state, 'cash-back-undone');
  });

  testWidgets('undo of a cash back the bank has since matched is refused, and says why', (
    tester,
  ) async {
    final server = FixtureServer.load('cash-back', state: 'cash-back-rated')
      ..intercept = (method, uri, body) => method == 'DELETE'
          ? (status: 409, body: {'code': 'cash-back-transaction-linked', 'status': 409})
          : null;
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tapVisible(tester, find.text('Accounts').last);
    await showAccountsTab(tester, 'Credit cards');
    await tapVisible(tester, find.text('Travel Card •8820').last);
    await tapVisible(tester, find.text('Open the card').last);
    await reveal(tester, 'Statement credit');

    await tapVisible(tester, find.widgetWithText(TextButton, 'Undo').at(1));
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo cash back'));

    expect(server.state, 'cash-back-rated');
    expect(
      find.text("This cash back is matched to your bank, so it can't be undone here."),
      findsOneWidget,
    );
  });

  group('the refusals are said in words', () {
    final l = AppLocalizationsEn();
    for (final (code, said) in [
      (
        'cash-back-transaction-linked',
        "This cash back is matched to your bank, so it can't be undone here.",
      ),
      (
        'account-has-cash-back',
        'This card has cash back recorded, so it stays a card. Undo its cash back first.',
      ),
    ]) {
      test(code, () {
        expect(errorText(l, AppError.fromProblem(409, {'code': code}), 'en_US'), said);
      });
    }
  });

  testWidgets('a server a release behind leaves the section out, and the page loads', (
    tester,
  ) async {
    await open(tester, file: 'cards', state: 'card');

    expect(find.text(r'$318.44'), findsOneWidget);
    expect(find.text('Cash back', skipOffstage: false), findsNothing);
  });

  testWidgets('Insights shows cash back in total and per card', (tester) async {
    final server = FixtureServer.load('insights', state: 'demo')
      ..intercept = (method, uri, body) => method == 'GET' && uri.path == '/api/reports/cash-back'
          ? (
              status: 200,
              body: fixtureBody('cash-back', state: 'cash-back', path: '/api/reports/cash-back'),
            )
          : null;
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tester.tap(find.text('More'));
    await settle(tester);
    await tapVisible(tester, find.text('Insights'));
    await revealIn(tester, find.text('CASH BACK'));
    await settle(tester);

    expect(find.text('Earned in 2026'), findsOneWidget);
    expect(find.text('Travel Card'), findsOneWidget);
    expect(find.text(r'$131.20 in 2025'), findsOneWidget);
  });
}
