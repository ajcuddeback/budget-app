import 'package:budget_owl/app.dart';
import 'package:budget_owl/core/cache/cache_holder.dart';
import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';

/// The accounts read, decoded by something that throws what a malformed date throws.
final class _UnreadableAccounts extends CachedResource<Object> {
  @override
  String get path => '/api/accounts';

  @override
  Map<String, String> get query => const {'includeArchived': 'true', 'page': '0', 'size': '200'};

  @override
  Object decode(JsonMap json) => throw const FormatException('not a date');
}

final _unreadableAccountsProvider =
    NotifierProvider.autoDispose<_UnreadableAccounts, Snapshot<Object>>(_UnreadableAccounts.new);

/// A read through the cache always settles: whatever the cache or the decode does, the screen
/// leaves "loading".
void main() {
  Future<ProviderContainer> signedInOwner() async {
    final phone = TestPhone(server: FixtureServer.load('demo', state: 'demo'))..signedIn('owner');
    final c = ProviderContainer(overrides: phone.overrides, retry: noRetry);
    addTearDown(c.dispose);
    addTearDown(() {
      if (phone.cacheDirectory.existsSync()) phone.cacheDirectory.deleteSync(recursive: true);
    });
    for (var i = 0; i < 400 && c.read(sessionProvider) is! SessionSignedIn; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 5));
    }
    expect(c.read(sessionProvider), isA<SessionSignedIn>());
    return c;
  }

  Future<Snapshot<T>> settled<T>(ProviderSubscription<Snapshot<T>> subscription) async {
    addTearDown(subscription.close);
    for (var i = 0; i < 400 && subscription.read().loading; i++) {
      await Future<void>.delayed(const Duration(milliseconds: 5));
    }
    final snapshot = subscription.read();
    expect(snapshot.loading, isFalse, reason: 'the read never left loading');
    return snapshot;
  }

  test('a cache that cannot be written still shows the fresh answer', () async {
    final c = await signedInOwner();
    // Sealed, as a sign-out leaves it: every obtain() throws a StateError.
    await c.read(cacheHolderProvider).destroy();

    final snapshot = await settled(c.listen(accountsProvider, (_, _) {}));

    expect(snapshot.error, isNull);
    expect(snapshot.data, isNotEmpty);
    expect(snapshot.fetchedAt, demoNow);
  });

  test('a decode that throws a FormatException ends in an error, not loading', () async {
    final c = await signedInOwner();

    final snapshot = await settled(c.listen(_unreadableAccountsProvider, (_, _) {}));

    expect(snapshot.data, isNull);
    expect(snapshot.error?.kind, AppErrorKind.unexpected);
  });
}
