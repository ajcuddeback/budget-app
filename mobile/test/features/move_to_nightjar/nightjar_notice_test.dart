import 'dart:io';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/server/release_gate.dart';
import 'package:budget_owl/features/move_to_nightjar/data/nightjar_notice.dart';
import 'package:budget_owl/features/move_to_nightjar/domain/nightjar_switch.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// "Budget Owl is now Nightjar Budget" (mobile-app.md, "Moving to Nightjar"): shown on Home only
/// once the server's release notes list 0.10.0 or later, put off for a week by **Not now**.
void main() {
  group('whether the server has become Nightjar', () {
    test('no for every 0.9 release, the last of Budget Owl', () {
      expect(serverIsNightjar(['0.9.2', '0.9.1', '0.9.0', '0.2.0', '0.1.0']), isFalse);
      expect(serverIsNightjar(['0.9.99']), isFalse);
    });

    test('yes from 0.10.0, and for anything later', () {
      expect(serverIsNightjar(['0.10.0', '0.9.2']), isTrue);
      expect(serverIsNightjar(['0.10.1']), isTrue);
      expect(serverIsNightjar(['0.11.0']), isTrue);
      expect(serverIsNightjar(['1.0.0']), isTrue);
      // A release candidate of 0.10.0 counts as it, as every other release check reads one.
      expect(serverIsNightjar(['0.10.0-rc.1']), isTrue);
    });

    test('no when the version is missing or cannot be read', () {
      expect(serverIsNightjar(const []), isFalse);
      for (final garbled in ['', 'banana', '0.10', '0.10.x', '1.0.0.0', 'v1.0.0', '-', '..']) {
        expect(serverIsNightjar([garbled]), isFalse, reason: garbled);
      }
      // A garbled entry neither hides a readable one nor stands in for one.
      expect(serverIsNightjar(['nonsense', '0.10.0']), isTrue);
      expect(serverIsNightjar(['nonsense', '0.9.2']), isFalse);
    });

    test('at least means equal or newer, with a floor that must be readable', () {
      expect(serverHasReleaseAtLeast(['0.6.0'], '0.6.0'), isTrue);
      expect(serverHasReleaseAtLeast(['0.5.9'], '0.6.0'), isFalse);
      expect(serverHasReleaseAtLeast(['0.6.0'], 'not a version'), isFalse);
    });
  });

  group('when the notice comes back after Not now', () {
    final put = CalendarDate(2026, 8, 20);

    test('due when never put off', () {
      expect(nightjarNoticeDue(today: put), isTrue);
    });

    test('hidden for the week after, back on the seventh day', () {
      expect(nightjarNoticeDue(today: put, putOffOn: put), isFalse);
      expect(nightjarNoticeDue(today: put.addDays(6), putOffOn: put), isFalse);
      expect(nightjarNoticeDue(today: put.addDays(7), putOffOn: put), isTrue);
      expect(nightjarNoticeDue(today: put.addDays(40), putOffOn: put), isTrue);
    });

    test('due when the stored day is ahead of the phone, as after the clock moved back', () {
      expect(nightjarNoticeDue(today: put, putOffOn: put.addDays(3)), isTrue);
    });
  });

  group('Home', () {
    const title = 'Budget Owl is now Nightjar Budget';
    const body = 'Install the Nightjar app, sign in to this server, then remove this one.';

    Future<(FixtureServer, TestPhone)> openHome(
      WidgetTester tester, {
      List<Object?>? versions,
      int status = 200,
      Object? notes,
      String? putOffOn,
      TargetPlatform? platform,
    }) async {
      final server = FixtureServer.load('bills', state: 'plans');
      if (versions != null || notes != null || status != 200) {
        server.intercept = (method, uri, _) => uri.path == '/api/release-notes'
            ? (
                status: status,
                body:
                    notes ??
                    {
                      'releases': [
                        for (final v in versions ?? const <Object?>[])
                          {
                            'version': v,
                            'date': '2026-12-29',
                            'whatsNew': <String>[],
                            'fixed': <String>[],
                          },
                      ],
                    },
              )
            : null;
      }
      final phone = TestPhone(server: server)
        ..signedIn('owner')
        ..platform = platform ?? TargetPlatform.android;
      if (putOffOn != null) {
        File('${phone.supportDirectory.path}/${NightjarNoticePutOffNotifier.fileName}')
            .writeAsStringSync(putOffOn);
      }
      await pumpApp(tester, phone);
      await settle(tester);
      return (server, phone);
    }

    testWidgets('says nothing while the server is on 0.9', (tester) async {
      final (server, _) = await openHome(tester, versions: ['0.9.2', '0.9.1']);

      expect(server.served, contains('GET /api/release-notes'));
      expect(find.text(title), findsNothing);
    });

    testWidgets('says nothing for a server with no release notes (a 404)', (tester) async {
      await openHome(tester);

      expect(find.text(title), findsNothing);
    });

    testWidgets('says nothing when the notes cannot be read', (tester) async {
      await openHome(tester, notes: {'releases': 'not a list'});
      expect(find.text(title), findsNothing);
    });

    testWidgets('says nothing when the server fails', (tester) async {
      await openHome(tester, status: 500, notes: {'code': 'internal'});
      expect(find.text(title), findsNothing);
    });

    testWidgets('says nothing when no version can be read', (tester) async {
      await openHome(tester, versions: ['banana', '0.10']);
      expect(find.text(title), findsNothing);
    });

    for (final version in ['0.10.0', '1.0.0']) {
      testWidgets('shows on a server at $version', (tester) async {
        await openHome(tester, versions: [version, '0.9.2']);

        expect(find.text(title), findsOneWidget);
        expect(find.text(body), findsOneWidget);
        expect(find.text('How to switch'), findsOneWidget);
        expect(find.text('Not now'), findsOneWidget);
      });
    }

    testWidgets('shows to a viewer too: everyone on this phone has to move', (tester) async {
      final server = FixtureServer.load('household', state: 'household')
        ..intercept = (method, uri, _) => uri.path == '/api/release-notes'
            ? (
                status: 200,
                body: {
                  'releases': [
                    {
                      'version': '0.10.0',
                      'date': '2026-12-29',
                      'whatsNew': <String>[],
                      'fixed': <String>[],
                    },
                  ],
                },
              )
            : null;
      await pumpApp(tester, TestPhone(server: server)..signedIn('viewer'));
      await settle(tester);

      expect(find.text(title), findsOneWidget);
    });

    testWidgets('Not now hides it on this phone and keeps the day', (tester) async {
      final (_, phone) = await openHome(tester, versions: ['0.10.0']);

      await tapVisible(tester, find.text('Not now'));

      expect(find.text(title), findsNothing);
      final stored = File(
        '${phone.supportDirectory.path}/${NightjarNoticePutOffNotifier.fileName}',
      );
      expect(await tester.runAsync(stored.readAsString), CalendarDate.of(phone.now).iso);
    });

    testWidgets('stays away for six days after Not now', (tester) async {
      final today = CalendarDate.of(demoNow);
      await openHome(tester, versions: ['0.10.0'], putOffOn: today.addDays(-6).iso);

      expect(find.text(title), findsNothing);
    });

    testWidgets('comes back a week after Not now', (tester) async {
      final today = CalendarDate.of(demoNow);
      await openHome(tester, versions: ['0.10.0'], putOffOn: today.addDays(-7).iso);

      expect(find.text(title), findsOneWidget);
    });

    testWidgets('a garbled stored day counts as never put off', (tester) async {
      await openHome(tester, versions: ['0.10.0'], putOffOn: 'yesterday');

      expect(find.text(title), findsOneWidget);
    });

    testWidgets('How to switch lists the four steps, naming this server, and closes', (
      tester,
    ) async {
      await openHome(tester, versions: ['0.10.0']);

      await tapVisible(tester, find.text('How to switch'));

      expect(find.text('Switch to Nightjar Budget'), findsOneWidget);
      expect(
        find.text('In Obtainium, add the same GitHub link again and install Nightjar.'),
        findsOneWidget,
      );
      final host = Uri.parse(testServerOrigin).host;
      expect(find.textContaining('Open Nightjar and sign in to $host'), findsOneWidget);
      expect(
        find.text('Sign out of Budget Owl. This also cancels its card reminders.'),
        findsOneWidget,
      );
      expect(find.text('Step 1'), findsOneWidget);
      expect(find.text('Uninstall Budget Owl and remove it from Obtainium.'), findsOneWidget);
      expect(find.text('Step 4'), findsOneWidget);

      await tapVisible(tester, find.text('Close'));

      expect(find.text('Switch to Nightjar Budget'), findsNothing);
      // Reading the steps is not putting it off.
      expect(find.text(title), findsOneWidget);
    });

    testWidgets('on an iPhone, no step names Obtainium', (tester) async {
      await openHome(tester, versions: ['0.10.0'], platform: TargetPlatform.iOS);

      await tapVisible(tester, find.text('How to switch'));

      expect(
        find.text('Ask whoever runs your server to put Nightjar on this phone.'),
        findsOneWidget,
      );
      expect(find.text('Uninstall Budget Owl.'), findsOneWidget);
      expect(find.textContaining('Obtainium'), findsNothing);
    });
  });
}
