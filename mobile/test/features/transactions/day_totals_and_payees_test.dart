import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/transactions/domain/payee_history.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:budget_owl/shared/widgets/screen.dart' show Overline;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart' show withSyncedRow;
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

/// The three ledger additions of 0.9.0 on the phone (transactions.md, *Source, payee and day
/// totals*): the server's total on each day header, the *From your bank* / *Typed by hand* chips,
/// and *What was it?*'s categories from the payee's history. Everything is the demo's recording
/// unless a test says otherwise.
void main() {
  final l = AppLocalizationsEn();
  const greenfield = 'row-2026-08-20-acc-0001-out-92.15';
  const month = '/api/transactions?page=0&size=50&from=2026-08-01&to=2026-08-31';
  const history = '/api/transactions?size=20&payeeId=payee-greenfield-market';

  Future<FixtureServer> ledger(
    WidgetTester tester, {
    String state = 'demo',
    String who = 'owner',
    Object? Function(String path, Object? body)? transform,
  }) async {
    final server = FixtureServer.load('demo', state: state)..transform = transform;
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await openTab(tester, 'Transactions');
    return server;
  }

  Finder dayTotal(String said) => find.bySemanticsLabel('${l.transactions_dayTotal}, $said');

  /// Today's heading drawn bare, as it is with no total beside it.
  Finder todayHeading() =>
      find.byWidgetPredicate((w) => w is Overline && w.text.startsWith(l.transactions_today));
  Finder anyDayTotal() => find.bySemanticsLabel(RegExp('^${l.transactions_dayTotal}, '));

  /// Every ledger page as a server older than 0.9.0 answers it: no `dayTotals`.
  Object? withoutDayTotals(String path, Object? body) {
    if (path != '/api/transactions' || body is! Map) return null;
    return {...body as JsonMap}..remove('dayTotals');
  }

  group('the day total', () {
    testWidgets("is the server's figure, signed, on each day's header", (tester) async {
      await ledger(tester);

      expect(todayHeading(), findsNothing);
      expect(dayTotal(l.transactions_minus(r'$92.15')), findsOneWidget);
      expect(find.text(r'+$1,750.00'), findsOneWidget);
      // A day whose rows cancel out (August's transfer) says so, unsigned.
      expect(find.text(r'$0.00'), findsOneWidget);
    });

    testWidgets('is not drawn for a day in two currencies', (tester) async {
      await ledger(tester, state: 'crossed');

      // Today holds the dollars leaving and the euros arriving: a heading with no figure, and
      // none added up from the rows.
      expect(todayHeading(), findsOneWidget);
      expect(dayTotal(l.transactions_minus(r'$128.30')), findsOneWidget);
    });

    testWidgets('is not drawn on a server that sends none, and nor are the source chips', (
      tester,
    ) async {
      await ledger(tester, transform: withoutDayTotals);

      expect(find.text('Greenfield Market'), findsWidgets);
      expect(anyDayTotal(), findsNothing);
      expect(find.text(r'+$1,750.00'), findsNothing);
      expect(find.text(l.transactions_filter_fromBank), findsNothing);
      expect(find.text(l.transactions_filter_byHand), findsNothing);
    });
  });

  group('From your bank and Typed by hand', () {
    bool selected(WidgetTester tester, String label) =>
        tester.widget<FilterChip>(find.widgetWithText(FilterChip, label)).selected;

    testWidgets('From your bank sends source=BANK, and Clear filters takes it off', (tester) async {
      final server = await ledger(tester);

      await tapVisible(tester, find.widgetWithText(FilterChip, l.transactions_filter_fromBank));

      expect(server.served, contains('GET $month&source=BANK'));
      expect(selected(tester, l.transactions_filter_fromBank), isTrue);
      // Nothing in the demo came from a bank.
      expect(find.text(l.transactions_nothingMatches), findsOneWidget);

      await tapVisible(tester, find.widgetWithText(ActionChip, l.transactions_clearFilters));

      expect(selected(tester, l.transactions_filter_fromBank), isFalse);
      expect(find.text('Greenfield Market'), findsWidgets);
      expect(find.text(l.transactions_clearFilters), findsNothing);
    });

    testWidgets('Typed by hand sends source=HAND, and choosing it turns From your bank off', (
      tester,
    ) async {
      final server = await ledger(tester);

      await tapVisible(tester, find.widgetWithText(FilterChip, l.transactions_filter_fromBank));
      await tapVisible(tester, find.widgetWithText(FilterChip, l.transactions_filter_byHand));

      expect(server.served.last, isNot(contains('source=BANK')));
      expect(server.served, contains('GET $month&source=HAND'));
      expect(selected(tester, l.transactions_filter_byHand), isTrue);
      expect(selected(tester, l.transactions_filter_fromBank), isFalse);
      expect(find.text('Greenfield Market'), findsWidgets);

      // Tapped again, it is off: both kinds of row, the month as it was.
      final before = server.served.length;
      await tapVisible(tester, find.widgetWithText(FilterChip, l.transactions_filter_byHand));
      expect(selected(tester, l.transactions_filter_byHand), isFalse);
      expect(server.served.skip(before).where((s) => s.contains('source=')), isEmpty);
      expect(find.text(l.transactions_clearFilters), findsNothing);
    });
  });

  group("What was it? from the payee's history", () {
    Finder chip(String name) => inDetail(find.widgetWithText(ActionChip, name));

    testWidgets('offers the category the payee was filed under, then Other…', (tester) async {
      final server = await ledger(tester);

      await openRow(tester, 'Greenfield Market');

      expect(server.served, contains('GET $history'));
      expect(chip('Groceries'), findsOneWidget);
      expect(inDetail(find.text(l.transactions_panel_other)), findsOneWidget);
    });

    testWidgets("leaves out the row's own category", (tester) async {
      await ledger(tester);

      // August 12th's shop is already Groceries, and Greenfield was never anything else.
      await tapVisible(tester, find.textContaining('big shop').first);

      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsOneWidget);
      expect(inDetail(find.byType(ActionChip)), findsNothing);
    });

    testWidgets('a VIEWER is offered none, and nothing is asked', (tester) async {
      final server = await ledger(tester, state: 'viewer', who: 'viewer');

      await openRow(tester, 'Greenfield Market');

      expect(inDetail(find.text(l.transactions_panel_whatWasIt)), findsOneWidget);
      expect(inDetail(find.byType(ActionChip)), findsNothing);
      expect(server.served.where((s) => s.contains('payeeId=')), isEmpty);
    });

    testWidgets('a row with no payee is offered none, and nothing is asked', (tester) async {
      final server = await ledger(
        tester,
        transform: (path, body) {
          if (path != '/api/transactions' || body is! Map) return null;
          final page = body as JsonMap;
          return {
            ...page,
            'content': [
              for (final row in (page['content']! as List<Object?>).cast<JsonMap>())
                if (row['id'] == greenfield) {...row, 'payeeId': null} else row,
            ],
          };
        },
      );

      await openRow(tester, 'Greenfield Market');

      expect(inDetail(find.text(l.transactions_panel_other)), findsOneWidget);
      expect(inDetail(find.byType(ActionChip)), findsNothing);
      expect(server.served.where((s) => s.contains('payeeId=')), isEmpty);
    });

    testWidgets("picking one sends the edit form's own PATCH: the version and the category", (
      tester,
    ) async {
      // The recorded PATCH that files the pending shop under Groceries, made after the coffee was
      // deleted: the fake answers it only for exactly that body.
      final server = await ledger(tester, state: 'deleted');

      await openRow(tester, 'Greenfield Market');
      await tapVisible(tester, chip('Groceries'));

      expect(server.served, contains('PATCH /api/transactions/$greenfield'));
      expect(server.state, 'categorised');
      expect(find.text(l.transactions_updated), findsOneWidget);
    });

    testWidgets("a bank's row sends no amount, date or account with it", (tester) async {
      final bodies = <Object?>[];
      final server = await ledger(tester, state: 'deleted', transform: withSyncedRow);
      server.intercept = (method, uri, body) {
        if (method == 'PATCH') bodies.add(body);
        return null;
      };

      await openRow(tester, 'Greenfield Market');
      await tapVisible(tester, chip('Groceries'));

      expect(bodies, [
        {'version': 0, 'categoryId': 'cat-0006'},
      ]);
      expect(server.state, 'categorised');
    });
  });

  group('payeeCategories', () {
    Transaction row(String id, {String? payee = 'p', String? category, String? date}) =>
        Transaction.fromJson({
          'id': id,
          'accountId': 'a',
          'accountName': 'Everyday',
          'date': date ?? '2026-08-20',
          'amount': '-1.0000',
          'currency': 'USD',
          'payeeId': payee,
          'payeeName': 'Shop',
          'categoryId': category,
          'categoryName': category == null ? null : 'Name $category',
          'status': 'CLEARED',
          'transfer': false,
          'version': 0,
        });

    final mine = row('me', category: 'c0');

    List<String?> ids(List<Transaction> found) => [for (final t in found) t.categoryId];

    test('newest first, one per category, at most two', () {
      final found = payeeCategories(mine, [
        row('1', category: 'c1'),
        row('2', category: 'c1'),
        row('3', category: 'c2'),
        row('4', category: 'c3'),
      ]);
      expect(ids(found), ['c1', 'c2']);
    });

    test('not this row, not its category, not uncategorised, not archived', () {
      final found = payeeCategories(
        mine,
        [
          row('me', category: 'c9'),
          row('1', category: 'c0'),
          row('2'),
          row('3', category: 'gone'),
          row('4', category: 'c4'),
        ],
        archived: {'gone'},
      );
      expect(ids(found), ['c4']);
    });

    test("another payee's rows never count, whatever the server answered", () {
      final found = payeeCategories(mine, [
        row('1', payee: 'other', category: 'c1'),
        row('2', payee: null, category: 'c2'),
      ]);
      expect(found, isEmpty);
    });

    test('only a category the picker offers, without losing a place', () {
      final found = payeeCategories(
        mine,
        [row('1', category: 'deleted'), row('2', category: 'c2'), row('3', category: 'c3')],
        pickable: {'c2', 'c3'},
      );
      expect(ids(found), ['c2', 'c3']);
    });

    test('a row with no payee has no history', () {
      expect(payeeCategories(row('x', payee: null), [row('1', category: 'c1')]), isEmpty);
    });
  });

  group('the ledger envelope', () {
    JsonMap page([JsonMap extra = const {}]) => {
      'content': <Object?>[],
      'page': 0,
      'size': 50,
      'totalElements': 0,
      'totalPages': 0,
      ...extra,
    };

    test('dayTotals by date, as decimals; null for a mixed day; absent is null', () {
      final ledger = Ledger.fromJson(
        page({
          'dayTotals': [
            {'date': '2026-08-20', 'total': '-92.1500', 'currency': 'USD'},
            {'date': '2026-08-19', 'total': null, 'currency': null},
          ],
        }),
      );
      final totals = ledger.dayTotals!;
      expect(totals.length, 2);
      expect(totals.values.first.total!.amount.toString(), '-92.15');
      expect(totals.values.last.total, isNull);
      expect(Ledger.fromJson(page()).dayTotals, isNull);
    });

    test('source and payeeId are sent only when set', () {
      expect(const LedgerQuery().toQuery().keys, isNot(contains('source')));
      expect(const LedgerQuery(source: LedgerSource.bank).toQuery()['source'], 'BANK');
      expect(const LedgerQuery(source: LedgerSource.hand).toQuery()['source'], 'HAND');
      expect(const LedgerQuery(payeeId: 'p', size: payeeHistorySize).toQuery(), {
        'size': '20',
        'payeeId': 'p',
      });
      expect(const LedgerQuery(source: LedgerSource.bank).filtered, isTrue);
    });
  });
}
