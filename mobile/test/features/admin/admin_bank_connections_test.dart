import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Admin → Bank connections on the phone (#158, ADR-0077): the same switch as the web's, saying
/// what the server would ask and where the key comes from, and offering no switch without a key.
void main() {
  /// The recorded settings, with the bank connections fields as a 0.8.0 server sends them.
  Map<String, Object?> settings({required bool enabled, bool configured = true}) => {
    ...fixtureBody('household', state: 'household', path: '/api/admin/settings')!
        as Map<String, Object?>,
    'bankConnectionsEnabled': enabled,
    'bankConnectionsConfigured': configured,
    // One key locks both, so the notifications switch says the same.
    'notificationsConfigured': configured,
  };

  Future<(FixtureServer, List<Object?>)> open(
    WidgetTester tester,
    Map<String, Object?> answer, {
    HistoryAnswer? onPatch,
  }) async {
    final sent = <Object?>[];
    final server = FixtureServer.load('household', state: 'household')
      ..intercept = (method, uri, body) {
        if (uri.path != '/api/admin/settings') return null;
        if (method == 'PATCH') {
          sent.add(body);
          return onPatch ??
              (
                status: 200,
                body: {
                  ...answer,
                  ...(body! as Map<String, Object?>),
                  'version': (answer['version']! as int) + 1,
                },
              );
        }
        return (status: 200, body: answer);
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await tapVisible(tester, find.text('More').last);
    await tapVisible(tester, find.text('Admin').last);
    return (server, sent);
  }

  testWidgets('says what the server would ask, and of whom, in the shape of the others', (
    tester,
  ) async {
    await open(tester, settings(enabled: false));

    await revealIn(tester, find.text('Turn on bank connections'));
    expect(find.text('Bank connections'), findsWidgets);
    expect(find.text('Off. This server asks no bank for anything.'), findsOneWidget);
    expect(
      find.text(
        'When on, each household owner links their own SimpleFIN account on the Banks page.',
      ),
      findsOneWidget,
    );
    // Where the key comes from is System health's to say, not this switch's.
    expect(find.textContaining('key that locks'), findsNothing);
  });

  testWidgets('turns them on with the version it read, and nothing else', (tester) async {
    final answer = settings(enabled: false);
    final (_, sent) = await open(tester, answer);

    await tapVisible(tester, find.widgetWithText(FilledButton, 'Turn on bank connections'));

    expect(sent, [
      {'bankConnectionsEnabled': true, 'version': answer['version']},
    ]);
    await revealIn(tester, find.text('Turn off bank connections'));
    expect(
      find.text('Bank connections are on. Owners link banks on the Banks page.'),
      findsOneWidget,
    );
  });

  testWidgets('turns them off, and says what stays', (tester) async {
    final answer = settings(enabled: true);
    final (_, sent) = await open(tester, answer);

    await revealIn(tester, find.textContaining('Connections and synced transactions stay'));
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Turn off bank connections'));

    expect(sent, [
      {'bankConnectionsEnabled': false, 'version': answer['version']},
    ]);
    await revealIn(tester, find.text('Turn on bank connections'));
    expect(
      find.text('Bank connections are off. No bank is asked for anything more.'),
      findsOneWidget,
    );
  });

  testWidgets('offers no switch without a usable key, and says why in one line', (tester) async {
    await open(tester, settings(enabled: false, configured: false));

    const why = 'Can’t be turned on: this server couldn’t make its key. The server’s log says why.';
    // Bank connections come after notifications, which need the same key and say the same.
    await revealIn(tester, find.text(why).last);
    expect(find.text(why), findsNWidgets(2));
    expect(find.text('Turn on bank connections'), findsNothing);
  });

  testWidgets('explains a refusal and shows what the server now says', (tester) async {
    final (_, sent) = await open(
      tester,
      settings(enabled: false),
      onPatch: (status: 422, body: {'code': 'bank-connections-no-key'}),
    );

    await tapVisible(tester, find.widgetWithText(FilledButton, 'Turn on bank connections'));

    expect(sent, hasLength(1));
    await revealIn(tester, find.textContaining('Bank connections need the server’s key first.'));
  });

  testWidgets('says in one line when stored connections need a key the server lacks', (
    tester,
  ) async {
    await open(tester, {
      ...settings(enabled: false, configured: false),
      'bankConnectionsWarnings': ['STORED_UNREADABLE', 'SOMETHING_NEWER'],
    });

    await revealIn(
      tester,
      find.text('Some saved connections need a key this server doesn’t have. Restore the old key.'),
    );
    expect(find.textContaining('SOMETHING_NEWER'), findsNothing);
  });

  testWidgets('a server older than the switch gets none', (tester) async {
    final old = {
      ...fixtureBody('household', state: 'household', path: '/api/admin/settings')!
          as Map<String, Object?>,
    }..remove('bankConnectionsEnabled');
    await open(tester, old);

    expect(find.text('Turn on bank connections'), findsNothing);
    expect(find.text('Turn off bank connections'), findsNothing);
  });
}
