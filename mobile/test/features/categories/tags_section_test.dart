import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/splits_shape.dart';

/// The Categories page's **Tags** (transactions.md rule 21): each tag and its count, Rename, Merge
/// into… and Delete, a rename onto a taken name offering Merge, and a `VIEWER` changing nothing.
/// The page is `categories.generated.json`; the tag routes are the contract's, by hand.
void main() {
  final l = AppLocalizationsEn();

  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'categories',
    String who = 'owner',
    List<(String, String, int)>? tags = demoTags,
    HistoryAnswer? Function(String method, Uri uri, Object? body)? answer,
  }) async {
    final server = FixtureServer.load('categories', state: state)
      ..intercept = ((method, uri, body) {
        final own = answer?.call(method, uri, body);
        if (own != null) return own;
        return tags == null ? null : tagsAnswer(method, uri, tags);
      });
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('More').last);
    await tapVisible(tester, find.text('Categories').last);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  testWidgets('lists each tag by name with how many transactions carry it', (tester) async {
    await open(tester);

    await revealIn(tester, find.text('vacation-2027'));
    expect(find.text(l.tags_heading.toUpperCase()), findsOneWidget);
    expect(find.text('reimbursable'), findsOneWidget);
    expect(find.text(l.tags_countOne), findsOneWidget);
    expect(find.text(l.tags_count('4')), findsOneWidget);
  });

  testWidgets('no tags yet: says how one is made', (tester) async {
    await open(tester, tags: const []);

    await revealIn(tester, find.text(l.tags_empty));
    expect(find.text(l.tags_empty), findsOneWidget);
  });

  testWidgets('a server a release behind: no Tags section at all', (tester) async {
    await open(tester, tags: null);

    expect(find.text(l.tags_heading.toUpperCase()), findsNothing);
    expect(find.text(l.tags_empty), findsNothing);
  });

  testWidgets('a VIEWER reads the tags and is offered no action on them', (tester) async {
    await open(tester, state: 'categories-viewer', who: 'viewer');

    await tap(tester, 'vacation-2027');

    expect(find.text(l.tags_rename), findsNothing);
    expect(find.text(l.tags_deleteAction), findsNothing);
  });

  testWidgets('Rename sends the new name only', (tester) async {
    final bodies = <Object?>[];
    final server = await open(
      tester,
      answer: (method, uri, body) {
        if (method != 'PATCH') return null;
        bodies.add(body);
        return (status: 200, body: {'id': 'tag-1', 'name': 'trip-2027', 'transactionCount': 4});
      },
    );
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_rename);
    await tester.enterText(find.widgetWithText(TextField, l.tags_name), ' trip-2027 ');
    await tap(tester, l.common_save);

    expect(writes(server), ['PATCH /api/tags/tag-1']);
    expect(bodies, [
      {'name': 'trip-2027'},
    ]);
    expect(find.text(l.tags_renamed), findsOneWidget);
  });

  testWidgets('a rename onto a name another tag has offers to merge into it instead', (
    tester,
  ) async {
    final bodies = <Object?>[];
    final server = await open(
      tester,
      answer: (method, uri, body) {
        if (method == 'PATCH') return problem(409, 'tag-name-taken');
        if (method != 'POST') return null;
        bodies.add(body);
        return (status: 200, body: {'id': 'tag-2', 'name': 'reimbursable', 'transactionCount': 5});
      },
    );
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_rename);
    await tester.enterText(find.widgetWithText(TextField, l.tags_name), 'Reimbursable');
    await tap(tester, l.common_save);

    expect(find.text(l.error_tag_name_taken), findsOneWidget);
    expect(find.text(l.tags_mergeHint('vacation-2027')), findsOneWidget);
    await tap(tester, l.tags_mergeInstead('reimbursable'));

    expect(writes(server), ['PATCH /api/tags/tag-1', 'POST /api/tags/tag-1/merge']);
    expect(bodies, [
      {'intoTagId': 'tag-2'},
    ]);
    expect(find.text(l.tags_merged), findsOneWidget);
  });

  testWidgets('Merge into… lists the other tags, asks, then merges', (tester) async {
    final server = await open(
      tester,
      answer: (method, uri, body) => method == 'POST'
          ? (status: 200, body: {'id': 'tag-1', 'name': 'vacation-2027', 'transactionCount': 5})
          : null,
    );
    await tap(tester, 'reimbursable');
    await tap(tester, l.tags_merge);

    expect(find.text(l.tags_mergeTitle('reimbursable')), findsOneWidget);
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_mergeAction);

    expect(writes(server), ['POST /api/tags/tag-2/merge']);
  });

  testWidgets('Merge into… with no other tag says so and sends nothing', (tester) async {
    final server = await open(tester, tags: const [('tag-1', 'vacation-2027', 4)]);
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_merge);

    expect(find.text(l.tags_noOther), findsOneWidget);
    expect(writes(server), isEmpty);
  });

  testWidgets('merging into itself is refused in words', (tester) async {
    await open(
      tester,
      answer: (method, uri, body) => method == 'POST' ? problem(422, 'tag-merge-self') : null,
    );
    await tap(tester, 'reimbursable');
    await tap(tester, l.tags_merge);
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_mergeAction);

    expect(find.text(l.error_tag_merge_self), findsOneWidget);
  });

  testWidgets('Delete says no money moves, then deletes the tag only', (tester) async {
    final server = await open(
      tester,
      answer: (method, uri, body) => method == 'DELETE' ? (status: 204, body: null) : null,
    );
    await tap(tester, 'vacation-2027');
    await tap(tester, l.tags_deleteAction);

    expect(find.text(l.tags_deleteHeading('vacation-2027')), findsOneWidget);
    expect(find.text(l.tags_deleteMessage('4')), findsOneWidget);
    expect(l.tags_deleteMessage('4'), contains('No money moves'));
    await tap(tester, l.tags_deleteAction);

    expect(writes(server), ['DELETE /api/tags/tag-1']);
    expect(find.text(l.tags_deleted), findsOneWidget);
  });

  testWidgets('Delete of a tag on one transaction says "1 transaction", not "1 transactions"', (
    tester,
  ) async {
    final server = await open(tester);
    await tap(tester, 'reimbursable');
    await tap(tester, l.tags_deleteAction);

    expect(find.text(l.tags_deleteHeading('reimbursable')), findsOneWidget);
    expect(find.text('It comes off 1 transaction. No money moves.'), findsOneWidget);
    expect(find.text(l.tags_deleteMessage('1')), findsNothing);
    await tap(tester, l.common_cancel);

    expect(writes(server), isEmpty);
  });

  testWidgets('offline: the actions are there and disabled, and nothing is sent', (tester) async {
    final server = await open(tester);
    final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
    container.read(reachabilityProvider.notifier).record(Reachability.offline);
    await tester.pump();
    await tap(tester, 'vacation-2027');

    final rename = tester.widget<ListTile>(find.widgetWithText(ListTile, l.tags_rename));
    expect(rename.enabled, isFalse);
    expect(writes(server), isEmpty);
  });

  group("a tag's count opens the ledger on that tag, as the web's does", () {
    /// The ledger filtered to tag-1, answered by hand: what is asserted is the question asked.
    HistoryAnswer? taggedLedger(String method, Uri uri, Object? body) =>
        method == 'GET' && uri.path == '/api/transactions' && uri.queryParameters['tagId'] != null
        ? (
            status: 200,
            body: {
              'content': [splitRow()],
              'page': 0,
              'size': 50,
              'totalElements': 1,
              'totalPages': 1,
              'pageTotal': '-120.0000',
              'pageTotalCurrency': 'USD',
              'tagTotal': '-120.0000',
              'tagTotalCurrency': 'USD',
            },
          )
        : null;

    Future<void> tapCount(WidgetTester tester, String count) async {
      final link = find.widgetWithText(TextButton, count);
      await revealIn(tester, link);
      await tester.tap(link);
      await settle(tester);
    }

    testWidgets('straight to the filtered ledger, never the whole one first', (tester) async {
      final server = await open(tester, answer: taggedLedger);
      final before = server.served.length;
      await tapCount(tester, l.tags_count('4'));

      final asked = server.served.skip(before).where((s) => s.startsWith('GET /api/transactions'));
      // The tag's rows, and the Needs a category count the chip and mascot note always say; never
      // the month the ledger otherwise opens on.
      expect(asked.where((s) => !s.endsWith('&uncategorised=true')), [
        'GET /api/transactions?page=0&size=50&tagId=tag-1',
      ]);
      expect(find.text(l.transactions_phone_tagChosen('vacation-2027')), findsOneWidget);
      expect(find.text('Harbour Hardware'), findsOneWidget);
      expect(find.textContaining(l.transactions_tagTotal('vacation-2027')), findsOneWidget);
    });

    testWidgets('a VIEWER has the link too: it only reads', (tester) async {
      final server = await open(
        tester,
        state: 'categories-viewer',
        who: 'viewer',
        answer: taggedLedger,
      );
      await tapCount(tester, l.tags_countOne);

      expect(server.served, contains('GET /api/transactions?page=0&size=50&tagId=tag-2'));
      expect(find.text(l.transactions_phone_tagChosen('reimbursable')), findsOneWidget);
    });

    testWidgets('a ledger already open is filtered to the tag alone', (tester) async {
      final server = FixtureServer.load('categories', state: 'categories')
        ..intercept = ((method, uri, body) =>
            taggedLedger(method, uri, body) ?? tagsAnswer(method, uri));
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await openTab(tester, 'Transactions');
      await tester.enterText(find.byType(TextField).first, 'coffee');
      // The tab, not the ledger's own More filter chip.
      await openTab(tester, 'More');
      await tapVisible(tester, find.text('Categories').last);

      await tapCount(tester, l.tags_count('4'));

      expect(server.served.last, 'GET /api/transactions?page=0&size=50&tagId=tag-1');
      expect(find.text(l.transactions_phone_tagChosen('vacation-2027')), findsOneWidget);
      expect(find.text('coffee'), findsNothing, reason: 'the search is cleared, as on the web');
    });
  });
}
