import 'dart:io';

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/features/whats_new/data/whats_new_dismissed.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../household/helpers.dart';

/// What's new: the server's release notes, from More; and Home's one-line notice that this app was
/// updated, dismissed per phone.
void main() {
  testWidgets('a VIEWER reads each version with its date, as plain text', (tester) async {
    final (server, _) = await openFromMore(tester, "What's new", who: 'viewer');

    expect(find.text('0.2.0 · Nov 28, 2026'), findsOneWidget);
    expect(find.text('0.1.0 · Nov 1, 2026'), findsOneWidget);
    expect(
      find.text('Roll-over in words. Each debt says when money starts rolling onto it.'),
      findsOneWidget,
    );
    expect(find.text('The first release, with Home and Bills.'), findsOneWidget);
    expect(find.textContaining('**'), findsNothing);
    expect(find.textContaining(']('), findsNothing);
    expect(find.text('Upgrade the server before installing the new phone app.'), findsNothing);
    expect(server.served, contains('GET /api/release-notes'));
    expect(writes(server), isEmpty);
  });

  group("Home's notice", () {
    Future<TestPhone> openHome(WidgetTester tester, {bool seen = false}) async {
      final server = FixtureServer.load('household', state: 'household');
      final phone = TestPhone(server: server, releaseNoticeSeen: seen)..signedIn('viewer');
      await pumpApp(tester, phone);
      return phone;
    }

    String stored(TestPhone phone) =>
        File('${phone.supportDirectory.path}/${WhatsNewDismissedNotifier.fileName}')
            .readAsStringSync();

    testWidgets("names this app's version once, and stays away after it is dismissed", (
      tester,
    ) async {
      final phone = await openHome(tester);
      expect(find.text('Updated to $appVersion'), findsOneWidget);

      await tapVisible(tester, find.text('Dismiss'));

      expect(find.text('Updated to $appVersion'), findsNothing);
      expect(await tester.runAsync(() async => stored(phone)), appVersion);
    });

    testWidgets("leads to What's new, and counts as dismissed", (tester) async {
      final phone = await openHome(tester);

      await tapVisible(tester, find.text("See what's new"));

      expect(find.text('0.2.0 · Nov 28, 2026'), findsOneWidget);
      expect(await tester.runAsync(() async => stored(phone)), appVersion);
    });

    testWidgets('is not shown to a phone that already dismissed this release', (tester) async {
      await openHome(tester, seen: true);

      expect(find.text('Updated to $appVersion'), findsNothing);
    });
  });
}
