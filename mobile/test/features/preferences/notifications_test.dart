import 'package:budget_owl/features/preferences/domain/notification_settings.dart';
import 'package:budget_owl/features/preferences/presentation/notifications_screen.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../household/helpers.dart';

/// Preferences → Notifications (docs/features/notifications.md, ADR-0074): a member's own, a
/// `VIEWER` included. The destination goes out in a body and comes back only as its kind and host.
void main() {
  Map<String, Object?> settings({
    bool available = true,
    Map<String, Object?>? destination,
    String? lastFailure,
  }) => {
    'available': available,
    'instanceEnabled': available,
    'keyConfigured': true,
    'lanHosts': <String>[],
    'destination': destination,
    'billsDue': destination != null,
    'debtPaymentsDue': destination != null,
    'bankSync': destination != null,
    'systemHealth': false,
    'systemHealthOffered': false,
    'leadDays': 1,
    'includeDetails': false,
    'lastSuccessAt': null,
    'lastFailureAt': lastFailure == null ? null : '2026-06-01T09:00:00Z',
    'lastFailure': lastFailure,
    'lastFailureStatus': lastFailure == 'REJECTED' ? 401 : null,
    'retryAfter': lastFailure == null ? null : '2026-06-01T09:15:00Z',
    'version': destination == null ? 0 : 1,
  };

  /// Answers the notification routes by hand, keeping what was saved, and records the bodies.
  List<(String, Object?)> serve(FixtureServer server, Map<String, Object?> start) {
    var current = start;
    final sent = <(String, Object?)>[];
    server.intercept = (method, uri, body) {
      if (!uri.path.startsWith('/api/notification-settings')) return null;
      sent.add(('$method ${uri.path}', body));
      if (method == 'GET') return (status: 200, body: current);
      if (method == 'PUT') {
        final typed = body! as Map<String, Object?>;
        current = settings(
          destination: {
            'kind': typed['kind'],
            'host': Uri.parse('${typed['serverUrl'] ?? typed['webhookUrl']}').host,
            'tokenSaved': typed['token'] != null,
          },
        );
        return (status: 200, body: current);
      }
      if (method == 'DELETE') {
        current = settings();
        return (status: 200, body: current);
      }
      if (method == 'POST') {
        return (status: 200, body: {'delivered': true, 'failure': null, 'status': null});
      }
      return (status: 200, body: current);
    };
    return sent;
  }

  Future<(FixtureServer, List<(String, Object?)>)> open(
    WidgetTester tester,
    Map<String, Object?> start, {
    String who = 'viewer',
  }) async {
    final (server, _) = await openFromMore(tester, 'Preferences', who: who);
    final sent = serve(server, start);
    await tapVisible(tester, find.text('Bills, debts and bank sync'));
    expect(find.byType(NotificationsScreen), findsOneWidget);
    return (server, sent);
  }

  testWidgets('a VIEWER sets up ntfy, and only the host comes back', (tester) async {
    final (_, sent) = await open(tester, settings());
    expect(find.text('The public ntfy.sh can read what is sent to it.'), findsOneWidget);

    await tester.enterText(
      find.widgetWithText(TextField, 'ntfy server'),
      'https://ntfy.example.org',
    );
    await tester.enterText(find.widgetWithText(TextField, 'Topic'), 'our-budget');
    await tester.enterText(find.widgetWithText(TextField, 'Access token (optional)'), 'tk_abc');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save where to send'));

    final put = sent.firstWhere((s) => s.$1 == 'PUT /api/notification-settings/destination');
    expect(put.$2, {
      'kind': 'NTFY',
      'serverUrl': 'https://ntfy.example.org',
      'topic': 'our-budget',
      'token': 'tk_abc',
    });
    expect(find.text('Sending to ntfy at ntfy.example.org. Token saved.'), findsOneWidget);
    expect(find.textContaining('our-budget'), findsNothing);
  });

  testWidgets('a test is sent and says it arrived', (tester) async {
    final (_, sent) = await open(
      tester,
      settings(destination: {'kind': 'WEBHOOK', 'host': 'hooks.example.org', 'tokenSaved': false}),
    );
    expect(find.text('Sending to a webhook at hooks.example.org.'), findsOneWidget);

    await tapVisible(tester, find.widgetWithText(FilledButton, 'Send a test'));

    expect(sent.map((s) => s.$1), contains('POST /api/notification-settings/test'));
    expect(find.text('Test sent. Check your phone or your webhook.'), findsOneWidget);
  });

  testWidgets('a failing destination says why and when it is tried again', (tester) async {
    await open(
      tester,
      settings(
        destination: {'kind': 'NTFY', 'host': 'ntfy.example.org', 'tokenSaved': true},
        lastFailure: 'REJECTED',
      ),
    );

    expect(find.textContaining('The server said no (HTTP 401).'), findsOneWidget);
    expect(find.textContaining('Trying again after'), findsOneWidget);
  });

  testWidgets('an address that is not allowed says to ask the administrator', (tester) async {
    await open(
      tester,
      settings(
        destination: {'kind': 'WEBHOOK', 'host': 'hooks.example.org', 'tokenSaved': false},
        lastFailure: 'ADDRESS_REFUSED',
      ),
    );

    expect(find.textContaining('Ask your administrator to allow this address.'), findsOneWidget);
  });

  testWidgets('switched off by the administrator, it says so and offers no form', (tester) async {
    await open(tester, settings(available: false));

    expect(find.text('Your administrator has not turned notifications on.'), findsOneWidget);
    expect(find.byType(TextField), findsNothing);
  });

  testWidgets('the alert choices are sent with the version read', (tester) async {
    final (_, sent) = await open(
      tester,
      settings(destination: {'kind': 'NTFY', 'host': 'ntfy.example.org', 'tokenSaved': false}),
    );

    await tapVisible(tester, find.text('Include names and amounts'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save alerts'));

    final patch = sent.firstWhere((s) => s.$1 == 'PATCH /api/notification-settings');
    expect(patch.$2, {
      'billsDue': true,
      'debtPaymentsDue': true,
      'bankSync': true,
      'leadDays': 1,
      'includeDetails': true,
      'version': 1,
    });
    expect(find.text('Alerts saved.'), findsOneWidget);
  });

  test('a failure newer than the last success is what stands', () {
    final failing = NotificationSettings.fromJson({
      ...settings(lastFailure: 'UNREACHABLE'),
      'lastSuccessAt': '2026-06-01T08:00:00Z',
    });
    final recovered = NotificationSettings.fromJson({
      ...settings(lastFailure: 'UNREACHABLE'),
      'lastSuccessAt': '2026-06-01T10:00:00Z',
    });

    expect(failing.failing, isTrue);
    expect(recovered.failing, isFalse);
  });
}
