import 'dart:async';
import 'dart:typed_data';

import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fake_shared_file.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import 'import_test.dart' show recordedFile;

/// A statement shared from another app's share sheet (#119): it waits for sign-in and unlock,
/// opens Import with the file loaded, and imports nothing until the person has chosen the account
/// and confirmed the preview.
void main() {
  Future<({ProviderContainer container, FakeSharedFilePlatform platform, FixtureServer server})>
  open(
    WidgetTester tester, {
    SharedArrival? waiting,
    String who = 'owner',
    String state = 'ready',
    String fixture = 'import',
    bool signedIn = true,
  }) async {
    final platform = FakeSharedFilePlatform(waiting);
    final server = FixtureServer.load(fixture, state: state);
    final phone = TestPhone(server: server);
    if (signedIn) {
      phone.signedIn(who);
    } else {
      phone.connected();
    }
    final container = await pumpApp(
      tester,
      phone,
      overrides: [sharedFilePlatformProvider.overrideWithValue(platform)],
    );
    await settle(tester);
    return (container: container, platform: platform, server: server);
  }

  String where(ProviderContainer c) =>
      c.read(routerProvider).routerDelegate.currentConfiguration.uri.path;

  SharedFile csv() => sharedStatement(recordedFile('CSV'));

  group('a file shared at launch', () {
    testWidgets('opens Import with the file loaded, and imports nothing', (tester) async {
      final phoneState = await open(tester, waiting: csv());

      expect(where(phoneState.container), '/more/import');
      expect(find.text('Statement file'), findsOneWidget);
      expect(find.textContaining('Received from another app'), findsOneWidget);
      expect(find.textContaining(' kB'), findsOneWidget, reason: 'the file is chosen');
      expect(
        find.text('CSV (a spreadsheet export)'),
        findsOneWidget,
        reason: 'the format follows the name',
      );
      // The person still chooses the account; the preview is not run and nothing is written.
      expect(find.text('Choose an account'), findsOneWidget);
      expect(phoneState.server.served.where((s) => !s.startsWith('GET')), isEmpty);
      expect(
        phoneState.container.read(sharedFileInboxProvider),
        isNull,
        reason: 'handed over once',
      );
    });

    testWidgets('a VIEWER gets the usual sentence, and the file is dropped', (tester) async {
      final phoneState = await open(tester, waiting: csv(), state: 'viewer', who: 'viewer');

      expect(where(phoneState.container), '/more/import');
      expect(find.text("Viewers can't import statements"), findsOneWidget);
      expect(find.textContaining('Received from another app'), findsNothing);
      expect(phoneState.container.read(sharedFileInboxProvider), isNull);
      expect(phoneState.server.served.where((s) => s.contains('/api/imports')), isEmpty);
    });

    testWidgets('a file over 5 MiB is told as too large, never loaded', (tester) async {
      await open(tester, waiting: sharedStatement(Uint8List(5 * 1024 * 1024 + 1), name: 'big.csv'));

      expect(find.textContaining('larger than 5 MB'), findsOneWidget);
      expect(find.textContaining(' kB'), findsNothing);
      expect(find.textContaining('Received from another app'), findsNothing);
    });

    testWidgets('the native side refusing for size says the same', (tester) async {
      await open(tester, waiting: const SharedFileRefused(SharedFileProblem.tooLarge));

      expect(find.textContaining('larger than 5 MB'), findsOneWidget);
    });

    testWidgets('something Budget Owl does not take says so', (tester) async {
      await open(tester, waiting: const SharedFileRefused(SharedFileProblem.unsupported));

      expect(find.textContaining("couldn't use what was shared"), findsOneWidget);
    });

    testWidgets('a file that could not be read says so', (tester) async {
      await open(tester, waiting: const SharedFileRefused(SharedFileProblem.unreadable));

      expect(find.textContaining("This phone couldn't open that file"), findsOneWidget);
    });
  });

  group('a file shared while the app is open', () {
    testWidgets('opens Import, and a newer one replaces the file', (tester) async {
      final phoneState = await open(tester);
      expect(where(phoneState.container), '/home');

      phoneState.platform.arrive(csv());
      await settle(tester);

      expect(where(phoneState.container), '/more/import');
      expect(find.textContaining('Received from another app'), findsOneWidget);
      expect(find.textContaining('13 kB'), findsNothing);

      phoneState.platform.arrive(sharedStatement(recordedFile('OFX'), name: 'aug.qfx'));
      await settle(tester);

      expect(find.text('OFX or QFX'), findsOneWidget, reason: 'the newer file, the newer format');
      expect(phoneState.container.read(sharedFileInboxProvider), isNull);
    });

    testWidgets('waits behind a lock, and opens once unlocked', (tester) async {
      final phoneState = await open(tester);
      phoneState.container.read(appLockedProvider.notifier).lock();

      phoneState.platform.arrive(csv());
      await settle(tester);

      expect(where(phoneState.container), '/home', reason: 'locked: nothing opens');
      expect(phoneState.container.read(sharedFileInboxProvider), isNotNull);

      phoneState.container.read(appLockedProvider.notifier).unlock();
      await settle(tester);

      expect(where(phoneState.container), '/more/import');
      expect(find.textContaining('Received from another app'), findsOneWidget);
    });
  });

  group('a file shared to a signed-out phone', () {
    testWidgets('waits for the sign-in, then opens Import', (tester) async {
      final phoneState = await open(
        tester,
        waiting: csv(),
        fixture: 'demo',
        signedIn: false,
        state: 'connect',
      );

      expect(phoneState.container.read(sessionProvider), isA<SessionSignedOut>());
      expect(where(phoneState.container), isNot('/more/import'));
      expect(phoneState.container.read(sharedFileInboxProvider), isNotNull, reason: 'held');

      final body = fixtureRequest('demo', state: 'connect', path: '/api/auth/token', then: 'demo');
      unawaited(
        phoneState.container
            .read(sessionProvider.notifier)
            .signIn(
              email: body['email']! as String,
              password: body['password']! as String,
              deviceLabel: body['deviceLabel']! as String,
            ),
      );
      await untilSession<SessionSignedIn>(tester);
      await settle(tester);

      expect(phoneState.container.read(sessionProvider), isA<SessionSignedIn>());
      expect(where(phoneState.container), '/more/import');
      expect(phoneState.container.read(sharedFileInboxProvider), isNull);
      // The demo recording has no import screen's requests: only where the phone went is asserted.
      phoneState.server.misses.clear();
    });

    testWidgets('signing out drops a file that was waiting', (tester) async {
      final phoneState = await open(tester, fixture: 'demo', state: 'demo');
      phoneState.container.read(appLockedProvider.notifier).lock();
      phoneState.platform.arrive(csv());
      await settle(tester);
      expect(phoneState.container.read(sharedFileInboxProvider), isNotNull);
      // Held behind the lock, then the session ends before Import takes it: nothing survives it.
      unawaited(phoneState.container.read(sessionProvider.notifier).signOut());
      await untilSignedOut(tester);

      expect(phoneState.container.read(sharedFileInboxProvider), isNull);
    });
  });
}
