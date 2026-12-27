import 'dart:async';
import 'dart:io';

import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/insights/data/csv_export.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// The share sheet, stood in for: what it was handed, and what it answers.
final class FakeSharer implements FileSharer {
  FakeSharer(this.outcome, {this.fails = false});

  final ShareOutcome outcome;
  final bool fails;
  final List<({String path, String text, List<int> bytes})> shared = [];
  final List<String> forgotten = [];
  int sweeps = 0;

  @override
  Future<ShareOutcome> share(File file, {required String mimeType, Rect? origin}) async {
    expect(mimeType, 'text/csv');
    shared.add((path: file.path, text: file.readAsStringSync(), bytes: file.readAsBytesSync()));
    if (fails) throw StateError('the share sheet could not open');
    return outcome;
  }

  @override
  Future<void> forget(String name, Directory temporary) async => forgotten.add(name);

  @override
  Future<void> sweep(Directory temporary) async => sweeps++;
}

/// Android's share_plus, stood in for: the file is copied into `share_plus/` and left there for the
/// app that received it, and the sheet says it was shared.
final class CopyingSharer extends FakeSharer {
  CopyingSharer(this.temporary) : super(ShareOutcome.shared);

  final Directory temporary;

  @override
  Future<ShareOutcome> share(File file, {required String mimeType, Rect? origin}) async {
    final outcome = await super.share(file, mimeType: mimeType, origin: origin);
    final copies = Directory('${temporary.path}/share_plus')..createSync(recursive: true);
    file.copySync('${copies.path}/${file.uri.pathSegments.last}');
    return outcome;
  }

  @override
  Future<void> sweep(Directory temporary) async {
    sweeps++;
    // The real sweep, so the export's own sweep is exercised too.
    await const SharePlusSharer().sweep(temporary);
  }
}

void main() {
  Future<FixtureServer> openInsights(
    WidgetTester tester, {
    String file = 'insights',
    String state = 'demo',
    String who = 'owner',
    FakeSharer? sharer,
    Directory? temporary,
    double textScale = 1,
    Size size = const Size(390, 844),
  }) async {
    final server = FixtureServer.load(file, state: state);
    await pumpApp(
      tester,
      TestPhone(server: server, temporaryDirectory: temporary)..signedIn(who),
      textScale: textScale,
      size: size,
      overrides: [if (sharer != null) fileSharerProvider.overrideWithValue(sharer)],
    );
    await tester.tap(find.text('More'));
    await settle(tester);
    await tapVisible(tester, find.text('Insights'));
    return server;
  }

  Directory scratch() {
    final dir = Directory.systemTemp.createTempSync('budget-owl-export-test');
    addTearDown(() => dir.deleteSync(recursive: true));
    return dir;
  }

  group('the reports', () {
    testWidgets("twelve months by the phone's date: the range, this month, and the last complete", (
      tester,
    ) async {
      final server = await openInsights(tester);

      expect(
        server.served,
        containsAll([
          'GET /api/reports/income-and-spending?from=2025-09&to=2026-08',
          'GET /api/reports/spending-by-category?from=2026-08&to=2026-08',
          'GET /api/reports/spending-by-category?from=2026-07&to=2026-07',
        ]),
      );
      expect(find.text('Insights'), findsWidgets);
      expect(find.text('How your money moved over time.'), findsOneWidget);
      expect(find.text('6 months'), findsOneWidget);
      expect(find.text('12 months'), findsOneWidget);
    });

    testWidgets("two tiles, every figure the server's", (tester) async {
      await openInsights(tester);

      expect(find.text('Kept a month, on average'), findsOneWidget);
      expect(find.text(r'$1,078.65'), findsOneWidget);
      expect(find.text('Over 11 full months'), findsOneWidget);
      expect(find.text('August so far'), findsOneWidget);
      expect(find.text(r'July: $1,943.10 in all'), findsOneWidget);
      // A server without API gap 9 sends no averages of spending or income: no such tile.
      expect(find.text('Average spent a month'), findsNothing);
      expect(find.text('Average coming in'), findsNothing);
    });

    // The lead's decision (redesign-a.md, decision 10): two to a row when two fit at this width
    // and text size, one under another when not. The same 10 rem rule as the web's grid.
    group('the tiles sit side by side only when two fit', () {
      double topOf(WidgetTester tester, String label) => tester.getTopLeft(find.text(label)).dy;

      testWidgets('side by side on a 390-wide phone at normal text size', (tester) async {
        await openInsights(tester);
        expect(topOf(tester, 'Kept a month, on average'), topOf(tester, 'August so far'));
      });

      testWidgets('one under another at large text', (tester) async {
        await openInsights(tester, textScale: 2);
        expect(
          topOf(tester, 'August so far'),
          greaterThan(topOf(tester, 'Kept a month, on average')),
        );
      });

      testWidgets('one under another on a narrow screen', (tester) async {
        await openInsights(tester, size: const Size(320, 700));
        expect(
          topOf(tester, 'August so far'),
          greaterThan(topOf(tester, 'Kept a month, on average')),
        );
      });
    });

    testWidgets('the bars say which month is not finished, and the table has the figures', (
      tester,
    ) async {
      await openInsights(tester);

      await revealIn(tester, find.text('Coming in and going out'));
      expect(find.text('Coming in'), findsOneWidget);
      expect(find.text('Going out'), findsOneWidget);
      expect(find.text("August isn't finished yet."), findsOneWidget);
      await tapVisible(tester, find.text('Show as a table'));
      await revealIn(tester, find.text('July 2026'));
    });

    testWidgets('where August went, with the share and what needs a category', (tester) async {
      await openInsights(tester);

      await revealIn(tester, find.text('Where August went'));
      expect(find.text('Groceries'), findsWidgets);
      await revealIn(tester, find.text(r'$92.15 needs a category'));
    });

    testWidgets('July is compared with June, row by row, in amounts', (tester) async {
      await openInsights(tester);

      await revealIn(tester, find.text('Compared with June'));
      await revealIn(tester, find.text(r'$12.55 more than June'));
      await revealIn(tester, find.text(r'$2.65 less than June'));
      await revealIn(tester, find.text('Same as June'));
    });

    testWidgets('the month in progress is never compared', (tester) async {
      // The last complete month's report served as still open: the card stays away rather than
      // set a month in progress against a whole one.
      final server = FixtureServer.load('insights', state: 'demo')
        ..transform = (path, body) =>
            path == '/api/reports/spending-by-category' && body is Map && body['from'] == '2026-07'
            ? {...body, 'complete': false}
            : body;
      await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
      await tester.tap(find.text('More'));
      await settle(tester);
      await tapVisible(tester, find.text('Insights'));

      await revealIn(tester, find.text('Where August went'));
      expect(find.textContaining('Compared with', skipOffstage: false), findsNothing);
      expect(find.textContaining('than August', skipOffstage: false), findsNothing);
    });

    testWidgets('a range asks report 1 again and saves nothing', (tester) async {
      final server = await openInsights(tester);

      await tapVisible(tester, find.text('6 months'));

      expect(server.served.last, 'GET /api/reports/income-and-spending?from=2026-03&to=2026-08');
      expect(server.served.where((s) => !s.startsWith('GET')), isEmpty);
    });

    testWidgets('a VIEWER sees exactly what an owner sees, export included', (tester) async {
      final server = await openInsights(tester, state: 'viewer', who: 'viewer');

      expect(find.text('Kept a month, on average'), findsOneWidget);
      expect(find.text('Download CSV'), findsWidgets);
      expect(server.served.where((s) => !s.startsWith('GET')), isEmpty);
    });

    testWidgets('nothing recorded is one sentence, not a flat line and a zero average', (
      tester,
    ) async {
      await openInsights(tester, file: 'insights-states', state: 'empty');

      expect(find.text('Nothing to show yet. Insights fill in after a month.'), findsOneWidget);
      expect(find.text('Kept a month, on average'), findsNothing);
      expect(find.text('Coming in and going out'), findsNothing);
    });

    testWidgets('two currencies are two complete reports, never one figure', (tester) async {
      await openInsights(tester, file: 'insights-states', state: 'two-currencies');

      expect(find.text('USD'), findsOneWidget);
      expect(find.text('EUR'), findsOneWidget);
      await tapVisible(tester, find.text('EUR'));
      expect(find.textContaining('€'), findsWidgets);
    });
  });

  group('CSV export', () {
    Future<void> download(WidgetTester tester) async {
      // The income card's, under Show as a table: the first of the two once it is open.
      await tapVisible(tester, find.text('Show as a table'));
      await tapVisible(tester, find.text('Download CSV').first);
      // The export writes, shares and deletes real files: wait for it to finish, not for a fixed
      // time, which a loaded machine outlasts (a dismissed share's forget was once not yet done).
      await settleUntil(
        tester,
        () => find.text('Preparing the file…').evaluate().isEmpty,
        what: 'the export finished',
      );
    }

    testWidgets("shares the server's own file by Accept, then deletes it", (tester) async {
      final sharer = FakeSharer(ShareOutcome.shared);
      final temporary = scratch();
      final server = await openInsights(tester, sharer: sharer, temporary: temporary);

      await download(tester);

      expect(sharer.shared, hasLength(1));
      final shared = sharer.shared.single;
      expect(
        shared.path,
        '${temporary.path}/budget-owl-export/budget-owl-income-and-spending-2025-09-2026-08.csv',
      );
      // The bytes are the server's: its byte-order mark and its formula-safe quoting, untouched.
      expect(shared.bytes.take(3), [0xEF, 0xBB, 0xBF], reason: 'the byte-order mark');
      expect(shared.text, startsWith('"currency","period"'));
      expect(server.served.last, 'GET /api/reports/income-and-spending?from=2025-09&to=2026-08');
      expect(File(shared.path).existsSync(), isFalse, reason: 'deleted after sharing');
      expect(Directory('${temporary.path}/budget-owl-export').existsSync(), isFalse);
      expect(sharer.forgotten, isEmpty, reason: 'a shared copy is left for the app receiving it');
      expect(sharer.sweeps, greaterThanOrEqualTo(1));
    });

    testWidgets('M1: a share that went through, then a 401: no export is left anywhere', (
      tester,
    ) async {
      final temporary = scratch();
      final sharer = CopyingSharer(temporary);
      final server = await openInsights(tester, sharer: sharer, temporary: temporary);

      await download(tester);
      final copy = File(
        '${temporary.path}/share_plus/budget-owl-income-and-spending-2025-09-2026-08.csv',
      );
      expect(copy.existsSync(), isTrue, reason: 'left for the app that received it');

      // The session ends as a 401 ends it: the interceptor calls sessionEnded() (session_test
      // proves that half against the demo fixture's revoked state).
      // Offline from here: the sign-in screen's own reads are not what this test is about.
      server.offline = true;
      final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
      unawaited(container.read(sessionProvider.notifier).sessionEnded());
      await untilSignedOut(tester);

      expect(copy.existsSync(), isFalse);
      expect(Directory('${temporary.path}/budget-owl-export').existsSync(), isFalse);
      expect(
        temporary.listSync(recursive: true).whereType<File>(),
        isEmpty,
        reason: 'no export in either folder',
      );
    });

    testWidgets('a dismissed sheet deletes the file, and the platform copy too', (tester) async {
      final sharer = FakeSharer(ShareOutcome.dismissed);
      final temporary = scratch();
      await openInsights(tester, sharer: sharer, temporary: temporary);

      await download(tester);

      expect(File(sharer.shared.single.path).existsSync(), isFalse);
      expect(sharer.forgotten, ['budget-owl-income-and-spending-2025-09-2026-08.csv']);
      expect(temporary.listSync(recursive: true), isEmpty);
    });

    testWidgets('a failed share deletes the file and says so', (tester) async {
      final sharer = FakeSharer(ShareOutcome.shared, fails: true);
      final temporary = scratch();
      await openInsights(tester, sharer: sharer, temporary: temporary);

      await download(tester);

      expect(File(sharer.shared.single.path).existsSync(), isFalse);
      expect(temporary.listSync(recursive: true), isEmpty);
      expect(find.textContaining('share sheet could not open'), findsOneWidget);
    });

    testWidgets('offline, nothing is written and nothing is shared', (tester) async {
      final sharer = FakeSharer(ShareOutcome.shared);
      final temporary = scratch();
      final server = await openInsights(tester, sharer: sharer, temporary: temporary);
      server.offline = true;

      await download(tester);

      expect(sharer.shared, isEmpty);
      expect(temporary.listSync(recursive: true), isEmpty);
    });
  });

  group('platform copies', () {
    test('only an export of ours is ever swept from the share folder', () async {
      final temporary = Directory.systemTemp.createTempSync('budget-owl-sweep');
      addTearDown(() => temporary.deleteSync(recursive: true));
      final folder = Directory('${temporary.path}/share_plus')..createSync();
      final ours = File('${folder.path}/budget-owl-spending-by-category-2026-07-2026-07.csv')
        ..writeAsStringSync('x');
      final theirs = File('${folder.path}/holiday.jpg')..writeAsStringSync('x');

      // flutter_test's default platform is Android, where share_plus keeps its copies.
      await const SharePlusSharer().sweep(temporary);

      expect(ours.existsSync(), isFalse);
      expect(theirs.existsSync(), isTrue);
    });
  });
}
