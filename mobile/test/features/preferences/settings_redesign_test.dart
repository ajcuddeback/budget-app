import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:budget_owl/shared/widgets/place_tabs.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../household/helpers.dart';

/// Settings, Redesign (A), phase 7 (authentication-and-households.md and admin-console.md, their
/// *Redesign (A)* sections): what each screen draws and leaves out, the one new call (changing the
/// password), and the words both clients share.
void main() {
  /// `GET /api/auth/devices` as the server pages it: this phone, then [others] more.
  Map<String, Object?> devicesPage(int others) => {
    'content': [
      {
        'id': 't-this',
        'kind': 'BEARER',
        'label': 'Pixel',
        'createdAt': '2026-08-01T10:00:00Z',
        'lastUsedAt': '2026-08-20T11:00:00Z',
        'current': true,
      },
      for (var i = 0; i < others; i++)
        {
          'id': 's-$i',
          'kind': 'SESSION',
          'label': 'Firefox on Linux',
          'createdAt': '2026-08-02T10:00:00Z',
          'lastUsedAt': null,
          'current': false,
        },
    ],
    'total': others + 1,
  };

  HistoryAnswer? devices(Uri uri, int others) =>
      uri.path == '/api/auth/devices' ? (status: 200, body: devicesPage(others)) : null;

  /// The card whose heading is [title].
  Finder card(String title) =>
      find.ancestor(of: find.text(title), matching: find.byType(SettingsCard)).first;

  group('Preferences', () {
    testWidgets('rows in four cards, under the Settings tabs, and no cut row', (tester) async {
      await openFromMore(tester, 'Preferences', who: 'viewer');

      // The shell draws the place's tabs; the page is titled by its own tab.
      expect(find.bySemanticsLabel('Settings pages'), findsOneWidget);
      expect(
        find.descendant(of: find.byType(PlaceTabs), matching: find.text('Household')),
        findsOneWidget,
      );
      expect(find.textContaining('Just for you, Alan.'), findsOneWidget);
      for (final heading in [
        'Look and language',
        'Privacy and sign-in',
        'Reminders and calendars',
        'About',
      ]) {
        await revealIn(tester, find.text(heading));
      }
      expect(find.text('Dark is easier at night.'), findsOneWidget);
      expect(find.text('Match device'), findsOneWidget);
      expect(find.text('On this device only.'), findsOneWidget);
      expect(find.text('Stored on your server only.'), findsOneWidget);
      // Cut: nothing is built behind them (the spec's "Cut from the mockup").
      for (final cut in ['Week starts on', 'Hide amounts on open', 'Changed', 'Updated']) {
        expect(find.textContaining(cut), findsNothing, reason: cut);
      }
      // A viewer is never offered card reminders.
      expect(find.text('Card reminders'), findsNothing);
    });

    for (final (others, words) in [
      (0, 'Only this phone'),
      (1, 'This phone and 1 more'),
      (2, 'This phone and 2 more'),
    ]) {
      testWidgets('signed-in devices: "$words"', (tester) async {
        final server = FixtureServer.load('household', state: 'household')
          ..intercept = (method, uri, body) => devices(uri, others);
        final phone = TestPhone(server: server)..signedIn('viewer');
        await pumpApp(tester, phone);
        await tapVisible(tester, find.text('More').last);
        await tapVisible(tester, find.text('Preferences').last);

        await revealIn(tester, find.text(words));
        expect(server.served, contains('GET /api/auth/devices?page=0&size=50'));
        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Review'));
        expect(find.text('Devices'), findsWidgets);
      });
    }

    testWidgets('a server that does not answer the devices read shows the row without a summary', (
      tester,
    ) async {
      await openFromMore(tester, 'Preferences', who: 'viewer');
      await revealIn(tester, find.text('Signed-in devices'));
      expect(find.textContaining('This phone'), findsNothing);
      expect(find.textContaining('Only this phone'), findsNothing);
    });
  });

  group('the password form', () {
    Future<(FixtureServer, TestPhone, List<Object?>)> openForm(
      WidgetTester tester,
      HistoryAnswer answer,
    ) async {
      final sent = <Object?>[];
      final server = FixtureServer.load('household', state: 'household')
        ..intercept = (method, uri, body) {
          if (method == 'POST' && uri.path == '/api/auth/password') {
            sent.add(body);
            return answer;
          }
          // The ordinary sign-out's best-effort revoke.
          if (method == 'POST' && uri.path == '/api/auth/logout') return (status: 204, body: null);
          return null;
        };
      final phone = TestPhone(server: server)..signedIn('viewer');
      await pumpApp(tester, phone);
      await tapVisible(tester, find.text('More').last);
      await tapVisible(tester, find.text('Preferences').last);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Change'));
      expect(find.text('Changing it signs you out everywhere, here too.'), findsOneWidget);
      return (server, phone, sent);
    }

    Future<void> fill(WidgetTester tester, String current, String next) async {
      await tester.enterText(find.widgetWithText(TextFormField, 'Current password'), current);
      await tester.enterText(find.widgetWithText(TextFormField, 'New password'), next);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Change password'));
    }

    testWidgets('validates before sending: both required, the new one at least 12', (tester) async {
      final (_, _, sent) = await openForm(tester, (status: 204, body: null));
      expect(
        find.text('At least 12 characters. A long phrase is stronger than a clever short one.'),
        findsOneWidget,
      );

      await fill(tester, '', 'short');
      expect(find.text('This field is required.'), findsOneWidget);
      expect(find.textContaining('12'), findsWidgets);
      expect(sent, isEmpty);
    });

    testWidgets('on success: one request, then the ordinary sign-out, and sign-in says why', (
      tester,
    ) async {
      final (server, phone, sent) = await openForm(tester, (status: 204, body: null));

      await fill(tester, 'the old long passphrase', 'a new and longer passphrase');
      await settleUntil(
        tester,
        () => !phone.store.values.containsKey('budget_owl.bearer_token'),
        what: 'the token left secure storage',
      );
      await settle(tester);

      expect(sent, [
        {
          'currentPassword': 'the old long passphrase',
          'newPassword': 'a new and longer passphrase',
        },
      ]);
      // The same sign-out as Sign out: the logout is sent with the copy taken first.
      expect(server.served, contains('POST /api/auth/password'));
      expect(writes(server).where((w) => w.startsWith('POST /api/auth/logout')), hasLength(1));
      expect(containerOf(tester).read(sessionProvider), isA<SessionSignedOut>());
      expect(find.text('Password changed. Sign in again with the new one.'), findsOneWidget);
      expect(find.text('Welcome back'), findsOneWidget);
      // Nothing of the passwords is left on screen or in the stored values.
      expect(find.textContaining('passphrase'), findsNothing);
      expect(phone.store.values.values.any((v) => v.contains('passphrase')), isFalse);
    });

    testWidgets('a wrong current password is said under the field, and the phone stays signed in', (
      tester,
    ) async {
      final (_, phone, sent) = await openForm(tester, (
        status: 403,
        body: {'status': 403, 'code': 'current-password-incorrect'},
      ));

      await fill(tester, 'not the password', 'a new and longer passphrase');

      expect(sent, hasLength(1));
      expect(find.text('The current password is not right.'), findsOneWidget);
      expect(containerOf(tester).read(sessionProvider), isA<SessionSignedIn>());
      expect(phone.store.values['budget_owl.bearer_token'], 'fixture-token-viewer');
      // Both fields were cleared: the passwords are not kept for another try.
      expect(find.text('not the password'), findsNothing);
    });
  });

  group('roles', () {
    test('the labels Owner, Member and Viewer are the wire values OWNER, MEMBER and VIEWER', () {
      final l = AppLocalizationsEn();
      const pairs = {'OWNER': 'Owner', 'MEMBER': 'Member', 'VIEWER': 'Viewer'};
      for (final MapEntry(key: wire, value: label) in pairs.entries) {
        final role = Role.parse(wire);
        expect(roleLabel(l, role), label);
        expect(role.wire, wire);
        expect(Role.values.singleWhere((r) => roleLabel(l, r) == label).wire, wire);
      }
    });
  });

  group('Household', () {
    testWidgets('who can do what, one fact each, and the people with their meta lines', (
      tester,
    ) async {
      await openFromMore(tester, 'Household', who: 'viewer');

      await revealIn(tester, find.text('Who can do what'));
      expect(find.text('Everything, plus people.'), findsOneWidget);
      expect(find.text('Add, change and pay.'), findsOneWidget);
      expect(find.text('Sees it all, changes nothing.'), findsOneWidget);
      expect(find.textContaining(' · joined '), findsNWidgets(3));
      expect(find.text('Alan (you)'), findsOneWidget);
      expect(find.text('Only an owner can change these.'), findsOneWidget);
    });

    testWidgets('a member whose own choices differ says what they see', (tester) async {
      final server = FixtureServer.load('household', state: 'household')
        ..transform = (path, body) {
          if (!path.startsWith('/api/households/current/members')) return null;
          final page = Map<String, Object?>.from(body! as Map<String, Object?>);
          final content = [for (final m in page['content']! as List<Object?>) m! as Map];
          page['content'] = [
            for (final m in content)
              if (m['displayName'] == 'Grace')
                {...m, 'displayCurrency': 'EUR', 'locale': 'de-DE'}
              else
                m,
          ];
          return page;
        };
      final phone = TestPhone(server: server)..signedIn('viewer');
      await pumpApp(tester, phone);
      await tapVisible(tester, find.text('More').last);
      await tapVisible(tester, find.text('Household').last);

      expect(find.text('Sees EUR · €, in Deutsch (Deutschland)'), findsOneWidget);
      // Only Grace chose differently; "Sees it all, changes nothing." is the viewer's role fact.
      expect(find.textContaining(RegExp('^Sees (?!it all)')), findsOneWidget);
    });
  });

  group('Sign in', () {
    testWidgets('a centred card: welcome, the server, the footer, and no OIDC control', (
      tester,
    ) async {
      final phone = TestPhone(server: FixtureServer.load('household', state: 'household'))
        ..connected();
      await pumpApp(tester, phone);
      await tapVisible(tester, find.text('Sign in with my account'));

      expect(find.text('Welcome back'), findsOneWidget);
      expect(find.textContaining('Sign in to Nightjar Budget on '), findsOneWidget);
      expect(find.text('Your data stays on this server.'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Sign in'), findsOneWidget);
      // Neither client has an OIDC sign-in: nothing offers one.
      expect(find.textContaining('Sign in with'), findsNothing);
      expect(find.textContaining('provider'), findsNothing);
      expect(find.textContaining('home login'), findsNothing);
    });

    testWidgets('a refused sign-in is said in the negative colour and announced', (tester) async {
      // The demo recording's refused sign-in: the server's own 401.
      final phone = TestPhone(server: FixtureServer.load('demo', state: 'connect'))..connected();
      await pumpApp(tester, phone);
      await tapVisible(tester, find.text('Sign in with my account'));
      await tester.enterText(find.widgetWithText(TextField, 'Email address'), 'ada@example.com');
      await tester.enterText(find.widgetWithText(TextField, 'Password'), 'wrong-guess-1');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Sign in'));

      final error = find.text('The email address or password is not right.');
      expect(error, findsOneWidget);
      expect(tester.widget<Text>(error).style?.color, tester.element(error).colors.negative);
      expect(
        find.ancestor(
          of: error,
          matching: find.byWidgetPredicate(
            (w) => w is Semantics && w.properties.liveRegion == true,
          ),
        ),
        findsWidgets,
      );
    });
  });

  group('Admin', () {
    Future<void> openAdmin(WidgetTester tester, {String state = 'household'}) =>
        openFromMore(tester, 'Admin', state: state).then((_) {});

    testWidgets(
      'a healthy server: Healthy, today\'s backup time and the version; never "Up to date"',
      (tester) async {
        await openAdmin(tester);

        expect(find.text('This server. Only instance admins see this.'), findsOneWidget);
        expect(find.text('Healthy'), findsOneWidget);
        // 09:00Z on the day the fixture was checked, said in this phone's own time.
        expect(find.textContaining(RegExp(r'^Today, \d')), findsOneWidget);
        expect(find.text('0.2.0+1a2b3c4'), findsOneWidget);
        expect(find.textContaining('Up to date'), findsNothing);
      },
    );

    testWidgets('warnings are counted in the warning colour and open System health', (
      tester,
    ) async {
      await openAdmin(tester, state: 'health-attention');

      final count = find.text('2 things to look at');
      expect(count, findsOneWidget);
      expect(tester.widget<Text>(count).style?.color, tester.element(count).colors.warning);
      await tapVisible(tester, find.text('Health'));
      expect(find.text('System health'), findsWidgets);
    });

    testWidgets('no backup yet is said in the negative colour', (tester) async {
      await openAdmin(tester, state: 'health-none');

      final none = find.text('No backup yet');
      expect(none, findsOneWidget);
      expect(tester.widget<Text>(none).style?.color, tester.element(none).colors.negative);
      expect(find.text('1 thing to look at'), findsOneWidget);
      expect(find.textContaining('Up to date'), findsNothing);
    });

    testWidgets('a server that cannot be checked says so in both tiles', (tester) async {
      // admin-stale records no health read: the fake answers 404, as a server a release behind.
      await openAdmin(tester, state: 'admin-stale');
      expect(find.text("Couldn't check"), findsNWidgets(2));
      expect(find.textContaining('Up to date'), findsNothing);
    });

    testWidgets("each optional feature's row says what it sends", (tester) async {
      await openAdmin(tester);
      await openOptionalFeatures(tester);

      await revealIn(tester, find.text('All off by default. Each says what it sends.'));
      for (final (name, sends) in [
        ('Bank connections', "SimpleFIN, with each household's own account."),
        ('Live metal prices', 'Sends only the metal names.'),
        ('Investment prices', 'Sends only the ticker symbols.'),
        ('House price index', 'Downloads a public file. Sends nothing about you.'),
        ('VIN lookup', "Sends only the VIN, to the US government's decoder."),
        ('Notifications', 'Each member chooses where theirs go.'),
      ]) {
        await revealIn(tester, find.text(sends));
        final row = find.ancestor(of: find.text(sends), matching: find.byType(SettingsRow));
        expect(
          find.descendant(of: row, matching: find.text(name)),
          findsOneWidget,
          reason: name,
        );
      }
    });

    testWidgets('new sign-ups is Invite only or Anyone', (tester) async {
      await openAdmin(tester);
      await revealIn(tester, find.text('Invite only'));
      final choice = tester.widget<SegmentedButton<bool>>(find.byType(SegmentedButton<bool>));
      expect(choice.selected, {false});
      expect(find.text('Anyone'), findsOneWidget);
    });

    testWidgets('people on this server: name, email and joined; no household, no last seen', (
      tester,
    ) async {
      await openAdmin(tester);

      await revealIn(tester, find.text('Admins manage accounts, never household money.'));
      final people = card('People on this server');
      expect(find.descendant(of: people, matching: find.text('ada@example.com')), findsOneWidget);
      expect(
        find.descendant(of: people, matching: find.textContaining('Joined ')),
        findsNWidgets(3),
      );
      expect(find.descendant(of: people, matching: find.text('Instance admin')), findsOneWidget);
      expect(find.descendant(of: people, matching: find.text('Active')), findsNWidgets(3));
      expect(find.descendant(of: people, matching: find.textContaining('Household')), findsNothing);
      expect(find.descendant(of: people, matching: find.textContaining('Last seen')), findsNothing);
    });
  });

  group('large text', () {
    for (final (entry, who) in [
      ('Preferences', 'viewer'),
      ('Household', 'owner'),
      ('Devices', 'viewer'),
      ('Admin', 'owner'),
    ]) {
      testWidgets('$entry at 2x text draws without overflow', (tester) async {
        final phone = TestPhone(server: FixtureServer.load('household', state: 'household'))
          ..signedIn(who);
        await pumpApp(tester, phone, textScale: 2);
        await tapVisible(tester, find.text('More').last);
        await tapVisible(tester, find.text(entry).last);
        // Scroll the whole screen: an overflow anywhere is an exception the test then fails on.
        for (var i = 0; i < 12; i++) {
          await tester.drag(find.byType(Scrollable).first, const Offset(0, -500));
          await tester.pumpAndSettle();
        }
        expect(tester.takeException(), isNull);
      });
    }

    testWidgets('Sign in at 2x text draws without overflow', (tester) async {
      final phone = TestPhone(server: FixtureServer.load('household', state: 'household'))
        ..connected();
      await pumpApp(tester, phone, textScale: 2);
      await tapVisible(tester, find.text('Sign in with my account'));
      await tester.drag(find.byType(Scrollable).first, const Offset(0, -800));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    });
  });
}
