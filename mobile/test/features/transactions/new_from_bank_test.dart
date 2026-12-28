import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/status.dart' show NoticeBanner;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Rows New from the bank (#184, bank-connections.md rule 33d): the marker, the mark moved forward
/// once a page has shown them, and the filter.
void main() {
  /// The demo with checking linked and its ledger's first two rows New, unless [fresh] is false.
  /// Every `PUT /api/bank-rows/seen` body lands in [seen]; [seenStatus] is what it answers.
  Future<FixtureServer> ledger(
    WidgetTester tester, {
    required List<Object?> seen,
    bool Function()? fresh,
    int seenStatus = 204,
    String who = 'owner',
    List<Uri>? asked,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) =>
          withBankOnChecking(path, body) ??
          ((fresh?.call() ?? true) ? withNewRows(path, body) : withSyncedRow(path, body)))
      ..intercept = (method, uri, body) {
        if (method == 'PUT' && uri.path == '/api/bank-rows/seen') {
          seen.add(body);
          return seenStatus == 204 ? (status: 204, body: null) : problem(seenStatus, 'internal');
        }
        if (uri.path == '/api/transactions' && uri.queryParameters['newFromBank'] == 'true') {
          asked?.add(uri);
          return (
            status: 200,
            body: {
              'content': <Object?>[],
              'page': 0,
              'size': 50,
              'totalElements': 0,
              'totalPages': 0,
            },
          );
        }
        return meAs(who, method, uri);
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    return server;
  }

  test("reads the server's New flag and creation time; absent is neither", () {
    JsonRow row(Map<String, Object?> extra) => {
      'id': 'row-1',
      'accountId': 'acc-0001',
      'accountName': 'Everyday Checking',
      'date': '2026-08-20',
      'amount': '-9.0000',
      'currency': 'USD',
      'status': 'CLEARED',
      'transfer': false,
      'version': 0,
      ...extra,
    };
    final old = Transaction.fromJson(row({}));
    expect((old.newFromBank, old.createdAt), (false, null));
    final fresh = Transaction.fromJson(
      row({'synced': true, 'newFromBank': true, 'createdAt': '2026-08-20T10:05:00.123456Z'}),
    );
    expect(fresh.newFromBank, isTrue);
    expect(fresh.createdAt, '2026-08-20T10:05:00.123456Z');

    const query = LedgerQuery(accountId: 'acc-0001', newFromBank: true);
    expect(query.toQuery(), containsPair('newFromBank', 'true'));
    expect(query.filtered, isTrue);
    expect(const LedgerQuery().toQuery().containsKey('newFromBank'), isFalse);
    expect(query.copyWith(newFromBank: false), const LedgerQuery(accountId: 'acc-0001'));
    expect(query == const LedgerQuery(accountId: 'acc-0001'), isFalse);
  });

  testWidgets('New rows are marked, and the mark moves to the newest one, once', (tester) async {
    final seen = <Object?>[];
    await ledger(tester, seen: seen);
    expect(find.text('New'), findsNWidgets(2));
    // Said to a screen reader in full.
    expect(find.bySemanticsLabel(RegExp(', New from your bank')), findsNWidgets(2));
    expect(seen, [
      {'through': '2026-08-20T10:05:00.123456Z'},
    ]);
    // Drawn again with the same rows: not sent again.
    await tester.drag(find.byType(Scrollable).first, const Offset(0, -200));
    await settle(tester);
    expect(seen, hasLength(1));
  });

  testWidgets('the markers stay on this view after the mark has moved past them', (tester) async {
    final seen = <Object?>[];
    var fresh = true;
    final server = await ledger(tester, seen: seen, fresh: () => fresh);
    expect(find.text('New'), findsNWidgets(2));
    int reads() => server.served.where((s) => s.contains('GET /api/transactions?')).length;
    final before = reads();
    // The server no longer calls them New; the list is read again.
    fresh = false;
    await tester.fling(find.byType(Scrollable).first, const Offset(0, 600), 1000);
    await settle(tester);
    expect(reads(), greaterThan(before));
    expect(find.text('New'), findsNWidgets(2));
    expect(seen, hasLength(1));
  });

  testWidgets('a failed mark is ignored, and never blocks the list', (tester) async {
    final seen = <Object?>[];
    await ledger(tester, seen: seen, seenStatus: 500);
    expect(seen, hasLength(1));
    expect(find.text('New'), findsNWidgets(2));
    expect(find.byType(NoticeBanner), findsNothing);
  });

  testWidgets('with no New rows, nothing is marked and nothing is sent', (tester) async {
    final seen = <Object?>[];
    await ledger(tester, seen: seen, fresh: () => false);
    expect(find.text('New'), findsNothing);
    expect(find.text('Greenfield Market'), findsWidgets);
    expect(seen, isEmpty);
  });

  testWidgets('a viewer sees the markers and moves their own mark', (tester) async {
    final seen = <Object?>[];
    await ledger(tester, seen: seen, who: 'viewer');
    expect(find.text('New'), findsNWidgets(2));
    expect(seen, hasLength(1));
  });

  testWidgets('New from your bank is a filter, and comes off like the others', (tester) async {
    final asked = <Uri>[];
    await ledger(tester, seen: [], asked: asked);
    await tapVisible(tester, find.widgetWithText(FilterChip, 'New from your bank'));
    expect(asked.single.queryParameters, containsPair('newFromBank', 'true'));
    expect(find.textContaining('Nothing matches'), findsOneWidget);
    // Tapped again, it comes off, as the other chips do.
    await tapVisible(tester, find.widgetWithText(FilterChip, 'New from your bank'));
    final chip = find.widgetWithText(FilterChip, 'New from your bank');
    expect(tester.widget<FilterChip>(chip).selected, isFalse);
    expect(asked, hasLength(1));
    expect(find.text('New'), findsNWidgets(2));
  });
}

typedef JsonRow = Map<String, Object?>;
