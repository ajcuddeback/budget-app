import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/assets/domain/sale.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../../support/metal_fold_steps.dart';
import '../../support/metal_history_shape.dart';
import '../../support/sale_shape.dart';
import '../plans_harness.dart';

/// Sell, Add more and History (#103): the models at the boundary, the gating on the server's
/// release, and the screens through the widget tree. The server's answers are a hand-written fake
/// (SaleFake); the arithmetic (balances, gains) is the server's own tests', so the fake only keeps
/// what a test needs to see the screens move.
void main() {
  group('the models', () {
    const asset = <String, Object?>{
      'id': 'ast-0003',
      'name': 'Guitar',
      'kind': 'OTHER',
      'currency': 'USD',
      'valuation': 'MANUAL',
      'value': '0.0000',
      'valueAsOf': '2026-08-18',
      'version': 1,
    };

    test('an asset from a server a release behind is not sold', () {
      final read = Asset.fromJson(asset);

      expect(read.sold, isFalse);
      expect(read.soldOn, isNull);
      expect(read.soldAmount, isNull);
    });

    test('a sold asset keeps the sale as the server sent it', () {
      final read = Asset.fromJson({
        ...asset,
        'sold': true,
        'soldOn': '2026-08-18',
        'soldAmount': '4000.0000',
        'soldTransactionId': 'txn-1',
        'soldAccountId': 'acc-1',
      });

      expect(read.sold, isTrue);
      expect(read.soldOn, '2026-08-18');
      expect(read.soldAmount, '4000.0000');
      expect(read.soldAccountId, 'acc-1');
    });

    test('a sale amount that is a number, or a day that is not one, is refused', () {
      expect(
        () => Asset.fromJson({...asset, 'sold': true, 'soldAmount': 4000}),
        throwsA(isA<UnexpectedJson>()),
      );
      expect(
        () => Asset.fromJson({...asset, 'sold': true, 'soldOn': '2026-02-30'}),
        throwsA(isA<UnexpectedJson>()),
      );
    });

    Map<String, Object?> entry([Map<String, Object?> more = const {}]) => {
      'id': 'ent-1',
      'kind': 'SOLD',
      'date': '2026-07-01',
      'quantity': '10.000000',
      'createdAt': '2026-08-01T09:00:00Z',
      ...more,
    };

    test('an entry from an older server has no price, no account and is not the opening one', () {
      final read = MetalEntry.fromJson(entry());

      expect(read.amount, isNull);
      expect(read.accountId, isNull);
      expect(read.movedMoney, isFalse);
      expect(read.opening, isFalse);
      expect(read.gain, isNull);
    });

    test('an entry keeps its price and gain as strings', () {
      final read = MetalEntry.fromJson(
        entry({
          'amount': '700.0000',
          'transactionId': 't',
          'accountId': 'a',
          'costBasis': '600.0000',
          'gain': '-100.0000',
        }),
      );

      expect(read.amount, '700.0000');
      expect(read.movedMoney, isTrue);
      expect(read.gain, '-100.0000');
      expect(isLoss(read.gain!), isTrue);
      expect(isLoss('0.0000'), isFalse);
      expect(() => MetalEntry.fromJson(entry({'amount': 700})), throwsA(isA<UnexpectedJson>()));
    });

    test(
      'a sale is sent as strings, whole when there is no quantity, alone when there is no account',
      () {
        expect(saleBody(date: CalendarDate(2026, 8, 20), amount: ' 500 '), {
          'date': '2026-08-20',
          'amount': '500',
        });
        final part = saleBody(
          date: CalendarDate(2026, 8, 20),
          amount: '500.50',
          quantity: ' 4 ',
          intoAccountId: 'acc-0001',
        );
        expect(part, {
          'date': '2026-08-20',
          'amount': '500.50',
          'quantity': '4',
          'intoAccountId': 'acc-0001',
        });
        expect(part['amount'], isA<String>());
      },
    );

    test('a purchase names an account only with a price', () {
      final day = CalendarDate(2026, 8, 20);

      expect(
        metalEntryBody(kind: MetalEntryKind.bought, date: day, quantity: '1', fromAccountId: 'a'),
        {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '1'},
      );
      expect(
        metalEntryBody(
          kind: MetalEntryKind.bought,
          date: day,
          quantity: '1',
          amount: '2400',
          fromAccountId: 'a',
        ),
        {
          'kind': 'BOUGHT',
          'date': '2026-08-20',
          'quantity': '1',
          'amount': '2400',
          'fromAccountId': 'a',
        },
      );
    });

    test('a new holding says what was paid only when it was typed', () {
      const form = AssetForm(
        name: 'Coins',
        kind: 'PRECIOUS_METAL',
        valuation: 'MANUAL',
        value: '100',
        valueAsOf: '2026-08-20',
        metal: 'GOLD',
        quantity: '1',
        purity: '1',
      );

      expect(createAssetBody(form).containsKey('paid'), isFalse);
      final paid = createAssetBody(
        const AssetForm(
          name: 'Coins',
          kind: 'PRECIOUS_METAL',
          valuation: 'MANUAL',
          value: '100',
          valueAsOf: '2026-08-20',
          metal: 'GOLD',
          quantity: '1',
          purity: '1',
          paid: ' 90 ',
          paidFromAccountId: 'acc-0001',
        ),
      );
      expect(paid['paid'], '90');
      expect(paid['paidFromAccountId'], 'acc-0001');
    });

    test('the server has Sell once its release notes list a release after 0.6.0', () {
      expect(serverHasSale(['0.6.0', '0.5.2']), isFalse);
      expect(serverHasSale(['0.6.1', '0.6.0']), isTrue);
      expect(serverHasSale(['0.7.0']), isTrue);
      expect(serverHasSale(['1.0.0']), isTrue);
      expect(serverHasSale(['0.6.1-rc.1']), isTrue);
      expect(serverHasSale(const []), isFalse);
      expect(serverHasSale(['latest', '']), isFalse);
    });

    test('a sale answer says whether money moved', () {
      Map<String, Object?> answer(Map<String, Object?> more) => {
        'assetId': 'a',
        'date': '2026-08-20',
        'received': '500.0000',
        'currency': 'USD',
        'soldOut': false,
        ...more,
      };

      expect(AssetSale.fromJson(answer({})).moved, isFalse);
      expect(AssetSale.fromJson(answer({'transactionId': 't', 'accountId': 'a'})).moved, isTrue);
      expect(() => AssetSale.fromJson(answer({'received': 500})), throwsA(isA<UnexpectedJson>()));
    });

    test('sold assets are listed newest sale first, a holding with no day last', () {
      Asset sold(String id, String? on) =>
          Asset.fromJson({...asset, 'id': id, 'sold': true, 'soldOn': on});

      expect(
        [
          for (final a in soldOf([
            sold('old', '2026-01-01'),
            sold('none', null),
            sold('new', '2026-08-01'),
          ], 'OTHER'))
            a.id,
        ],
        ['new', 'old', 'none'],
      );
    });
  });

  group('the screens', () {
    late SaleFake fake;

    Future<Plans> openAssets(
      WidgetTester tester, {
      String who = 'owner',
      String state = 'plans',
      SaleFake? sale,
    }) {
      fake = sale ?? SaleFake(canWrite: who != 'viewer');
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: state,
        prepare: (server) {
          fake.installOn(server);
          server.metalHistory = metalHistoryShape();
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
        },
      );
    }

    Future<Plans> openHolding(
      WidgetTester tester, {
      String who = 'owner',
      String state = 'plans',
      SaleFake? sale,
    }) async {
      final p = await openAssets(tester, who: who, state: state, sale: sale);
      await toggleMetal(tester, 'GOLD');
      await tapVisible(tester, find.bySemanticsLabel('Buy and sell, Gold sovereigns'));
      return p;
    }

    Finder text(String t) => find.text(t);
    Finder said(String t) => find.textContaining(t);

    Future<void> choose(WidgetTester tester, String label, String option) async {
      await tapVisible(tester, find.widgetWithText(DropdownButtonFormField<String?>, label));
      await tester.tap(find.text(option).last);
      await tester.pumpAndSettle();
    }

    Future<void> confirm(WidgetTester tester, String action) => tapVisible(
      tester,
      find.descendant(of: find.byType(AlertDialog), matching: find.text(action)),
    );

    Future<void> fill(WidgetTester tester, Map<int, String> fields) async {
      for (final MapEntry(:key, :value) in fields.entries) {
        await tester.enterText(find.byType(TextFormField).at(key), value);
      }
      await tester.pumpAndSettle();
    }

    Future<void> openSell(Plans p) async {
      await p.press('Sell');
    }

    group('the holding', () {
      testWidgets('replaces Bought and sold, and lists purchases and sales newest first', (
        tester,
      ) async {
        final p = await openHolding(tester);

        expect(text('Bought and sold'), findsNothing);
        expect(text('Gold sovereigns'), findsOneWidget);
        expect(text('79.88 g'), findsOneWidget);
        expect(text('History'), findsOneWidget);
        final rows = [
          for (final t in ['Sold 10 g', 'Bought 40 g', 'Bought 0.5 g', 'Owned before Jan 15, 2026'])
            find.text(t, skipOffstage: false),
        ];
        for (final r in rows) {
          await revealIn(tester, r.first);
          expect(r, findsOneWidget, reason: '$r');
        }
        final tops = [for (final r in rows) tester.getTopLeft(r.first).dy];
        expect(tops, [...tops]..sort());
        // The price, the account and the gain, when there are any.
        expect(text(r'Received $700.00'), findsOneWidget);
        expect(text('Into Emergency Fund'), findsOneWidget);
        expect(text(r'Gain $100.00.'), findsOneWidget);
        expect(text(r'Paid $2,400.00'), findsOneWidget);
        expect(text('From Everyday Checking'), findsOneWidget);
        // An entry from before has neither a price nor an account.
        expect(text(r'Paid $0.00'), findsNothing);
        expect(p.server.misses, isEmpty);
        expect(p.writes, isEmpty);
      });

      testWidgets('shows a loss under its own word, as the size of it', (tester) async {
        fake = SaleFake();
        fake.entries.first['gain'] = '-50.0000';
        await openHolding(tester, sale: fake);

        expect(text(r'Loss $50.00.'), findsOneWidget);
        expect(text(r'Gain $100.00.'), findsNothing);
        expect(said(r'-$'), findsNothing);
      });
    });

    group('Sell', () {
      testWidgets(
        'part of a holding into an account: strings, the account, a gain in the snackbar',
        (tester) async {
          fake = SaleFake()..nextGain = '100.0000';
          final p = await openHolding(tester, sale: fake);
          final before = p.server.served
              .where((s) => s == 'GET /api/accounts?includeArchived=true&page=0&size=200')
              .length;

          await openSell(p);
          expect(text('Sell Gold sovereigns'), findsOneWidget);
          // Open accounts in the asset's currency only: the Euro account is never offered.
          await tapVisible(tester, find.widgetWithText(DropdownButtonFormField<String?>, 'Into'));
          expect(find.text('Everyday Checking'), findsWidgets);
          expect(find.text('Euro savings'), findsNothing);
          await tester.tap(find.text('Everyday Checking').last);
          await tester.pumpAndSettle();
          expect(text("The amount is added to this account's balance."), findsOneWidget);
          await fill(tester, {0: '4', 1: '700'});
          await p.press('Sell');

          expect(fake.bodies, [
            {'date': '2026-08-20', 'amount': '700', 'quantity': '4', 'intoAccountId': 'acc-0001'},
          ]);
          expect(fake.bodies.single, isA<Map<String, Object?>>());
          expect((fake.bodies.single! as Map)['amount'], isA<String>());
          expect(
            find.text(r'Sold Gold sovereigns for $700.00 into Everyday Checking. Gain $100.00.'),
            findsOneWidget,
          );
          // What is left is the server's: the holding reads it, the History has the sale.
          expect(text('75.88 g'), findsOneWidget);
          // The accounts are asked again, and the server's balance moved.
          expect(
            p.server.served
                .where((s) => s == 'GET /api/accounts?includeArchived=true&page=0&size=200')
                .length,
            greaterThan(before),
          );
          expect(fake.moved['acc-0001'], Decimal.parse('700'));
          expect(p.writes, ['POST /api/assets/ast-0002/sale']);
        },
      );

      testWidgets(
        'all of it, to no account: no quantity sent, and the screen says no money moved',
        (tester) async {
          final p = await openHolding(tester);

          await openSell(p);
          expect(text('Leave blank to sell all 79.88 g.'), findsOneWidget);
          // The note, before anything is chosen, and again in the snackbar.
          expect(text('No money will move. This records the sale only.'), findsOneWidget);
          await fill(tester, {1: '5000'});
          await p.press('Sell');

          expect(fake.bodies, [
            {'date': '2026-08-20', 'amount': '5000'},
          ]);
          expect(find.text(r'Sold Gold sovereigns for $5,000.00. No money moved.'), findsOneWidget);
          expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
          // Sold out: the holding is at nothing, listed as sold, and Sell is gone (Add more stays).
          expect(text('0 g'), findsOneWidget);
          expect(text("You've sold all of this. Add more to hold it again."), findsOneWidget);
          expect(find.widgetWithText(FilledButton, 'Sell'), findsNothing);
          expect(find.widgetWithText(OutlinedButton, 'Add more'), findsOneWidget);
        },
      );

      testWidgets('leaves out the gain when the server did not know the cost', (tester) async {
        final p = await openHolding(tester);

        await openSell(p);
        await fill(tester, {0: '1', 1: '100'});
        await p.press('Sell');

        expect(find.text(r'Sold Gold sovereigns for $100.00. No money moved.'), findsOneWidget);
        expect(said('No money moved. Gain'), findsNothing);
        expect(said('No money moved. Loss'), findsNothing);
      });

      testWidgets('says a loss, as the size of it', (tester) async {
        fake = SaleFake()..nextGain = '-25.5000';
        final p = await openHolding(tester, sale: fake);

        await openSell(p);
        await fill(tester, {0: '1', 1: '100'});
        await p.press('Sell');

        expect(
          find.text(r'Sold Gold sovereigns for $100.00. No money moved. Loss $25.50.'),
          findsOneWidget,
        );
      });

      testWidgets('sends nothing for a bad quantity, no amount, or an account with nothing', (
        tester,
      ) async {
        final p = await openHolding(tester);
        await openSell(p);

        await fill(tester, {0: '1.1234567', 1: '5'});
        await p.press('Sell');
        expect(said('Enter a weight above zero'), findsOneWidget);

        await fill(tester, {0: '', 1: ''});
        await p.press('Sell');
        expect(said('This field is required.'), findsOneWidget);

        await choose(tester, 'Into', 'Everyday Checking');
        await fill(tester, {1: '0'});
        await p.press('Sell');
        expect(text('An account needs an amount above zero.'), findsOneWidget);

        expect(fake.bodies, isEmpty);
        expect(p.writes, isEmpty);
      });

      testWidgets('offers no day after today', (tester) async {
        final p = await openHolding(tester);
        await openSell(p);

        await tapVisible(tester, find.text('Aug 20, 2026'));
        expect(find.byType(DatePickerDialog), findsOneWidget);
        // The 21st is not selectable: tapping it leaves the date alone.
        await tester.tap(
          find.descendant(of: find.byType(DatePickerDialog), matching: find.text('21')),
        );
        await tester.tap(find.text('OK'));
        await tester.pumpAndSettle();
        await fill(tester, {1: '10'});
        await p.press('Sell');

        expect((fake.bodies.single! as Map)['date'], '2026-08-20');
      });

      testWidgets('says each refusal in words', (tester) async {
        final p = await openHolding(tester);
        for (final (status, body, words) in <(int, Map<String, Object?>, String)>[
          (
            400,
            {
              'code': 'metal-quantity-negative',
              'params': {'date': '2026-07-01'},
            },
            "You'd hold less than zero on Jul 1, 2026. Check the dates and weights.",
          ),
          (
            400,
            {
              'code': 'metal-quantity-negative',
              'params': {'date': '2026-07-01', 'short': '12.5'},
            },
            "You'd be 12.5 g short on Jul 1, 2026. Check the dates and weights.",
          ),
          (
            400,
            {
              'code': 'validation-failed',
              'params': {'field': 'intoAccountId', 'reason': 'currency-mismatch'},
            },
            "The currencies don't match, so nothing was saved. No exchange rate is guessed.",
          ),
          (409, {'code': 'asset-already-sold'}, 'This is already sold. Undo the sale first.'),
          (
            409,
            {'code': 'record-busy'},
            'Someone else is changing this right now. Nothing has been saved — try again in a moment.',
          ),
          (
            409,
            {'code': 'stale-version'},
            'Somebody else changed this while you were editing it. Nothing has been saved.',
          ),
        ]) {
          await openSell(p);
          await fill(tester, {0: '1', 1: '100'});
          fake.refuseNext = (status: status, body: body);
          await p.press('Sell');

          expect(said(words), findsOneWidget, reason: words);
          // One refusal, one message: nothing under a field repeats it (#105).
          expect(said('was not accepted'), findsNothing);
          // The sheet stays, so the person can fix it.
          expect(text('Sell Gold sovereigns'), findsOneWidget);
          await tester.tap(find.byTooltip('Cancel'));
          await tester.pumpAndSettle();
        }
        expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
      });

      testWidgets('a home, car or other asset is sold whole, from its row', (tester) async {
        final p = await openAssets(tester);

        await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
        await tapVisible(tester, find.bySemanticsLabel('Sell 1968 Gibson guitar'));
        expect(text('Sell 1968 Gibson guitar'), findsOneWidget);
        expect(
          text('The whole asset is sold. It moves to Sold and keeps its history.'),
          findsOneWidget,
        );
        // No quantity: whole only. The first field is what you got.
        expect(find.byType(TextFormField), findsOneWidget);
        await choose(tester, 'Into', 'Emergency Fund');
        await fill(tester, {0: '4000'});
        await p.press('Sell');

        expect(fake.bodies, [
          {'date': '2026-08-20', 'amount': '4000', 'intoAccountId': 'acc-0002'},
        ]);
        expect(
          find.text(r'Sold 1968 Gibson guitar for $4,000.00 into Emergency Fund.'),
          findsOneWidget,
        );
        // It left the active list and is under Sold.
        expect(text('Sold'), findsOneWidget);
        expect(text(r'Sold Aug 18, 2026 for $4,000.00'), findsOneWidget);
        expect(fake.moved['acc-0002'], Decimal.parse('4000'));
      });

      testWidgets('writes are off while the phone knows it is offline, and are never queued', (
        tester,
      ) async {
        final p = await openHolding(tester);

        await p.goOffline();

        final sell = find.widgetWithText(FilledButton, 'Sell');
        await revealIn(tester, sell);
        expect(tester.widget<FilledButton>(sell).onPressed, isNull);
        expect(
          tester.widget<OutlinedButton>(find.widgetWithText(OutlinedButton, 'Add more')).onPressed,
          isNull,
        );
        expect(fake.bodies, isEmpty);
        // What was loaded stays.
        expect(text('79.88 g'), findsOneWidget);
      });
    });

    group('Add more', () {
      testWidgets('with a price and a From account', (tester) async {
        final p = await openHolding(tester);

        await p.press('Add more');
        expect(text('Add more Gold sovereigns'), findsOneWidget);
        expect(text('No money will move. This records the purchase only.'), findsOneWidget);
        await choose(tester, 'From', 'Everyday Checking');
        expect(text("The amount is taken out of this account's balance."), findsOneWidget);
        await fill(tester, {0: '2', 1: '300'});
        await p.press('Add');

        expect(fake.bodies, [
          {
            'kind': 'BOUGHT',
            'date': '2026-08-20',
            'quantity': '2',
            'amount': '300',
            'fromAccountId': 'acc-0001',
          },
        ]);
        expect(find.text(r'Added 2 g. $300.00 paid from Everyday Checking.'), findsOneWidget);
        expect(text('81.88 g'), findsOneWidget);
        expect(fake.moved['acc-0001'], Decimal.parse('-300'));
        expect(p.writes, ['POST /api/assets/ast-0002/metal-entries']);
      });

      testWidgets('with no price: nothing but the weight is sent, and no money moves', (
        tester,
      ) async {
        final p = await openHolding(tester);

        await p.press('Add more');
        await fill(tester, {0: '0.125'});
        await p.press('Add');

        expect(fake.bodies, [
          {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '0.125'},
        ]);
        expect(find.text('Added 0.125 g. No money moved.'), findsOneWidget);
        expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
      });

      testWidgets('an account with no price is refused before anything is sent', (tester) async {
        final p = await openHolding(tester);

        await p.press('Add more');
        await choose(tester, 'From', 'Emergency Fund');
        await fill(tester, {0: '1'});
        await p.press('Add');

        expect(text('An account needs an amount above zero.'), findsOneWidget);
        expect(fake.bodies, isEmpty);
      });

      testWidgets('says the refusals', (tester) async {
        final p = await openHolding(tester);

        await p.press('Add more');
        await fill(tester, {0: '1', 1: '10'});
        fake.refuseNext = (status: 409, body: {'code': 'asset-limit-reached'});
        await p.press('Add');

        expect(said('as many assets'), findsOneWidget);
        expect(fake.writes.length, 1);
      });
    });

    group('the opening entry', () {
      testWidgets('says what was paid, and says no money moves', (tester) async {
        final p = await openHolding(tester);

        await tapVisible(
          tester,
          find.bySemanticsLabel('Set what you paid, 49.38 g owned before Jan 15, 2026'),
        );
        expect(text('This records the price only. No money moves.'), findsOneWidget);
        await fill(tester, {0: '2000'});
        await p.press('Save');

        expect(fake.bodies, [
          {'amount': '2000'},
        ]);
        expect(p.writes, ['PATCH /api/assets/ast-0002/metal-entries/ent-0001']);
        expect(find.text('Saved. What you paid is recorded.'), findsOneWidget);
        expect(text(r'Paid $2,000.00'), findsOneWidget);
        // No account was named, so none was touched.
        expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
      });
    });

    group('undo and delete', () {
      testWidgets('undoing a sale says which account the money leaves, then removes only that', (
        tester,
      ) async {
        final p = await openHolding(tester);

        await tapVisible(tester, find.bySemanticsLabel('Undo Sold 10 g, Jul 1, 2026'));
        expect(text('Undo this sale?'), findsOneWidget);
        expect(
          text(r'10 g is added back, and $700.00 comes out of Emergency Fund.'),
          findsOneWidget,
        );
        await tapVisible(tester, find.text('Cancel'));
        expect(p.writes, isEmpty);

        await tapVisible(tester, find.bySemanticsLabel('Undo Sold 10 g, Jul 1, 2026'));
        await confirm(tester, 'Undo sale');

        expect(p.writes, ['DELETE /api/assets/ast-0002/metal-entries/ent-0004']);
        expect(find.text('Sale undone. You now hold 89.88 g.'), findsOneWidget);
        expect(fake.moved['acc-0002'], Decimal.parse('-700'));
        expect(text('Sold 10 g'), findsNothing);
      });

      testWidgets('deleting a purchase says the money goes back into its account', (tester) async {
        final p = await openHolding(tester);

        await tapVisible(tester, find.bySemanticsLabel('Delete Bought 40 g, May 12, 2026'));
        expect(text('Delete this purchase?'), findsOneWidget);
        expect(
          text(r'40 g is removed, and $2,400.00 goes back into Everyday Checking.'),
          findsOneWidget,
        );
        await confirm(tester, 'Delete');

        expect(p.writes, ['DELETE /api/assets/ast-0002/metal-entries/ent-0003']);
        expect(find.text('Deleted. You now hold 39.88 g.'), findsOneWidget);
        expect(fake.moved['acc-0001'], Decimal.parse('2400'));
      });

      testWidgets('an entry that moved no money says no money moves', (tester) async {
        final p = await openHolding(tester);

        await tapVisible(tester, find.bySemanticsLabel('Delete Bought 0.5 g, Mar 2, 2026'));
        expect(text('0.5 g bought on Mar 2, 2026 is removed. No account changes.'), findsOneWidget);
        await confirm(tester, 'Delete');

        expect(p.writes, ['DELETE /api/assets/ast-0002/metal-entries/ent-0002']);
        expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
      });

      testWidgets('says each refusal, and changes nothing', (tester) async {
        final p = await openHolding(tester);
        for (final (label, action, status, body, words)
            in <(String, String, int, Map<String, Object?>, String)>[
              (
                'Undo Sold 10 g, Jul 1, 2026',
                'Undo sale',
                409,
                {'code': 'asset-sale-settled'},
                "The deposit is matched to your bank, so it can't be undone here.",
              ),
              (
                'Delete Bought 40 g, May 12, 2026',
                'Delete',
                409,
                {'code': 'asset-purchase-settled'},
                "The payment is matched to your bank, so it can't be undone here.",
              ),
              (
                'Delete Bought 40 g, May 12, 2026',
                'Delete',
                400,
                {
                  'code': 'metal-quantity-negative',
                  'params': {'date': '2026-07-01'},
                },
                "You'd hold less than zero on Jul 1, 2026. Check the dates and weights.",
              ),
              (
                'Delete Bought 40 g, May 12, 2026',
                'Delete',
                400,
                {
                  'code': 'metal-quantity-negative',
                  'params': {'date': '2026-07-01', 'short': '30'},
                },
                "You'd be 30 g short on Jul 1, 2026. Check the dates and weights.",
              ),
              (
                'Delete Bought 40 g, May 12, 2026',
                'Delete',
                409,
                {'code': 'record-busy'},
                'Someone else is changing this right now. Nothing has been saved — try again in a moment.',
              ),
            ]) {
          fake.refuseNext = (status: status, body: body);
          await tapVisible(tester, find.bySemanticsLabel(label));
          await confirm(tester, action);

          expect(said(words), findsOneWidget, reason: words);
          expect(text('79.88 g'), findsOneWidget);
          expect(text('Sold 10 g'), findsOneWidget);
          expect(text('Bought 40 g'), findsOneWidget);
        }
        expect(fake.moved.values.every((d) => d == Decimal.zero), isTrue);
        expect(p.server.misses, isEmpty);
      });
    });

    group('a VIEWER', () {
      testWidgets('reads the history and has no action', (tester) async {
        final p = await openHolding(tester, who: 'viewer', state: 'viewer');

        expect(text('79.88 g'), findsOneWidget);
        await revealIn(tester, find.text('Sold 10 g').first);
        expect(text('Sold 10 g'), findsOneWidget);
        expect(text(r'Gain $100.00.'), findsOneWidget);
        for (final none in ['Sell', 'Add more', 'Delete', 'Undo sale', 'Set what you paid']) {
          expect(find.text(none, skipOffstage: false), findsNothing, reason: none);
        }
        expect(p.server.authorizations.last, 'Bearer fixture-token-viewer');
        expect(p.writes, isEmpty);
      });

      testWidgets('sees no Sell or Undo on the list either, only the links', (tester) async {
        final p = await openAssets(
          tester,
          who: 'viewer',
          state: 'viewer',
          sale: SaleFake(canWrite: false, guitarSold: true),
        );

        await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
        expect(text(r'Sold Aug 18, 2026 for $4,000.00'), findsOneWidget);
        expect(find.text('Undo sale', skipOffstage: false), findsNothing);
        expect(find.text('Sell', skipOffstage: false), findsNothing);
        expect(p.writes, isEmpty);
      });
    });

    group('the account is preselected when only one fits (#105)', () {
      Future<Plans> openSellWith(WidgetTester tester, {required bool one}) async {
        final p = await openHolding(tester, sale: SaleFake(oneUsdAccount: one));
        await openSell(p);
        return p;
      }

      testWidgets('Sell chooses Into, says the money moves, and keeps No account', (tester) async {
        final p = await openSellWith(tester, one: true);

        expect(text("The amount is added to this account's balance."), findsOneWidget);
        expect(text('No money will move. This records the sale only.'), findsNothing);
        await fill(tester, {0: '4', 1: '700'});
        await p.press('Sell');
        expect(fake.bodies, [
          {'date': '2026-08-20', 'amount': '700', 'quantity': '4', 'intoAccountId': 'acc-0001'},
        ]);
      });

      testWidgets('Sell sends no account once the person picks No account', (tester) async {
        final p = await openSellWith(tester, one: true);

        await choose(tester, 'Into', 'No account');
        expect(text('No money will move. This records the sale only.'), findsOneWidget);
        await fill(tester, {0: '4', 1: '700'});
        await p.press('Sell');
        expect(fake.bodies, [
          {'date': '2026-08-20', 'amount': '700', 'quantity': '4'},
        ]);
      });

      testWidgets('Sell chooses nothing with two open accounts in the currency', (tester) async {
        await openSellWith(tester, one: false);

        expect(text('No money will move. This records the sale only.'), findsOneWidget);
      });

      testWidgets('Add more: a blank price is No account, and submits without one', (tester) async {
        fake = SaleFake(oneUsdAccount: true);
        final p = await openHolding(tester, sale: fake);
        await p.press('Add more');

        expect(text('No money will move. This records the purchase only.'), findsOneWidget);
        await fill(tester, {0: '2'});
        await p.press('Add');
        expect(fake.bodies, [
          {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '2'},
        ]);
      });

      testWidgets('Add more: typing a price selects the account, clearing it returns to none', (
        tester,
      ) async {
        fake = SaleFake(oneUsdAccount: true);
        final p = await openHolding(tester, sale: fake);
        await p.press('Add more');

        await fill(tester, {1: '60'});
        expect(text("The amount is taken out of this account's balance."), findsOneWidget);
        await fill(tester, {0: '2'});
        await p.press('Add');
        expect(fake.bodies, [
          {
            'kind': 'BOUGHT',
            'date': '2026-08-20',
            'quantity': '2',
            'amount': '60',
            'fromAccountId': 'acc-0001',
          },
        ]);
      });

      testWidgets('Add more: clearing the price returns From to No account', (tester) async {
        fake = SaleFake(oneUsdAccount: true);
        final p = await openHolding(tester, sale: fake);
        await p.press('Add more');

        await fill(tester, {1: '60'});
        await fill(tester, {1: ''});
        expect(text('No money will move. This records the purchase only.'), findsOneWidget);
        expect(text("The amount is taken out of this account's balance."), findsNothing);
        expect(p.writes, isEmpty);
      });

      testWidgets('Add more: a From the person picked is never overwritten', (tester) async {
        fake = SaleFake(oneUsdAccount: true);
        final p = await openHolding(tester, sale: fake);
        await p.press('Add more');

        await choose(tester, 'From', 'Everyday Checking');
        await fill(tester, {1: '60'});
        await fill(tester, {1: ''});
        expect(text("The amount is taken out of this account's balance."), findsOneWidget);

        await choose(tester, 'From', 'No account');
        await fill(tester, {1: '60'});
        expect(text('No money will move. This records the purchase only.'), findsOneWidget);
        await fill(tester, {0: '2'});
        await p.press('Add');
        expect(fake.bodies, [
          {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '2', 'amount': '60'},
        ]);
      });
    });

    group('the Sold section', () {
      testWidgets('lists a sold asset with its day, amount and account, and Undo puts it back', (
        tester,
      ) async {
        final p = await openAssets(tester, sale: SaleFake(guitarSold: true));

        await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
        expect(text('Sold'), findsOneWidget);
        expect(text('1968 Gibson guitar'), findsOneWidget);
        expect(text(r'Sold Aug 18, 2026 for $4,000.00'), findsOneWidget);
        expect(text('Into Everyday Checking'), findsOneWidget);
        // It is not in the active list: no Edit, no Sell.
        expect(find.text('Edit', skipOffstage: false), findsNothing);

        await tapVisible(tester, find.bySemanticsLabel('Undo sale of 1968 Gibson guitar'));
        expect(text('Undo this sale?'), findsOneWidget);
        expect(
          text(
            r'1968 Gibson guitar is back in your assets, and $4,000.00 comes out of Everyday Checking.',
          ),
          findsOneWidget,
        );
        await confirm(tester, 'Undo sale');

        expect(p.writes, ['DELETE /api/assets/ast-0003/sale']);
        expect(
          find.text('Sale undone. 1968 Gibson guitar is back in your assets.'),
          findsOneWidget,
        );
        expect(fake.moved['acc-0001'], Decimal.zero);
        // Back in the active list.
        expect(text('Sold'), findsNothing);
        expect(find.bySemanticsLabel('Sell 1968 Gibson guitar'), findsOneWidget);
      });

      testWidgets('says no money moved for a sale that put none in an account', (tester) async {
        fake = SaleFake(guitarSold: true)
          ..guitarSoldTransaction = null
          ..guitarSoldAccount = null;
        await openAssets(tester, sale: fake);

        await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
        expect(text('No account changed'), findsOneWidget);
        await tapVisible(tester, find.bySemanticsLabel('Undo sale of 1968 Gibson guitar'));
        expect(
          text('1968 Gibson guitar is back in your assets. No account changes.'),
          findsOneWidget,
        );
      });

      testWidgets('says why an undo was refused', (tester) async {
        final p = await openAssets(tester, sale: SaleFake(guitarSold: true));

        await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
        fake.refuseNext = (status: 409, body: {'code': 'asset-sale-settled'});
        await tapVisible(tester, find.bySemanticsLabel('Undo sale of 1968 Gibson guitar'));
        await confirm(tester, 'Undo sale');

        expect(
          said("The deposit is matched to your bank, so it can't be undone here."),
          findsOneWidget,
        );
        expect(text(r'Sold Aug 18, 2026 for $4,000.00'), findsOneWidget);
        expect(p.writes, ['DELETE /api/assets/ast-0003/sale']);
        expect(fake.moved['acc-0001'], Decimal.parse('4000'));
      });

      testWidgets(
        'the name is the one way to its Value history, and Undo is the only button (#105)',
        (tester) async {
          await openAssets(tester, sale: SaleFake(guitarSold: true, valueRoutes: true));

          await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
          // No second, similar button on the sold row.
          expect(find.widgetWithText(TextButton, 'Value history'), findsNothing);
          expect(find.bySemanticsLabel('Undo sale of 1968 Gibson guitar'), findsOneWidget);
          expect(find.bySemanticsLabel('Value history, 1968 Gibson guitar'), findsOneWidget);

          await tapVisible(tester, find.bySemanticsLabel('Value history, 1968 Gibson guitar'));
          expect(find.text('Value history'), findsWidgets);
          expect(find.text('Undo sale'), findsNothing);
        },
      );

      testWidgets('a sold metal has the name as its link and no Buy and sell button beside it', (
        tester,
      ) async {
        await openAssets(tester, sale: SaleFake(goldSoldOut: true));

        expect(find.widgetWithText(TextButton, 'Buy and sell'), findsNothing);
        expect(find.bySemanticsLabel('Buy and sell, Gold sovereigns'), findsOneWidget);
      });

      testWidgets('a metal holding sold to nothing is listed there too, with its history', (
        tester,
      ) async {
        final p = await openAssets(tester, sale: SaleFake(goldSoldOut: true));

        expect(text('Sold'), findsOneWidget);
        expect(text('Gold sovereigns'), findsOneWidget);
        expect(text('Sold Aug 10, 2026'), findsOneWidget);
        await tapVisible(tester, find.bySemanticsLabel('Buy and sell, Gold sovereigns'));
        expect(text('0 g'), findsOneWidget);
        expect(text("You've sold all of this. Add more to hold it again."), findsOneWidget);
        // Its sales are entries: Undo is there.
        expect(find.bySemanticsLabel('Undo Sold 79.88 g, Aug 10, 2026'), findsOneWidget);
        expect(p.writes, isEmpty);
      });
    });

    group('a server a release behind', () {
      for (final release in <String?>['0.6.0', null]) {
        testWidgets('keeps Bought and sold and sends nothing new (${release ?? 'no notes'})', (
          tester,
        ) async {
          final p = await openAssets(tester, sale: SaleFake(release: release));

          // No Sell on a non-metal, the old link on a metal.
          await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
          expect(find.bySemanticsLabel('Sell 1968 Gibson guitar'), findsNothing);
          await tapVisible(tester, find.widgetWithText(Tab, 'Metals'));
          await toggleMetal(tester, 'GOLD');
          expect(find.bySemanticsLabel('Buy and sell, Gold sovereigns'), findsNothing);
          await tapVisible(tester, find.bySemanticsLabel('Bought and sold, Gold sovereigns'));

          expect(text('Bought and sold'), findsWidgets);
          expect(text('Add an entry'), findsOneWidget);
          expect(find.widgetWithText(FilledButton, 'Add more'), findsNothing);
          expect(find.text('Sell', skipOffstage: false), findsNothing);
          // The old form sends the old body: no price, no account.
          await tester.enterText(find.byType(TextFormField), '1');
          await tapVisible(tester, find.text('Add entry'));
          expect(fake.bodies, [
            {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '1'},
          ]);
          expect(
            p.server.served.where((s) => s.contains('/sale') || s.contains('status=')),
            isEmpty,
          );
        });
      }

      testWidgets('the Add an asset sheet does not ask what you paid', (tester) async {
        await openAssets(tester, sale: SaleFake(release: '0.6.0'));

        await tapVisible(tester, find.text('Add an asset').first);
        await tapVisible(
          tester,
          find.widgetWithText(DropdownButtonFormField<String>, 'What it is'),
        );
        await tester.tap(find.text('Precious metals').last);
        await tester.pumpAndSettle();

        expect(text('What you paid (optional)'), findsNothing);
        expect(find.widgetWithText(DropdownButtonFormField<String?>, 'From'), findsNothing);
      });
    });

    group('Add an asset (a metal)', () {
      testWidgets('can say what you paid and from which account', (tester) async {
        final p = await openAssets(tester);

        await tapVisible(tester, find.text('Add an asset').first);
        await tapVisible(
          tester,
          find.widgetWithText(DropdownButtonFormField<String>, 'What it is'),
        );
        await tester.tap(find.text('Precious metals').last);
        await tester.pumpAndSettle();
        await tester.enterText(find.widgetWithText(TextFormField, 'Name'), 'Coins');
        await tapVisible(tester, find.widgetWithText(DropdownButtonFormField<String>, 'Metal'));
        await tester.tap(find.text('Silver').last);
        await tester.pumpAndSettle();
        await tester.enterText(find.widgetWithText(TextFormField, 'Weight'), '10');
        await tester.enterText(find.widgetWithText(TextFormField, 'Purity'), '0.999');
        await tapVisible(tester, find.text('What you paid (optional)'));
        expect(text('No money will move. This records the purchase only.'), findsOneWidget);
        await tester.enterText(find.widgetWithText(TextFormField, 'Value'), '250');
        await tester.enterText(
          find.widgetWithText(TextFormField, 'What you paid (optional)'),
          '240',
        );
        await choose(tester, 'From', 'Emergency Fund');
        await tapVisible(tester, find.widgetWithText(FilledButton, 'Add an asset'));

        expect(fake.bodies, hasLength(1));
        final body = fake.bodies.single! as Map<String, Object?>;
        expect(body['paid'], '240');
        expect(body['paidFromAccountId'], 'acc-0002');
        expect(body['metal'], 'SILVER');
        expect(p.writes, ['POST /api/assets']);
      });
    });
  });
}
