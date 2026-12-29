import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/features/accounts/presentation/card_screen.dart';
import 'package:budget_owl/features/bills/presentation/bills_screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/advice_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// Over by, named by account, and the tips (money-flow.md, "Over by", "Tips"; #30, #31) through the
/// widget tree: the Budget tab, Home and a card's page, a viewer and a server a release behind. The
/// screens are the real recordings; the new route is answered by hand (`advice_shape.dart`), so
/// what each test reads is what the phone drew from it and what it sent. Nothing here moves money:
/// the one write is a dismissal, and Pay only opens the card's own Pay from.
void main() {
  /// [matching] on the Budget tab only: Home, kept alive beneath it, shows the same advice.
  Finder onBudget(Finder matching) => find.descendant(
    of: find.byType(BillsScreen, skipOffstage: false),
    matching: matching,
    skipOffstage: false,
  );

  /// [matching] on the card's page only, above the tabs.
  Finder onCard(Finder matching) => find.descendant(
    of: find.byType(CardScreen, skipOffstage: false),
    matching: matching,
    skipOffstage: false,
  );

  final budgetAdvice = {
    'overBy': overByOf(
      checkingId: 'acc-0001',
      checkingName: 'Everyday Checking',
      savingsId: 'acc-0002',
      savingsName: 'Emergency Fund',
      cardId: 'acc-0003',
      cardName: 'Travel Card',
    ),
    'tips': [cardSpendingTip(cardId: 'acc-0003', cardName: 'Travel Card')],
  };

  Future<Plans> budget(WidgetTester tester, {String who = 'owner', Map<String, Object?>? advice}) =>
      Plans.open(
        tester,
        file: 'bills',
        state: who == 'viewer' ? 'viewer' : 'plans',
        who: who,
        prepare: (server) {
          if (advice != null) server.advice = adviceAnswer(advice);
        },
        on: (p) => p.openBills(),
      );

  group('the Budget tab', () {
    testWidgets('says where the shortfall came from, by account, and that it moves no money', (
      tester,
    ) async {
      final p = await budget(tester, advice: budgetAdvice);

      expect(p.server.served, contains('GET /api/periods/2026-08/advice'));
      expect(onBudget(find.text(r'Where the $250.00 over came from')), findsOneWidget);
      expect(
        onBudget(find.text(r'$140.00 more than planned came out of Everyday Checking.')),
        findsOneWidget,
      );
      expect(
        onBudget(
          find.text(
            r'You could cover it from Emergency Fund, which holds $5,000.00.',
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      expect(
        onBudget(
          find.text(
            r'$90.00 more than planned is on Travel Card, due Aug 28, 2026.',
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      expect(
        onBudget(
          find.text(
            r"Your pay before Aug 28, 2026 won't cover the $318.44 it owes, so interest may start.",
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      expect(
        onBudget(
          find.text(
            r"$20.00 is planned spending your income doesn't cover. No money has moved for it.",
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      expect(
        onBudget(
          find.text(
            'Worked out from your plan and your accounts. Nothing here moves money.',
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      p.server.verifyNoMisses();
    });

    testWidgets('dismisses a tip for the household, by its key alone', (tester) async {
      final p = await budget(tester, advice: budgetAdvice);

      expect(
        onBudget(
          find.text(
            r"Your card spending outside your plan ($250.00) is more than what's left ($50.00).",
            skipOffstage: false,
          ),
        ),
        findsOneWidget,
      );
      expect(onBudget(find.text(r'Travel Card: $250.00 this month')), findsOneWidget);
      await tapVisible(tester, onBudget(find.text('Dismiss')));

      expect(p.server.handBodies, [
        {'key': 'card-spending:2026-08'},
      ]);
      expect(onBudget(find.text('Tip dismissed.')), findsOneWidget);
      p.server.verifyNoMisses();
    });

    testWidgets('offers a viewer the tips and no Dismiss', (tester) async {
      await budget(tester, who: 'viewer', advice: budgetAdvice);

      expect(onBudget(find.textContaining('Your card spending outside your plan')), findsOneWidget);
      expect(onBudget(find.text('Dismiss')), findsNothing);
    });

    testWidgets('a server a release behind shows neither, and the page reads as before', (
      tester,
    ) async {
      final p = await budget(tester);

      expect(onBudget(find.textContaining('more than planned')), findsNothing);
      expect(onBudget(find.text('Tips')), findsNothing);
      expect(onBudget(find.text('August 2026')), findsOneWidget);
      p.server.verifyNoMisses();
    });
  });

  group('Home', () {
    testWidgets('shows the tips with Pay and without Dismiss: Home writes nothing', (tester) async {
      final server = FixtureServer.load('demo', state: 'demo')
        ..advice = adviceAnswer({
          'overBy': null,
          'tips': [
            payCardTip(
              cardId: 'acc-0003',
              cardName: 'Travel Card',
              fromId: 'acc-0001',
              fromName: 'Everyday Checking',
            ),
          ],
        });
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));

      expect(
        find.text(
          r'Pay Travel Card $318.44 from Everyday Checking before Aug 28, 2026 to avoid about '
          r'$7.00 of interest.',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(
        find.text(
          r'$318.44 × 22.9% a year ÷ 365 × 35 days carried: about $7.00.',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(
        find.text(r'Paid today, it still never drops below $310.00.', skipOffstage: false),
        findsOneWidget,
      );
      expect(find.text('Pay Travel Card', skipOffstage: false), findsOneWidget);
      expect(find.text('Dismiss', skipOffstage: false), findsNothing);
    });
    testWidgets("warns that card spending is past what's left while the month is not over plan", (
      tester,
    ) async {
      // The demo month has $25.90 still free: the hero says covered, and Over by says nothing.
      // The tip is the one warning before the month goes over, so Home keeps it (redesign-a.md,
      // decision 10).
      final server = FixtureServer.load('demo', state: 'demo')
        ..advice = adviceAnswer({
          'overBy': null,
          'tips': [cardSpendingTip(cardId: 'acc-0003', cardName: 'Travel Card')],
        });
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      expect(
        find.text(
          r"Your card spending outside your plan ($250.00) is more than what's left ($50.00).",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(find.text('Dismiss', skipOffstage: false), findsNothing);
    });
  });

  group('the card’s page', () {
    Future<FixtureServer> openCardPage(WidgetTester tester, {bool advice = true}) async {
      final server = FixtureServer.load('cards', state: 'card');
      if (advice) {
        server.advice = adviceAnswer({
          'overBy': null,
          'tips': [
            payCardTip(
              cardId: 'acc-travel-card',
              cardName: 'Travel Card',
              fromId: 'acc-everyday-checking',
              fromName: 'Everyday Checking',
            ),
          ],
        });
      }
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await tapVisible(tester, find.text('Accounts').last);
      await showAccountsTab(tester, 'Credit cards');
      await tapVisible(tester, find.text('Travel Card •8820').last);
      await tapVisible(tester, find.text('Open the card').last);
      return server;
    }

    testWidgets(
      'opens Pay from on the tip’s account with the whole balance, and pays nothing itself',
      (tester) async {
        final server = await openCardPage(tester);

        expect(
          onCard(
            find.textContaining(
              r'Pay Travel Card $318.44 from Everyday Checking',
              skipOffstage: false,
            ),
          ),
          findsOneWidget,
        );
        await tapVisible(tester, onCard(find.widgetWithText(FilledButton, 'Pay Travel Card')));

        expect(find.text('Everyday Checking •4417'), findsWidgets);
        expect(find.widgetWithText(TextFormField, '318.44'), findsOneWidget);
        expect(server.handBodies, isEmpty);
        server.verifyNoMisses();
      },
    );

    testWidgets('Pay from a tip elsewhere opens once: a re-read never reopens it', (tester) async {
      final server = FixtureServer.load('cards', state: 'card')
        ..advice = adviceAnswer({
          'overBy': null,
          'tips': [
            payCardTip(
              cardId: 'acc-travel-card',
              cardName: 'Travel Card',
              fromId: 'acc-everyday-checking',
              fromName: 'Everyday Checking',
            ),
          ],
        });
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Pay Travel Card').first);

      expect(find.byType(PayCardSheet), findsOneWidget);
      expect(find.widgetWithText(TextFormField, '318.44'), findsOneWidget);
      Navigator.of(tester.element(find.byType(PayCardSheet))).pop();
      await settle(tester);
      expect(find.byType(PayCardSheet), findsNothing);

      // Everything is read again, as after a payment: the sheet stays shut.
      ProviderScope.containerOf(tester.element(find.byType(CardScreen)))
          .read(dataRevisionProvider.notifier)
          .bump();
      await settle(tester);

      expect(find.byType(CardScreen), findsOneWidget);
      expect(find.byType(PayCardSheet), findsNothing);
      expect(server.handBodies, isEmpty);
      server.verifyNoMisses();
    });

    testWidgets('a server a release behind shows the page as before', (tester) async {
      final server = await openCardPage(tester, advice: false);

      expect(onCard(find.text('Tips')), findsNothing);
      server.verifyNoMisses();
    });
  });
}
