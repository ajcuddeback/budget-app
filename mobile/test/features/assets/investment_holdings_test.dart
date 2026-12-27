import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/investment.dart';
import 'package:budget_owl/features/assets/presentation/investment_holdings_screen.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/investment_shape.dart';
import '../plans_harness.dart';

/// An investment's holdings (#99): the models at the boundary, and the Holdings screen through the
/// widget tree. The holdings routes are hand-written shapes (`investment_shape.dart`) with the
/// figures the backend generates for the web; the rest of the app is what the real API recorded.
void main() {
  group('the models', () {
    JsonMap body() => InvestmentFake().holdings;

    test("keep every quantity, price and amount as the server's string", () {
      final holdings = Holdings.fromJson(body());

      expect(holdings.total, '19680.3600');
      expect([for (final p in holdings.positions) p.symbol], ['AAPL', 'BND', 'VTI']);
      expect(holdings.positions.last.quantity, '42.50000000');
      expect(holdings.positions.first.price!.source, 'FEED');
      expect(holdings.cash!.isCash, isTrue);
      expect(holdings.all.length, 4);
      expect(
        [for (final a in holdings.allocation) a.share],
        ['0.1369', '0.2200', '0.5796', '0.0635'],
      );
    });

    test('refuse a quantity or an amount sent as a number', () {
      final number = body();
      ((number['positions']! as List<Object?>).first! as Map<String, Object?>)['quantity'] = 12;
      expect(() => Holdings.fromJson(number), throwsA(isA<UnexpectedJson>()));

      final total = body()..['total'] = 19680.36;
      expect(() => Holdings.fromJson(total), throwsA(isA<UnexpectedJson>()));

      final exponent = body();
      ((exponent['positions']! as List<Object?>).first! as Map<String, Object?>)['quantity'] =
          '1e5';
      expect(() => Holdings.fromJson(exponent), throwsA(isA<UnexpectedJson>()));
    });

    test('read a type a newer server adds as Other, rather than refusing the screen', () {
      final newer = body();
      ((newer['positions']! as List<Object?>).first! as Map<String, Object?>)['type'] = 'CRYPTO';
      (newer['allocation']! as List<Object?>).add({
        'type': 'CRYPTO',
        'value': '1.0000',
        'share': '0.0001',
      });

      final holdings = Holdings.fromJson(newer);

      expect(holdings.positions.first.type, 'OTHER');
      expect(holdings.allocation.last.type, 'OTHER');
    });

    test('check what a member types before it is sent', () {
      expect(validShares('12.5'), isTrue);
      expect(validShares('0.00000001'), isTrue);
      expect(validShares('0'), isFalse);
      expect(validShares('1.123456789'), isFalse);
      expect(validShares('-3'), isFalse);
      expect(validShares('1,5'), isFalse);
      expect(validPrice('224.53'), isTrue);
      expect(validPrice('224.53001'), isFalse);
      expect(validPrice('0'), isFalse);
      expect(validTicker('BRK.B'), isTrue);
      expect(validTicker('vti'), isTrue);
      expect(validTicker('NOT A TICKER'), isFalse);
      expect(validTicker('A' * 16), isFalse);
    });

    test('read an entry from a server a release behind as no opening entry', () {
      final entry = InvestmentEntry.fromJson({
        'id': 'ive-1',
        'kind': 'BOUGHT',
        'date': '2026-03-02',
        'quantity': '40.00000000',
        'source': 'MANUAL',
      });

      expect(entry.opening, isFalse);
    });

    test('state a share as a whole percent, worked out in decimals', () {
      expect(shareText('0.5796', 'en'), '58%');
      expect(shareText('0.0635', 'en'), '6%');
      expect(shareText('1.0000', 'en'), '100%');
    });
  });

  group('the screen', () {
    late InvestmentFake fake;
    late FixtureServer server;

    Future<Plans> open(WidgetTester tester, {InvestmentFake? investments, String who = 'owner'}) {
      fake = investments ?? InvestmentFake(canWrite: who != 'viewer');
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: who == 'viewer' ? 'viewer' : 'plans',
        prepare: (s) {
          server = s;
          fake.installOn(s);
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
          await tapVisible(tester, find.widgetWithText(Tab, 'Investments'));
          await tapVisible(tester, find.widgetWithText(TextButton, 'Holdings').first);
        },
      );
    }

    testWidgets('shows the value, where it came from, by type, and each holding', (tester) async {
      await open(tester);

      expect(find.byType(InvestmentHoldingsScreen), findsOneWidget);
      expect(find.text('Retirement brokerage'), findsWidgets);
      expect(find.text(r'$19,680.36'), findsWidgets);
      expect(find.text('From what it holds'), findsWidgets);
      expect(fake.ranges, ['1m']);
      await revealIn(tester, find.text('Fund · 58%'));
      expect(find.text(r'$11,407.00', skipOffstage: false), findsWidgets);
      await revealIn(tester, find.text('VTI'));
      expect(find.text('Vanguard Total Stock Market · Fund', skipOffstage: false), findsOneWidget);
      expect(find.text('42.5 shares', skipOffstage: false), findsOneWidget);
      expect(find.textContaining('closing price', skipOffstage: false), findsOneWidget);
      expect(find.text(r'Up $565.25', skipOffstage: false), findsOneWidget);
      expect(find.text('Cash', skipOffstage: false), findsWidgets);
      expect(server.misses, isEmpty);
    });

    testWidgets('opens a holding with its entries, and an entry sends shares and moves no money', (
      tester,
    ) async {
      await open(tester);

      await revealIn(tester, find.text('VTI'));
      await tapVisible(tester, find.text('VTI'));
      expect(find.text('Bought 2.5'), findsOneWidget);
      // The entry it was added with says it was held by then, not that it was bought then (#90).
      expect(find.text('Owned before Mar 2, 2026'), findsOneWidget);
      expect(find.text('40 shares'), findsOneWidget);
      expect(find.text('Bought 40'), findsNothing);
      expect(find.textContaining('No money moves', skipOffstage: false), findsWidgets);

      await tester.enterText(find.widgetWithText(TextFormField, 'Shares or units'), '1.25');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add'));

      expect(fake.writes.single.$1, 'POST /api/assets/ast-0201/positions/pos-0001/entries');
      expect(fake.writes.single.$2, {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '1.25'});
      expect(find.text('Entry added.'), findsOneWidget);
    });

    testWidgets('says how many shares an entry would leave it short, and on which day (#90)', (
      tester,
    ) async {
      await open(tester);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'investment-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-01-01', 'short': '3.5'},
        },
      );

      await revealIn(tester, find.text('VTI'));
      await tapVisible(tester, find.text('VTI'));
      await tester.enterText(find.widgetWithText(TextFormField, 'Shares or units'), '500');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add'));

      expect(
        find.text('You’d be 3.5 shares short on Jan 1, 2026. Check the dates and amounts.'),
        findsOneWidget,
      );
    });

    testWidgets("says a cash shortfall as an amount, and an older server's refusal as before", (
      tester,
    ) async {
      await open(tester);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'investment-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-01-01', 'short': '40'},
        },
      );

      await revealIn(tester, find.text('Cash').last);
      await tapVisible(tester, find.text('Cash').last);
      await tester.enterText(find.byType(TextFormField).first, '5000');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add'));
      expect(find.textContaining(r'You’d be $40.00 short on Jan 1, 2026.'), findsOneWidget);

      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'investment-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-01-01'},
        },
      );
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add'));
      expect(find.textContaining('less than zero on Jan 1, 2026'), findsOneWidget);
    });

    testWidgets('refuses shares it cannot send, without asking the server', (tester) async {
      await open(tester);

      await revealIn(tester, find.text('VTI'));
      await tapVisible(tester, find.text('VTI'));
      await tester.enterText(find.widgetWithText(TextFormField, 'Shares or units'), '1.123456789');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add'));

      expect(find.text('Enter a number above zero, with up to 8 decimal places.'), findsOneWidget);
      expect(fake.writes, isEmpty);
    });

    testWidgets('adds a holding by ticker and shares', (tester) async {
      await open(tester);

      await revealIn(tester, find.widgetWithText(FilledButton, 'Add a holding'));
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add a holding'));
      await tester.enterText(find.widgetWithText(TextFormField, 'Ticker or fund code'), 'vxus');
      await tester.enterText(find.widgetWithText(TextFormField, 'Shares or units'), '10');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add holding'));

      final (route, sent) = fake.writes.single;
      expect(route, 'POST /api/assets/ast-0201/positions');
      expect(sent, containsPair('symbol', 'VXUS'));
      expect(sent, containsPair('quantity', '10'));
      expect(sent, containsPair('date', '2026-08-20'));
      expect((sent! as Map<String, Object?>).containsKey('price'), isFalse);
      expect(find.text('VXUS added.'), findsOneWidget);
    });

    testWidgets('a viewer reads the holdings and has nothing that writes', (tester) async {
      await open(tester, who: 'viewer');

      expect(find.text(r'$19,680.36'), findsWidgets);
      expect(find.widgetWithText(FilledButton, 'Add a holding'), findsNothing);
      await revealIn(tester, find.text('VTI'));
      await tapVisible(tester, find.text('VTI'));
      expect(find.text('Owned before Mar 2, 2026'), findsOneWidget);
      expect(find.widgetWithText(TextFormField, 'Shares or units'), findsNothing);
      expect(find.text('Delete holding'), findsNothing);
      expect(fake.writes, isEmpty);
    });

    testWidgets('a bank-valued investment says the bank sets its value', (tester) async {
      await open(tester, investments: InvestmentFake(bank: true));

      expect(
        find.text('Your bank sets this value on every sync. The holdings show what it’s made of.'),
        findsOneWidget,
      );
      expect(
        find.textContaining("Your bank's latest figure is", skipOffstage: false),
        findsWidgets,
      );
      expect(find.textContaining('no money moved', skipOffstage: false), findsNothing);

      // The bank's first figure is the opening entry, and still says it came from the bank (#90).
      await revealIn(tester, find.text('VTI'));
      await tapVisible(tester, find.text('VTI'));
      expect(find.text('Owned before Mar 2, 2026'), findsOneWidget);
      expect(find.text('40 shares · from your bank'), findsOneWidget);
      expect(find.text('Jun 3, 2026 · from your bank'), findsOneWidget);
    });

    testWidgets('a bank-valued investment says when the bank was last reached (#174)', (
      tester,
    ) async {
      await open(
        tester,
        investments: InvestmentFake(
          bank: true,
          bankCheck: {'checkedAt': '2026-08-20T10:00:00Z', 'failing': false},
        ),
      );

      // Dated and checked the same day: one line, the check.
      expect(find.textContaining('Checked with your bank today at'), findsWidgets);
      expect(find.textContaining("Your bank's latest figure is"), findsNothing);
    });

    testWidgets('a bank-valued investment says plainly when its bank cannot be reached (#174)', (
      tester,
    ) async {
      await open(
        tester,
        investments: InvestmentFake(
          bank: true,
          bankCheck: {'checkedAt': '2026-08-18T10:00:00Z', 'failing': true},
        ),
      );

      expect(find.text("Your bank's latest figure is from Aug 20, 2026"), findsWidgets);
      expect(
        find.text("Couldn't reach your bank since Aug 18, 2026. See Bank connections."),
        findsWidgets,
      );
    });

    testWidgets('a server a release behind shows the investment is not here, and nothing breaks', (
      tester,
    ) async {
      await open(tester, investments: InvestmentFake(unsupported: true));

      expect(find.text('That investment isn’t here.'), findsOneWidget);
    });
  });
}
