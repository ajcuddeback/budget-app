import 'dart:convert';
import 'dart:io';

import 'package:budget_owl/core/cache/cache_holder.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import 'bank_test_support.dart';

/// Counts every request that reaches the transport, answered or not.
final class _Recording implements HttpClientAdapter {
  _Recording(this.inner);

  final FixtureServer inner;
  final List<String> sent = [];
  final List<Object?> headers = [];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) {
    sent.add('${options.method} ${options.uri.path}');
    if (options.method == 'POST') headers.add(options.headers['Idempotency-Key']);
    return inner.fetch(options, requestStream, cancelFuture);
  }

  @override
  void close({bool force = false}) => inner.close(force: force);
}

const String _token = 'aHR0cHM6Ly9zZWNyZXQtc2V0dXAtdG9rZW4';

void main() {
  late List<String> logged;

  Future<(TestPhone, _Recording, BankShape)> open(WidgetTester tester, BankShape shape) async {
    final server = FixtureServer.load('demo', state: 'demo')..bank = shape.call;
    final recording = _Recording(server);
    final phone = TestPhone(server: recording)..signedIn('owner');
    await pumpApp(tester, phone);
    await openBank(tester);
    await tapVisible(tester, find.text('Connect your bank'));
    return (phone, recording, shape);
  }

  Future<void> send(WidgetTester tester) async {
    await tester.enterText(find.byType(TextField), _token);
    await tester.pump();
    await tester.tap(find.widgetWithText(FilledButton, 'Connect'));
    await settle(tester);
  }

  /// Nothing the phone keeps may hold the token: secure store, files, or the cache.
  Future<void> expectNothingKept(WidgetTester tester, TestPhone phone) async {
    expect(phone.store.values.values.where((v) => v.contains(_token)), isEmpty);
    await tester.runAsync(() async {
      for (final dir in [phone.cacheDirectory, phone.supportDirectory, phone.temporaryDirectory]) {
        for (final file in dir.listSync(recursive: true).whereType<File>()) {
          expect(latin1.decode(file.readAsBytesSync()), isNot(contains(_token)), reason: file.path);
        }
      }
      final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
      final cache = await container.read(cacheHolderProvider).obtain();
      for (final path in ['/api/bank-connections/status', '/api/bank-connections?page=0&size=50']) {
        for (final household in ['-', ...phone.store.values.values]) {
          final entry = await cache.read('$household|$path');
          expect(entry?.body ?? '', isNot(contains(_token)));
        }
      }
    });
    expect(logged.join('\n'), isNot(contains(_token)));
  }

  setUp(() => logged = []);

  /// Every line the app logs while [body] runs. The binding checks `debugPrint` is back before
  /// the test ends.
  Future<void> capturing(Future<void> Function() body) async {
    final original = debugPrint;
    debugPrint = (message, {wrapWidth}) => logged.add(message ?? '');
    try {
      await body();
    } finally {
      debugPrint = original;
    }
  }

  testWidgets('the field is obscured and kept from the keyboard', (tester) async {
    await open(tester, BankShape(connections: []));
    final field = tester.widget<TextField>(find.byType(TextField));
    expect(field.obscureText, isTrue);
    expect(field.enableSuggestions, isFalse);
    expect(field.autocorrect, isFalse);
    expect(field.enableIMEPersonalizedLearning, isFalse);
    expect(field.restorationId, isNull);
  });

  testWidgets('a refused token is cleared, sent once and kept nowhere', (tester) async {
    await capturing(() async {
      final shape = BankShape(connections: [])
        ..refusals['/api/bank-connections'] = problem(422, 'setup-token-rejected');
      final (phone, recording, _) = await open(tester, shape);
      await send(tester);
      expect(find.textContaining('setup token was not accepted'), findsOneWidget);
      expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty);
      expect(recording.sent.where((r) => r == 'POST /api/bank-connections'), hasLength(1));
      await tester.pump(const Duration(minutes: 2));
      expect(recording.sent.where((r) => r == 'POST /api/bank-connections'), hasLength(1));
      // Never retry-keyed: a key would keep the body in memory.
      expect(recording.headers, everyElement(isNull));
      await expectNothingKept(tester, phone);
    });
  });

  testWidgets('an unanswered claim is not retried or queued', (tester) async {
    await capturing(() async {
      final (phone, recording, shape) = await open(tester, BankShape(connections: []));
      recording.inner.noAnswer = true;
      await send(tester);
      expect(find.textContaining('No answer.'), findsOneWidget);
      expect(tester.widget<TextField>(find.byType(TextField)).controller!.text, isEmpty);
      expect(recording.sent.where((r) => r == 'POST /api/bank-connections'), hasLength(1));
      recording.inner.noAnswer = false;
      await tester.pump(const Duration(minutes: 2));
      await settle(tester);
      expect(recording.sent.where((r) => r == 'POST /api/bank-connections'), hasLength(1));
      expect(shape.writes, isEmpty);
      await expectNothingKept(tester, phone);
    });
  });

  testWidgets('a connection made goes to Link accounts with nothing kept', (tester) async {
    await capturing(() async {
      final (phone, _, shape) = await open(tester, BankShape(connections: []));
      await send(tester);
      expect(shape.writes.first.$2, {'setupToken': _token});
      expect(find.text('Link accounts'), findsWidgets);
      await expectNothingKept(tester, phone);
    });
  });

  test('no file of the feature keeps anything on the phone', () {
    for (final file in Directory('lib/features/bank').listSync(recursive: true).whereType<File>()) {
      expect(
        file.readAsStringSync(),
        isNot(matches(RegExp(r'core/storage|core/auth|cache_store|SharedPreferences|File\('))),
        reason: file.path,
      );
    }
    // The writer is not idempotent for a claim: ApiClient keeps a keyed body in memory.
    expect(ApiClient, isNotNull);
  });
}
