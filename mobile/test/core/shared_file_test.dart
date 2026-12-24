import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';

/// The pending shared file (#119): replaced by a newer share, cleared on sign-out and on lock,
/// handed over once; and the channel's typed answers.
void main() {
  final bytes = Uint8List.fromList([1, 2, 3]);

  group('the holder', () {
    test('holds nothing, then a share, which a newer share replaces', () {
      final c = ProviderContainer();
      addTearDown(c.dispose);
      final inbox = c.read(sharedFileInboxProvider.notifier);
      expect(c.read(sharedFileInboxProvider), isNull);

      inbox
        ..offer(SharedFile(name: 'one.csv', bytes: bytes))
        ..offer(SharedFile(name: 'two.ofx', bytes: Uint8List.fromList([9])));

      final held = c.read(sharedFileInboxProvider)! as SharedFile;
      expect(held.name, 'two.ofx');
      expect(held.bytes, [9]);
    });

    test('is handed over once', () {
      final c = ProviderContainer();
      addTearDown(c.dispose);
      final inbox = c.read(sharedFileInboxProvider.notifier)
        ..offer(SharedFile(name: 'one.csv', bytes: bytes));

      expect((inbox.consume()! as SharedFile).name, 'one.csv');
      expect(inbox.consume(), isNull);
      expect(c.read(sharedFileInboxProvider), isNull);
    });

    test('a refusal is held and handed over like a file', () {
      final c = ProviderContainer();
      addTearDown(c.dispose);
      final inbox = c.read(sharedFileInboxProvider.notifier)
        ..offer(const SharedFileRefused(SharedFileProblem.tooLarge));

      expect((inbox.consume()! as SharedFileRefused).problem, SharedFileProblem.tooLarge);
    });

    test('is cleared when the app locks', () {
      final c = ProviderContainer();
      addTearDown(c.dispose);
      c.read(sharedFileInboxProvider.notifier).offer(SharedFile(name: 'one.csv', bytes: bytes));

      c.read(appLockedProvider.notifier).lock();

      expect(c.read(sharedFileInboxProvider), isNull);
      // Unlocking brings nothing back.
      c.read(appLockedProvider.notifier).unlock();
      expect(c.read(sharedFileInboxProvider), isNull);
    });

    test('is cleared on sign-out', () async {
      final phone = TestPhone(server: FixtureServer.load('demo', state: 'demo'))..signedIn('owner');
      final c = ProviderContainer(overrides: phone.overrides);
      addTearDown(c.dispose);
      c
        ..listen(sessionProvider, (_, _) {})
        ..listen(sharedFileInboxProvider, (_, _) {});
      for (var i = 0; i < 200 && c.read(sessionProvider) is! SessionSignedIn; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      expect(c.read(sessionProvider), isA<SessionSignedIn>());
      c.read(sharedFileInboxProvider.notifier).offer(SharedFile(name: 'one.csv', bytes: bytes));

      await c.read(sessionProvider.notifier).signOut();

      expect(c.read(sessionProvider), isA<SessionSignedOut>());
      expect(c.read(sharedFileInboxProvider), isNull);
    });

    test('survives start-up and the sign-in that follows it', () async {
      // A share that starts the app arrives before the session is known: it must still be there
      // once the person is signed in.
      final phone = TestPhone(server: FixtureServer.load('demo', state: 'demo'))..signedIn('owner');
      final c = ProviderContainer(overrides: phone.overrides);
      addTearDown(c.dispose);
      c
        ..listen(sharedFileInboxProvider, (_, _) {})
        ..read(sharedFileInboxProvider.notifier).offer(SharedFile(name: 'one.csv', bytes: bytes))
        ..listen(sessionProvider, (_, _) {});
      for (var i = 0; i < 200 && c.read(sessionProvider) is! SessionSignedIn; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }

      expect(c.read(sessionProvider), isA<SessionSignedIn>());
      expect(c.read(sharedFileInboxProvider), isNotNull);
    });
  });

  group('when a share may be shown', () {
    test('never while starting, signed out, or locked', () {
      expect(canOpenFromOutside(const SessionStarting(), locked: false), isFalse);
      expect(canOpenFromOutside(const SessionNoServer(), locked: false), isFalse);
    });
  });

  group('the channel', () {
    final messenger = TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;

    void answer(Object? Function() reply) {
      messenger.setMockMethodCallHandler(sharedFileChannel, (call) async => reply());
      addTearDown(() => messenger.setMockMethodCallHandler(sharedFileChannel, null));
    }

    test('a file is its name and bytes', () async {
      answer(() => {'name': 'a.csv', 'bytes': bytes});

      final got = await const ChannelSharedFilePlatform().take();

      expect((got! as SharedFile).name, 'a.csv');
      expect((got as SharedFile).bytes, bytes);
    });

    test('nothing waiting is null', () async {
      answer(() => null);
      expect(await const ChannelSharedFilePlatform().take(), isNull);
    });

    test('each typed error is its own problem; an unknown one is unsupported', () async {
      for (final (code, problem) in [
        ('tooLarge', SharedFileProblem.tooLarge),
        ('unreadable', SharedFileProblem.unreadable),
        ('unsupported', SharedFileProblem.unsupported),
        ('anything else', SharedFileProblem.unsupported),
      ]) {
        answer(() => {'error': code});
        final got = await const ChannelSharedFilePlatform().take();
        expect((got! as SharedFileRefused).problem, problem, reason: code);
      }
    });

    test('an answer of the wrong shape is unreadable, not an exception', () async {
      answer(() => {'name': 7});
      final got = await const ChannelSharedFilePlatform().take();
      expect((got! as SharedFileRefused).problem, SharedFileProblem.unreadable);
    });

    test('a platform with no channel, or a native failure, is nothing shared', () async {
      expect(await const ChannelSharedFilePlatform().take(), isNull);
      messenger.setMockMethodCallHandler(sharedFileChannel, (call) async {
        throw PlatformException(code: 'boom');
      });
      addTearDown(() => messenger.setMockMethodCallHandler(sharedFileChannel, null));
      expect(await const ChannelSharedFilePlatform().take(), isNull);
    });

    test('"arrived" from the native side calls the listener', () async {
      var arrivals = 0;
      const ChannelSharedFilePlatform().listen(() => arrivals++);
      addTearDown(const ChannelSharedFilePlatform().stopListening);

      await messenger.handlePlatformMessage(
        sharedFileChannel.name,
        sharedFileChannel.codec.encodeMethodCall(const MethodCall('arrived')),
        (_) {},
      );

      expect(arrivals, 1);
    });
  });
}
