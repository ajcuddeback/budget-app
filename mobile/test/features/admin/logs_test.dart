import 'dart:io';

import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/storage/temp_files.dart';
import 'package:budget_owl/features/admin/data/logs_repository.dart';
import 'package:budget_owl/features/admin/domain/logs.dart';
import 'package:budget_owl/features/admin/domain/system_health.dart';
import 'package:budget_owl/features/admin/presentation/log_entry_screen.dart';
import 'package:budget_owl/features/admin/presentation/log_settings_screen.dart';
import 'package:budget_owl/features/admin/presentation/logs_screen.dart';
import 'package:budget_owl/features/insights/data/csv_export.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/logs_shape.dart';
import '../household/helpers.dart';

/// The share sheet, stood in for: what it was handed, and what it answers.
final class _Sharer implements FileSharer {
  _Sharer(this.outcome);

  final ShareOutcome outcome;
  final List<({String path, String name, String text, String mimeType})> shared = [];
  final List<String> forgotten = [];

  @override
  Future<ShareOutcome> share(File file, {required String mimeType, Rect? origin}) async {
    shared.add((
      path: file.path,
      name: file.uri.pathSegments.last,
      text: file.readAsStringSync(),
      mimeType: mimeType,
    ));
    return outcome;
  }

  @override
  Future<void> forget(String name, Directory temporary) async => forgotten.add(name);

  @override
  Future<void> sweep(Directory temporary) async {}
}

/// Admin → Logs (logs.md): the list, its filters and pages, an entry and its request, Download,
/// and Log settings — against the hand-written shapes in `logs_shape.dart`.
void main() {
  Future<(FixtureServer, TestPhone, LogsShape)> openLogs(
    WidgetTester tester, {
    LogsShape? shape,
    _Sharer? sharer,
  }) async {
    final logs = shape ?? LogsShape();
    final (server, phone) = await openFromMore(
      tester,
      'Admin',
      overrides: [if (sharer != null) fileSharerProvider.overrideWithValue(sharer)],
    );
    logs.install(server);
    await tapVisible(tester, find.text('Open Logs'));
    return (server, phone, logs);
  }

  Map<String, String> lastList(LogsShape logs) => logs.listQueries.last.queryParameters;

  /// Taps a download button and waits for the real file I/O to finish (its spinner gone).
  Future<void> download(WidgetTester tester, String label) async {
    await tester.tap(find.text(label));
    await tester.pump();
    await settleUntil(
      tester,
      () => find.byType(CircularProgressIndicator).evaluate().isEmpty,
      what: 'the export finished',
    );
  }

  testWidgets('Admin offers Logs beside System health, and opening Admin does not read it', (
    tester,
  ) async {
    final (server, _) = await openFromMore(tester, 'Admin');
    final logs = LogsShape()..install(server);
    expect(find.text('Open System health'), findsOneWidget);
    await revealIn(tester, find.text('Open Logs'));
    expect(find.text('What the server did, kept for a set number of days.'), findsOneWidget);
    expect(logs.listQueries, isEmpty);

    await tapVisible(tester, find.text('Open Logs'));

    expect(find.byType(LogsScreen), findsOneWidget);
    expect(logs.listQueries, hasLength(1));
  });

  testWidgets('the last 14 days, newest first, 50 a page, and only the documented parameters', (
    tester,
  ) async {
    final (server, _, logs) = await openLogs(tester);

    final q = lastList(logs);
    expect(q.keys.toSet(), {'from', 'to', 'page', 'size'});
    expect(q['to'], '2026-08-20T12:00:00.000Z');
    expect(q['from'], '2026-08-06T12:00:00.000Z');
    expect(q['page'], '0');
    expect(q['size'], '50');
    expect(server.authorizations.last, 'Bearer fixture-token-owner');

    expect(find.text('Last 14 days'), findsOneWidget);
    expect(find.text('Entries: 3'), findsOneWidget);
    expect(find.text('bank sync link refused reason=rate-limited'), findsOneWidget);
    expect(find.text('Warning'), findsOneWidget);
    expect(find.text('Sign-in and accounts'), findsOneWidget);
    // Newest first, as the server sent them.
    final first = tester.getTopLeft(find.text('bank sync link refused reason=rate-limited'));
    final last = tester.getTopLeft(find.text('sign-in succeeded transport=bearer'));
    expect(first.dy, lessThan(last.dy));
    // One page: no pager.
    expect(find.text('Older'), findsNothing);
  });

  testWidgets('an older server, with no logs routes, says so rather than failing', (tester) async {
    final (_, _, logs) = await openLogs(tester, shape: LogsShape()..listStatus = 404);

    expect(
      find.text("This server doesn't have Logs yet. Update it to the latest release."),
      findsOneWidget,
    );
    expect(find.text("Couldn't load the logs. Try again."), findsNothing);
    expect(logs.listQueries, hasLength(1));
  });

  testWidgets('a failed read says so, and Try again asks again', (tester) async {
    final shape = LogsShape()..listStatus = 500;
    final (_, _, logs) = await openLogs(tester, shape: shape);

    expect(find.text("Couldn't load the logs. Try again."), findsOneWidget);
    shape.listStatus = null;
    await tapVisible(tester, find.text('Try again'));

    expect(logs.listQueries, hasLength(2));
    expect(find.text('Entries: 3'), findsOneWidget);
  });

  testWidgets('nothing in the window says so', (tester) async {
    await openLogs(tester, shape: LogsShape(entries: []));

    expect(find.text('Nothing logged in this time.'), findsOneWidget);
  });

  testWidgets('the filters sheet sends time, lowest level, area and search', (tester) async {
    final (_, _, logs) = await openLogs(tester);

    await tester.tap(find.byTooltip('Filters'));
    await settle(tester);
    await pickFromMenu(tester, open: find.text('Last 14 days').last, item: 'Last 24 hours');
    await pickFromMenu(
      tester,
      open: find.text('Everything').last,
      item: 'Warnings and errors',
      up: false,
    );
    await pickFromMenu(tester, open: find.text('All areas').last, item: 'Bank sync', up: false);
    await tester.enterText(find.widgetWithText(TextField, 'Search'), '  refused  ');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Apply'));

    final q = lastList(logs);
    expect(q['from'], '2026-08-19T12:00:00.000Z');
    expect(q['level'], 'WARN');
    expect(q['area'], 'BANK_SYNC');
    expect(q['q'], 'refused');
    expect(q['page'], '0');
    expect(q.containsKey('correlationId'), isFalse);
    // What the list is filtered by, a line of tags.
    expect(find.text('Last 24 hours'), findsOneWidget);
    expect(find.text('Warnings and errors'), findsOneWidget);
  });

  testWidgets('Older and Newer page through the same window', (tester) async {
    final (_, _, logs) = await openLogs(tester, shape: LogsShape(totalPages: 3, page0Total: 130));
    final to = lastList(logs)['to'];
    expect(find.text('Page 1 of 3'), findsOneWidget);
    final newer = find.widgetWithText(OutlinedButton, 'Newer');
    expect(tester.widget<OutlinedButton>(newer).onPressed, isNull);

    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Older'));
    expect(lastList(logs)['page'], '1');
    expect(lastList(logs)['to'], to);
    expect(find.text('Page 2 of 3'), findsOneWidget);

    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Newer'));
    expect(lastList(logs)['page'], '0');
  });

  testWidgets('an entry in full, and everything from its request', (tester) async {
    final (server, _, logs) = await openLogs(tester);
    await tester.tap(find.byTooltip('Filters'));
    await settle(tester);
    await pickFromMenu(
      tester,
      open: find.text('Everything').last,
      item: 'Warnings and errors',
      up: false,
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Apply'));

    await tapVisible(tester, find.text('bank sync link refused reason=rate-limited'));

    expect(find.byType(LogEntryScreen), findsOneWidget);
    expect(server.served, contains('GET /api/admin/logs/0b9f1f4e-3a52-4a3c-9a41-6f2f0a6d1a01'));
    expect(find.text('Error details'), findsOneWidget);
    expect(find.textContaining('java.lang.IllegalStateException: refused'), findsOneWidget);
    expect(find.text('com.budgetowl.bank.service.BankSyncService'), findsOneWidget);
    expect(find.text('bank-sync-1'), findsOneWidget);
    expect(find.text('4f2c9a1e-sync-run'), findsOneWidget);

    await tapVisible(tester, find.text('Show everything from this request'));

    expect(find.byType(LogsScreen), findsOneWidget);
    final q = lastList(logs);
    expect(q['correlationId'], '4f2c9a1e-sync-run');
    expect(q.containsKey('level'), isFalse);
    expect(q.containsKey('area'), isFalse);
    expect(find.text('Showing one request'), findsOneWidget);

    await tapVisible(tester, find.widgetWithText(TextButton, 'Clear'));

    expect(lastList(logs).containsKey('correlationId'), isFalse);
    expect(find.text('Showing one request'), findsNothing);
  });

  testWidgets('an entry with no request id says None and offers no request', (tester) async {
    await openLogs(tester);

    await tapVisible(tester, find.text('sign-in succeeded transport=bearer'));

    expect(find.text('None'), findsOneWidget);
    expect(find.text('Show everything from this request'), findsNothing);
    expect(find.text('Error details'), findsNothing);
  });

  testWidgets('an entry no longer kept says so', (tester) async {
    final (_, _, _) = await openLogs(tester);
    containerOf(tester).read(routerProvider).go('/more/admin/logs/entry/gone-id');
    await settle(tester);

    expect(find.text('This entry is no longer kept. It may have been cleaned up.'), findsOneWidget);
  });

  testWidgets('Download shares a text file of what the filters show, and deletes it', (
    tester,
  ) async {
    final sharer = _Sharer(ShareOutcome.shared);
    final (server, phone, logs) = await openLogs(tester, sharer: sharer);

    await tapVisible(tester, find.widgetWithText(TextButton, 'Download'));
    expect(find.text('Downloads what the filters show, up to 5,000 entries.'), findsOneWidget);
    await download(tester, 'Text file');

    // A POST (ADR-0090): it records the download. The bearer carries it; CSRF is the browser's.
    expect(logs.exportMethods, ['POST']);
    final q = logs.exportQueries.single.queryParameters;
    expect(q.keys.toSet(), {'from', 'to', 'format'});
    expect(q['format'], 'TEXT');
    expect(server.authorizations.last, 'Bearer fixture-token-owner');
    final shared = sharer.shared.single;
    expect(shared.name, 'budget-owl-logs-20260820-120000.txt');
    expect(isExportName(shared.name), isTrue);
    expect(shared.mimeType, 'text/plain');
    expect(shared.text, logs.exportBody);
    expect(File(shared.path).existsSync(), isFalse);
    expect(find.text('Only the newest 5,000 entries were included.'), findsNothing);
    expect(phone.temporaryDirectory.listSync(recursive: true).whereType<File>(), isEmpty);
  });

  testWidgets('a JSON download the server cut short says so', (tester) async {
    final sharer = _Sharer(ShareOutcome.dismissed);
    final shape = LogsShape()
      ..exportTruncated = true
      ..exportBody = '[]';
    final (_, _, logs) = await openLogs(tester, shape: shape, sharer: sharer);

    await tapVisible(tester, find.widgetWithText(TextButton, 'Download'));
    await download(tester, 'JSON file');

    expect(logs.exportMethods, ['POST']);
    expect(logs.exportQueries.single.queryParameters['format'], 'JSON');
    expect(sharer.shared.single.mimeType, 'application/json');
    expect(sharer.shared.single.name, endsWith('.json'));
    // Dismissed: the platform's copy is forgotten too.
    expect(sharer.forgotten, [sharer.shared.single.name]);
    expect(find.text('Only the newest 5,000 entries were included.'), findsOneWidget);
  });

  testWidgets('a download while another runs says so, and nothing is shared', (tester) async {
    final sharer = _Sharer(ShareOutcome.shared);
    final (_, _, _) = await openLogs(tester, shape: LogsShape()..exportBusy = true, sharer: sharer);

    await tapVisible(tester, find.widgetWithText(TextButton, 'Download'));
    await download(tester, 'Text file');

    expect(sharer.shared, isEmpty);
    expect(find.text('Another download is still running. Try again in a moment.'), findsOneWidget);
    expect(find.text("Couldn't download the logs. Try again."), findsNothing);
  });

  group('Log settings', () {
    Future<(FixtureServer, LogsShape)> openSettings(WidgetTester tester, {LogsShape? shape}) async {
      final (server, _, logs) = await openLogs(tester, shape: shape);
      await tapVisible(tester, find.widgetWithText(TextButton, 'Log settings'));
      expect(find.byType(LogSettingsScreen), findsOneWidget);
      return (server, logs);
    }

    testWidgets('the app, then each area in the API order, with how long Debug lasts', (
      tester,
    ) async {
      await openSettings(tester);

      expect(find.text('The whole app'), findsOneWidget);
      final app = tester.getTopLeft(find.text('The whole app'));
      final bank = tester.getTopLeft(find.text('Bank sync'));
      expect(app.dy, lessThan(bank.dy));
      await revealIn(tester, find.textContaining('Debug until'));
      expect(find.textContaining('then back to normal'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Back to normal'), findsOneWidget);
    });

    testWidgets('Debug for 4 hours is applied, and Back to normal sets the default', (
      tester,
    ) async {
      final (_, logs) = await openSettings(tester);

      // Bank sync's own row, the second after the app's.
      final bank = find.byKey(const ValueKey('level-BANK_SYNC'));
      Finder inBank(Finder f) => find.descendant(of: bank, matching: f);
      await pickFromMenu(tester, open: inBank(find.text('Info')).last, item: 'Debug', up: false);
      await pickFromMenu(tester, open: inBank(find.text('24 hours')), item: '4 hours');
      await tapVisible(tester, inBank(find.widgetWithText(FilledButton, 'Apply')));

      expect(logs.writes.first.method, 'PUT');
      expect(logs.writes.first.path, '/api/admin/logs/levels/BANK_SYNC');
      expect(logs.writes.first.body, {'level': 'DEBUG', 'durationHours': 4});
      expect(find.text('Saved.'), findsOneWidget);

      await tapVisible(tester, inBank(find.widgetWithText(OutlinedButton, 'Back to normal')));

      expect(logs.writes.last.path, '/api/admin/logs/levels/BANK_SYNC');
      expect(logs.writes.last.body, {'level': 'INFO'});
    });

    testWidgets('a level is Info, Debug or Trace: nothing quieter than Info is offered', (
      tester,
    ) async {
      await openSettings(tester);

      final bank = find.byKey(const ValueKey('level-BANK_SYNC'));
      await tapVisible(tester, find.descendant(of: bank, matching: find.text('Info')).last);
      expect(find.text('Debug'), findsWidgets);
      expect(find.text('Trace'), findsWidgets);
      expect(find.text('Warning'), findsNothing);
      expect(find.text('Error'), findsNothing);
    });

    testWidgets('the changes to logging: what, who and when, newest first', (tester) async {
      await openSettings(tester);

      await revealIn(tester, find.text('Changes to logging'));
      final level = find.text('Imports set to Debug');
      final download = find.text('Downloaded as a text file');
      final retention = find.text('Logs kept for 14 days');
      await revealIn(tester, retention);
      expect(level, findsOneWidget);
      expect(download, findsOneWidget);
      expect(retention, findsOneWidget);
      expect(tester.getTopLeft(level).dy, lessThan(tester.getTopLeft(download).dy));
      expect(tester.getTopLeft(download).dy, lessThan(tester.getTopLeft(retention).dy));
      expect(find.textContaining('You · Aug 20'), findsOneWidget);
      expect(find.textContaining('A removed account · Aug 12'), findsOneWidget);
    });

    testWidgets('no changes yet says so, and a server that sends no list is read as none', (
      tester,
    ) async {
      final shape = LogsShape();
      shape.settings = {...shape.settings}..remove('changes');
      await openSettings(tester, shape: shape);

      await revealIn(tester, find.text('No changes yet.'));
      expect(find.text('No changes yet.'), findsOneWidget);
    });

    testWidgets('retention is saved with its version', (tester) async {
      final (_, logs) = await openSettings(tester);

      final field = find.widgetWithText(TextFormField, 'Days');
      await revealIn(tester, field);
      await tester.enterText(field, '30');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(logs.writes.single.method, 'PATCH');
      expect(logs.writes.single.body, {'retentionDays': 30, 'version': 0});
      expect(find.text('Saved. Logs are kept for 30 days.'), findsOneWidget);
    });

    testWidgets('a number out of range is not sent', (tester) async {
      final (_, logs) = await openSettings(tester);

      final field = find.widgetWithText(TextFormField, 'Days');
      await revealIn(tester, field);
      await tester.enterText(field, '120');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(logs.writes, isEmpty);
      expect(find.text('Enter a number of days from 1 to 90.'), findsOneWidget);
    });

    testWidgets('somebody else saved first: the latest is read and shown, and said', (
      tester,
    ) async {
      final (server, logs) = await openSettings(tester, shape: LogsShape()..staleOnce = true);
      final reads = server.served.where((s) => s == 'GET /api/admin/logs/settings').length;

      final field = find.widgetWithText(TextFormField, 'Days');
      await revealIn(tester, field);
      await tester.enterText(field, '30');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(logs.writes.single.body, {'retentionDays': 30, 'version': 0});
      expect(
        server.served.where((s) => s == 'GET /api/admin/logs/settings').length,
        greaterThan(reads),
      );
      expect(find.text('Someone else changed this. The latest is shown.'), findsOneWidget);
      expect(find.widgetWithText(TextFormField, '21'), findsOneWidget);

      // The next save goes with the version just read.
      await tester.enterText(find.widgetWithText(TextFormField, 'Days'), '30');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
      expect(logs.writes.last.body, {'retentionDays': 30, 'version': 1});
    });

    testWidgets('storage in human units, and dropped events only when there were any', (
      tester,
    ) async {
      final shape = LogsShape();
      await openSettings(tester, shape: shape);

      await revealIn(tester, find.text('Space used'));
      expect(find.text('532.5 kB'), findsOneWidget);
      expect(find.text('1,200'), findsOneWidget);
      expect(find.text('200,000'), findsOneWidget);
      expect(find.text('Entries skipped while busy'), findsNothing);
    });

    testWidgets('an older server says so here too', (tester) async {
      final (server, _) = await openFromMore(tester, 'Admin');
      server.intercept = (method, uri, body) => uri.path.startsWith('/api/admin/logs')
          ? (status: 404, body: {'code': 'not-found'})
          : null;
      containerOf(tester).read(routerProvider).go('/more/admin/logs/settings');
      await settle(tester);

      expect(
        find.text("This server doesn't have Logs yet. Update it to the latest release."),
        findsOneWidget,
      );
    });
  });

  testWidgets('anybody but the administrator is sent back to More, unread', (tester) async {
    final server = FixtureServer.load('household', state: 'grace-owner');
    await pumpApp(tester, TestPhone(server: server)..signedIn('member'));
    final logs = LogsShape()..install(server);
    containerOf(tester).read(routerProvider).go('/more/admin/logs');
    await settle(tester);

    expect(find.byType(LogsScreen), findsNothing);
    expect(logs.listQueries, isEmpty);
  });

  group('words and shapes', () {
    final l = AppLocalizationsEn();

    test('Log clean-up is a job System health can name', () {
      expect(jobName(l, 'LOG_PURGE'), 'Log clean-up');
    });

    test('a change to logging says what it did, and one it does not know still says something', () {
      LogChange change(Map<String, Object?> json) =>
          LogChange.fromJson({'occurredAt': '2026-08-20T10:30:00Z', 'byYou': false, ...json});

      expect(
        logChangeText(l, change({'action': 'LOG_LEVEL_CHANGED', 'area': 'AUTH', 'level': 'INFO'})),
        'Sign-in and accounts back to normal',
      );
      expect(
        logChangeText(l, change({'action': 'LOG_LEVEL_CHANGED', 'area': 'APP', 'level': 'TRACE'})),
        'The whole app set to Trace',
      );
      expect(
        logChangeText(l, change({'action': 'LOGS_DOWNLOADED', 'format': 'JSON'})),
        'Downloaded as a JSON file',
      );
      expect(logChangeText(l, change({'action': 'LOG_RETENTION_CHANGED'})), 'A change to logging');
      expect(logChangeText(l, change({'action': 'SOMETHING_NEWER'})), 'A change to logging');
      expect(logChangeWho(l, change({'action': 'X', 'actorName': 'Grace'})), 'Grace');
      expect(logChangeWho(l, change({'action': 'X'})), 'A removed account');
      expect(logChangeWho(l, change({'action': 'X', 'byYou': true, 'actorName': 'Ada'})), 'You');
      expect(settableLogLevels, ['INFO', 'DEBUG', 'TRACE']);
    });

    test('a page reads its rows, and whether there is a newer or older one', () {
      final page = LogPage.fromJson({
        'content': sampleEntries,
        'page': 1,
        'size': 50,
        'totalElements': 130,
        'totalPages': 3,
      });
      expect(page.content, hasLength(3));
      expect(page.content.first.hasException, isTrue);
      expect(page.content.last.correlationId, isNull);
      expect(page.hasNewer, isTrue);
      expect(page.hasOlder, isTrue);
    });

    test('an entry without the fields a newer server adds still reads', () {
      final entry = LogEntry.fromJson({
        'id': 'x',
        'loggedAt': '2026-08-20T11:00:00Z',
        'level': 'INFO',
        'area': 'SOMETHING_NEW',
        'message': 'started',
      });
      expect(entry.thread, '');
      expect(entry.hasException, isFalse);
      expect(logAreaName(l, entry.area), 'Other Budget Owl');
      expect(logLevelName(l, 'FATAL'), 'FATAL');
    });

    test('a malformed entry is refused rather than half-read', () {
      expect(() => LogEntry.fromJson({'id': 1}), throwsA(isA<UnexpectedJson>()));
    });

    test('settings read in full, and an older shape falls back to the documented bounds', () {
      final full = LogSettings.fromJson(sampleSettings());
      expect(full.levels.map((s) => s.area), [
        'APP',
        'BANK_SYNC',
        'IMPORTS',
        'AUTH',
        'DEBT',
        'PLANNER',
        'WEB_REQUESTS',
      ]);
      expect(full.levels[2].expiresAt, DateTime.utc(2026, 8, 20, 14, 30));
      expect(full.levels[2].isNormal, isFalse);
      expect(full.storage.bytes, 532480);

      final older = LogSettings.fromJson({
        'retentionDays': 14,
        'levels': <Object?>[],
        'storage': {'rows': 0, 'oldestAt': null, 'bytes': 0, 'maxRows': 200000},
        'version': 3,
      });
      expect(older.minRetentionDays, 1);
      expect(older.maxRetentionDays, 90);
      expect(older.debugDurationsHours, [1, 4, 24]);
      expect(older.defaultDebugDurationHours, 24);
      expect(older.storage.droppedSinceStart, 0);
      expect(older.storage.oldestAt, isNull);
    });

    test('filters become parameters only when set, and never anything else', () {
      final at = DateTime.utc(2026, 12, 27, 9);
      final plain = LogQuery(until: at);
      expect(plain.toQuery(), {
        'from': '2026-12-13T09:00:00.000Z',
        'to': '2026-12-27T09:00:00.000Z',
        'page': '0',
        'size': '50',
      });
      expect(plain.filtered, isFalse);

      final filtered = LogQuery(
        until: at,
        window: LogWindow.hour,
        level: 'ERROR',
        area: 'IMPORTS',
        search: 'x' * 140,
        correlationId: 'not valid!',
        page: 2,
      );
      final q = filtered.toQuery();
      expect(q['from'], '2026-12-27T08:00:00.000Z');
      expect(q['level'], 'ERROR');
      expect(q['area'], 'IMPORTS');
      expect(q['q'], hasLength(100));
      expect(q.containsKey('correlationId'), isFalse);
      expect(q['page'], '2');
      expect(filtered.filterQuery().containsKey('page'), isFalse);

      final quarter = LogQuery(until: at, window: LogWindow.quarter).toQuery();
      expect(
        DateTime.parse(quarter['to']!).difference(DateTime.parse(quarter['from']!)).inDays,
        90,
      );
    });

    test('one request clears the other filters and shows the widest window, ending now', () {
      final at = DateTime.utc(2026, 12, 27, 9);
      final one = LogQuery(
        until: at,
        window: LogWindow.month,
        level: 'WARN',
        area: 'AUTH',
        search: 'x',
        page: 3,
      ).oneRequest('4f2c-abc', now: at.add(const Duration(hours: 2)));
      expect(one.window, LogWindow.quarter);
      expect(one.until, at.add(const Duration(hours: 2)));
      expect(one.level, isNull);
      expect(one.area, isNull);
      expect(one.search, isNull);
      expect(one.page, 0);
      expect(one.toQuery()['correlationId'], '4f2c-abc');
    });

    test('a level that lasts says until when, with its date when not today', () {
      final setting = LogLevelSetting.fromJson({
        'area': 'BANK_SYNC',
        'level': 'DEBUG',
        'defaultLevel': 'INFO',
        'expiresAt': '2026-08-20T14:30:00Z',
      });
      final now = DateTime.utc(2026, 8, 20, 12);
      final today = levelNowText(l, setting, now: now, locale: 'en');
      expect(today, startsWith('Debug until '));
      expect(today, endsWith(', then back to normal'));
      final tomorrow = levelNowText(l, setting, now: DateTime.utc(2026, 8, 18, 12), locale: 'en');
      expect(tomorrow, contains('Aug'));
      final info = LogLevelSetting.fromJson({'area': 'APP', 'level': 'INFO'});
      expect(levelNowText(l, info, now: now, locale: 'en'), 'Info');
      expect(hoursText(l, 1, 'en'), '1 hour');
      expect(hoursText(l, 24, 'en'), '24 hours');
    });

    test("an export's name is the instant and the format, and is swept", () {
      final name = logExportFileName(DateTime.utc(2026, 12, 27, 9, 5, 7), LogExportFormat.json);
      expect(name, 'budget-owl-logs-20261227-090507.json');
      expect(isExportName(name), isTrue);
      expect(isExportName('budget-owl-logs-20261227-090507.exe'), isFalse);
      expect(isExportName('budget-owl-logs-../../x.txt'), isFalse);
    });
  });
}
