import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/follow_card.dart';

import '../../support/fixture_server.dart';
import '../../support/follow_card_shape.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// Follow the linked card and Remove from plan / Put back (0.10.1, ADR-0092): the rules, the same
/// cases as the web's `follow-card.spec.ts`, then the screens against the debt recording.
void main() {
  final recorded =
      fixtureBody('debt', state: 'plans', path: '/api/debts/deb-0001')! as Map<String, Object?>;
  Debt debt([Map<String, Object?> over = const {}]) =>
      Debt.fromJson(JsonMap.of({...recorded['debt']! as Map<String, Object?>, ...over}));
  Account card(String id, String name, {String? lastFour, String type = 'CREDIT_CARD'}) =>
      Account.fromJson(
        JsonMap.of({
          'id': id,
          'name': name,
          'lastFour': lastFour,
          'type': type,
          'currency': 'USD',
          'openingBalance': '0.0000',
          'balance': '-6250.0000',
          'archived': false,
          'version': 0,
        }),
      );

  group('the rules', () {
    final hand = debt({'name': 'Store Card'});
    final storeCard = card('acc-store', 'STORE CARD', lastFour: '7781');
    final other = card('acc-other', 'Travel Rewards', lastFour: '9001');

    test('only a hand-kept card debt in the plan may follow a card', () {
      expect(canFollowACard(hand), isTrue);
      expect(canFollowACard(debt({'kind': 'INSTALLMENT', 'type': 'CAR_LOAN'})), isFalse);
      expect(canFollowACard(debt({'balanceFromAccount': true, 'accountId': 'acc-store'})), isFalse);
      expect(canFollowACard(debt({'archived': true})), isFalse);
      expect(canFollowACard(debt({'paidOffAt': '2026-08-01T00:00:00Z'})), isFalse);
    });

    test('offers open cards in its currency that no other debt tracks', () {
      final checking = card('acc-chk', 'Checking', type: 'CHECKING');
      final inPlan = card('acc-plan', 'Plan');
      final held = card('acc-held', 'Held');
      final debts = [
        hand,
        // A card-backed debt archived still holds its card: the server's link is unique.
        debt({
          'id': 'deb-plan',
          'balanceFromAccount': true,
          'accountId': 'acc-plan',
          'archived': true,
        }),
        debt({'id': 'deb-held', 'accountId': 'acc-held'}),
      ];

      expect(
        followCandidates(hand, [storeCard, other, checking, inPlan, held], debts).map((a) => a.id),
        ['acc-store', 'acc-other'],
      );
    });

    test('suggests the card it is held at, the same name, or the last four, and never two', () {
      expect(suggestedCard(hand, [other, storeCard])?.id, 'acc-store');
      expect(suggestedCard(debt({'accountId': 'acc-other'}), [storeCard, other])?.id, 'acc-other');
      expect(suggestedCard(debt({'name': 'Visa 9001'}), [storeCard, other])?.id, 'acc-other');
      expect(suggestedCard(debt({'name': 'Visa 90012'}), [storeCard, other]), isNull);
      expect(suggestedCard(debt({'name': 'Groceries'}), [storeCard, other]), isNull);
      expect(suggestedCard(hand, [storeCard, card('acc-twin', 'Store Card')]), isNull);
    });

    test('a card row finds its hand-kept look-alike once', () {
      expect(handKeptLike(storeCard, [storeCard, other], [hand])?.id, hand.id);
      expect(handKeptLike(other, [storeCard, other], [hand]), isNull);
      final followed = debt({
        'id': 'deb-new',
        'balanceFromAccount': true,
        'accountId': 'acc-store',
      });
      expect(handKeptLike(storeCard, [storeCard], [hand, followed]), isNull);
    });
  });

  Future<Plans> plan(WidgetTester tester, {bool archived = false, String who = 'owner'}) =>
      Plans.open(
        tester,
        file: 'debt',
        state: who == 'viewer' ? 'viewer' : 'plans',
        who: who,
        prepare: (s) => handKeptVisaAndItsCard(s, archived: archived),
        on: (p) async {
          await p.tap('More');
          await p.tap('Debt plan');
        },
      );

  group('Follow the linked card', () {
    testWidgets('the Visa page offers its card, shows both balances, and follows it', (
      tester,
    ) async {
      final p = await plan(tester);
      await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));

      await revealIn(tester, find.text('Visa is in your accounts. The plan can use its balance.'));
      await p.press('Follow the linked card');

      expect(find.text('Follow Visa?'), findsOneWidget);
      expect(find.text(r"The plan will use the card's $6,250.00 instead of $6,180.00."), findsOne);
      expect(
        find.text('This debt is archived with its history, so the card counts once.'),
        findsOne,
      );
      expect(find.text('Not carried over:'), findsOne);
      await p.press('Follow this card');

      expect(p.writes, contains('POST /api/debts/deb-0001/follow-card'));
      expect(p.server.handBodies.last, {'accountId': 'acc-visa', 'version': 1});
      await revealIn(
        tester,
        find.text('The plan now follows the card. The old debt is archived with its history.'),
      );
      expect(p.server.served, contains('GET /api/debts/deb-0100'));
    });
  });

  group('Remove from plan and Put back', () {
    testWidgets('a row’s More removes the debt after a plain confirm', (tester) async {
      final p = await plan(tester);

      await tapVisible(tester, find.byKey(const ValueKey('rung-more-deb-0002')));
      await tapVisible(tester, find.text('Remove from plan').last);
      expect(find.text('Remove Car loan from the plan?'), findsOneWidget);
      expect(
        find.text(
          'It leaves the plan and net worth. Its history is kept, and you can put it back.',
        ),
        findsOneWidget,
      );
      await p.press('Remove from plan');

      expect(p.writes, contains('POST /api/debts/deb-0002/archive'));
      await revealIn(tester, find.text('Removed from the plan. Its history is kept.'));
    });

    testWidgets('Show 1 archived lists the debt with Put back', (tester) async {
      final p = await plan(tester, archived: true);

      await p.tap('Show 1 archived');
      await revealIn(tester, find.text('Old store card'));
      expect(find.text('Out of the plan and net worth. Put one back to count it again.'), findsOne);
      await p.press('Put back');

      expect(p.writes, contains('POST /api/debts/deb-0099/unarchive'));
      await revealIn(tester, find.text('Back in the plan.'));
    });

    testWidgets('a viewer has no More and no Put back', (tester) async {
      final p = await plan(tester, archived: true, who: 'viewer');

      expect(find.byKey(const ValueKey('rung-more-deb-0002'), skipOffstage: false), findsNothing);
      await p.tap('Show 1 archived');
      await revealIn(tester, find.text('Old store card'));
      expect(find.text('Put back', skipOffstage: false), findsNothing);
    });
  });

  testWidgets('the card’s row on Accounts offers Follow this card', (tester) async {
    final p = await Plans.open(
      tester,
      file: 'debt',
      prepare: handKeptVisaAndItsCard,
      on: (p) => p.tap('Accounts'),
    );

    await p.tap('Credit cards');
    await revealIn(tester, find.text('Visa in your debt plan is kept by hand.'));
    await p.press('Follow this card');

    expect(find.text('Follow Visa?'), findsOneWidget);
  });
}
