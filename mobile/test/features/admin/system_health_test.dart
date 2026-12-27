import 'dart:async';

import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/admin/data/admin_repository.dart';
import 'package:budget_owl/features/admin/domain/system_health.dart';
import 'package:budget_owl/features/admin/presentation/system_health_screen.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../household/helpers.dart';

/// Admin → System health (system-health.md, ADR-0070), against what `MobileHouseholdFixtureIT`
/// recorded from the real API: read-only, administrator-only, and every cue the server gives
/// worded rather than shown as a code.
void main() {
  Future<(FixtureServer, TestPhone)> openHealth(
    WidgetTester tester, {
    String state = 'household',
  }) async {
    final opened = await openFromMore(tester, 'Admin', state: state);
    await tapVisible(tester, find.text('Health'));
    return opened;
  }

  testWidgets("Admin's Health tile reads it once on opening, and opens it", (tester) async {
    // Redesign (A): the three status tiles come from System health's own read, so opening Admin
    // now reads it — once, and the page it opens shares that read.
    final (server, _) = await openFromMore(tester, 'Admin');
    expect(server.served.where((s) => s.contains('/api/admin/health')), hasLength(1));

    await tapVisible(tester, find.text('Health'));

    expect(find.byType(SystemHealthScreen), findsOneWidget);
    expect(server.served.where((s) => s.contains('/api/admin/health')).length, lessThan(3));
  });

  testWidgets('a healthy server: nothing to look at, and each block in order', (tester) async {
    await openHealth(tester);

    expect(find.text('Nothing needs a look right now.'), findsOneWidget);
    expect(find.text('0.2.0+1a2b3c4'), findsOneWidget);
    expect(find.text('2 days'), findsOneWidget);
    expect(find.text('Version 69'), findsOneWidget);
    expect(find.text('48.2 MB'), findsOneWidget);
    expect(find.text('41.2 GB free of 103 GB'), findsOneWidget);
    await revealIn(tester, find.text('Phone sign-ins'));
    expect(find.text('18.9 MB'), findsOneWidget);
    expect(find.text('transactions'), findsOneWidget);
    await revealIn(tester, find.text('Net worth history'));
    expect(find.text('Live metal prices'), findsOneWidget);
    expect(find.text('Off'), findsOneWidget);
    expect(find.text('Every 3 minutes'), findsOneWidget);
  });

  testWidgets('an old backup and a nearly full disk are pointed at', (tester) async {
    await openHealth(tester, state: 'health-attention');

    expect(find.textContaining('Worth a look'), findsOneWidget);
    expect(find.textContaining('The last backup is more than 2 days old.'), findsOneWidget);
    expect(
      find.textContaining("The database's disk had less than 10% free at the last backup."),
      findsOneWidget,
    );
    expect(find.text('Nothing needs a look right now.'), findsNothing);
  });

  testWidgets('a failed backup is pointed at at once, with the stage it stopped at', (
    tester,
  ) async {
    await openHealth(tester, state: 'health-failed');

    expect(find.textContaining('The last backup failed at'), findsOneWidget);
    expect(find.text('Nothing needs a look right now.'), findsNothing);
    expect(find.text('Last attempt'), findsOneWidget);
    await revealIn(tester, find.text('The database could not be copied.'));
    expect(find.text('The database could not be copied.'), findsOneWidget);
  });

  testWidgets('no record says "No backup record", and why there is no disk figure', (tester) async {
    await openHealth(tester, state: 'health-none');

    expect(find.textContaining('No backup has been recorded here yet.'), findsOneWidget);
    await revealIn(tester, find.text('No backup record'));
    expect(find.textContaining("The app can't see the database's disk"), findsOneWidget);
  });

  testWidgets('says where the connections key comes from, and never the key (#158)', (
    tester,
  ) async {
    final (server, _) = await openFromMore(tester, 'Admin');
    final recorded =
        fixtureBody('household', state: 'household', path: '/api/admin/health')!
            as Map<String, Object?>;
    server.intercept = (method, uri, body) => uri.path == '/api/admin/health'
        ? (
            status: 200,
            body: {
              ...recorded,
              'connectionsKeySource': 'MANAGED',
              'connectionsKeyWarnings': ['STORED_UNREADABLE'],
            },
          )
        : null;
    // Admin's tiles already read it on opening: read it again, as a pull to refresh would.
    unawaited(containerOf(tester).read(systemHealthProvider.notifier).refresh());
    await settle(tester);
    await tapVisible(tester, find.text('Health'));

    expect(find.text('Connections key'), findsOneWidget);
    expect(find.text('Kept by this server'), findsOneWidget);
    expect(
      find.text('Some saved connections need a key this server doesn’t have. Restore the old key.'),
      findsOneWidget,
    );
  });

  testWidgets('back returns to Admin', (tester) async {
    await openHealth(tester);

    await tapVisible(tester, find.byTooltip('Back to Admin'));

    expect(find.byType(SystemHealthScreen), findsNothing);
    expect(find.text('Health'), findsOneWidget);
  });

  testWidgets('anybody but the administrator is sent back to More, unread', (tester) async {
    final server = await _signInAs(tester, 'member', state: 'grace-owner');
    containerOf(tester).read(routerProvider).go('/more/admin/health');
    await settle(tester);

    expect(find.byType(SystemHealthScreen), findsNothing);
    expect(server.served.where((s) => s.contains('/api/admin/')), isEmpty);
  });

  group('words', () {
    final l = AppLocalizationsEn();
    SystemHealth health(Map<String, Object?> overrides) => SystemHealth.fromJson({
      'checkedAt': '2026-08-20T12:00:00Z',
      'version': '0.7.0',
      'timeZone': 'UTC',
      'timeZoneChosen': false,
      'startedAt': '2026-08-18T08:00:00Z',
      'uptimeSeconds': 187200,
      'schema': null,
      'database': {
        'sizeBytes': 1,
        'postgresVersion': null,
        'largestTables': <Object?>[],
        'rowCounts': <Object?>[],
      },
      'databaseDiskVisible': false,
      'backup': {'state': 'NONE'},
      'jobs': <Object?>[],
      'warnings': <Object?>[],
      'thresholds': {'backupStaleAfterHours': 48, 'diskFreeWarningPercent': 10},
      ...overrides,
    });

    test('a job or count it has never heard of gets a generic name, never its key', () {
      expect(jobName(l, 'BANK_SYNC'), 'Bank sync');
      expect(jobName(l, 'INVESTMENT_PRICES'), 'Investment prices');
      expect(jobName(l, 'SOMETHING_NEW'), 'A background job');
      expect(rowCountLabel(l, 'SOMETHING_NEW'), 'Other rows');
    });

    test('a run reads as running, not yet, or its result; only a failure stands out', () {
      HealthJob job(String? result, {bool running = false}) => HealthJob.fromJson(<String, Object?>{
        'key': 'NET_WORTH_HISTORY',
        'everySeconds': 180,
        'running': running,
        'lastFinishedAt': null,
        'lastResult': result,
      });
      expect(jobResult(l, job(null)), 'Not run yet');
      expect(jobResult(l, job('SKIPPED')), 'Off');
      expect(jobResult(l, job('FAILED', running: true)), 'Running');
      expect(job('PARTLY_FAILED').bad, isTrue);
      expect(job('SKIPPED').bad, isFalse);
    });

    test('each cue is a sentence with its job or threshold, and an unknown one still says so', () {
      final h = health({});
      String say(String code, [String? job]) => warningText(
        l,
        HealthWarning(code: code, job: job, at: DateTime.utc(2026, 8, 20, 7)),
        h,
        span: (s) => '${s ~/ 86400} days',
        dateTime: (at) => 'Aug 20, 7:00',
      );
      expect(say('JOB_FAILED', 'METAL_PRICES'), startsWith('Live metal prices did not finish'));
      expect(say('BACKUP_DISK_LOW'), contains('less than 10% free'));
      expect(say('BACKUP_OLD'), 'The last backup is more than 2 days old.');
      expect(say('FROM_A_NEWER_SERVER'), 'Something on this server is worth a look.');
      expect(
        say('BACKUP_FAILED'),
        'The last backup failed at Aug 20, 7:00. Run deploy/backup.sh to see why.',
      );
    });

    test('a spans reads in its largest whole unit', () {
      expect(healthSpan(l, 30, 'en'), '30 seconds');
      expect(healthSpan(l, 60, 'en'), '1 minute');
      expect(healthSpan(l, 3599, 'en'), '59 minutes');
      expect(healthSpan(l, 3600, 'en'), '1 hour');
      expect(healthSpan(l, 187200, 'en'), '2 days');
      expect(healthSpan(l, -5, 'en'), '0 seconds');
    });

    test('a failed attempt is worded by its stage, and a stage it does not know generically', () {
      expect(failureReason(l, 'dump'), 'The database could not be copied.');
      expect(failureReason(l, 'something-newer'), 'It stopped before it finished.');
      final failed = health({
        'backup': {
          'state': 'RECORDED',
          'finishedAt': '2026-08-19T07:00:00Z',
          'sizeBytes': 1,
          'encrypted': true,
          'lastFailure': {'failedAt': '2026-08-20T07:00:40Z', 'reason': 'dump'},
        },
      });
      expect(failed.backup.lastFailure?.reason, 'dump');
      expect(health({}).backup.lastFailure, isNull);
    });

    test('where the connections key comes from is read, and absent from an older server', () {
      expect(health({'connectionsKeySource': 'MANAGED'}).connectionsKeySource, 'MANAGED');
      expect(health({}).connectionsKeySource, isNull);
      expect(health({}).connectionsKeyWarnings, isEmpty);
      expect(
        health({
          'connectionsKeyWarnings': ['FILE_UNUSED'],
        }).connectionsKeyWarnings,
        ['FILE_UNUSED'],
      );
    });

    test('a malformed body is refused rather than half-read', () {
      expect(() => health({'database': 'nope'}), throwsA(isA<UnexpectedJson>()));
    });
  });
}

/// Signed in as [who] in [state] of the household fixtures, on Home.
Future<FixtureServer> _signInAs(WidgetTester tester, String who, {required String state}) async {
  final server = FixtureServer.load('household', state: state);
  await pumpApp(tester, TestPhone(server: server)..signedIn(who));
  return server;
}
