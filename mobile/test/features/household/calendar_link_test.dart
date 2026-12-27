import 'package:budget_owl/core/server/server_address.dart';
import 'package:budget_owl/features/calendar/data/calendar_feeds.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import 'helpers.dart';

/// Preferences → Calendar link (#153, ADR-0075), against exchanges recorded from the real stack
/// by `MobileHouseholdFixtureIT`.
void main() {
  const token = 'fixtureCalendarLinkAlan00000000000000000000';

  testWidgets('says the administrator has not turned links on, and offers nothing to press', (
    tester,
  ) async {
    await openFromMore(tester, 'Preferences', who: 'viewer');
    await openCalendarFeed(tester);

    await revealIn(tester, find.text('Calendar link').last);
    expect(find.textContaining('hasn’t turned calendar links on'), findsWidgets);
    expect(find.widgetWithText(FilledButton, 'Make a calendar link'), findsNothing);
  });

  testWidgets('a VIEWER makes a link, sees it once on this server, copies it and turns it off', (
    tester,
  ) async {
    final (server, phone) = await openFromMore(
      tester,
      'Preferences',
      state: 'calendar-on',
      who: 'viewer',
    );
    await openCalendarFeed(tester);
    expect(find.textContaining('Anyone who has the link can see what it shows'), findsOneWidget);
    expect(find.textContaining('Google, Apple or Microsoft keep a copy'), findsOneWidget);

    await tapVisible(tester, find.widgetWithText(FilledButton, 'Make a calendar link'));

    expect(writes(server), ['POST /api/calendar-feeds']);
    expect(server.state, 'calendar-made');
    const link = '$testServerOrigin/cal/$token.ics';
    expect(find.text(link), findsOneWidget);
    expect(find.textContaining('shown only now'), findsOneWidget);
    expect(phone.clipboard.text, isNull, reason: 'nothing copies the link on its own');

    await tapVisible(tester, find.widgetWithText(FilledButton, 'Copy link'));
    expect(phone.clipboard.text, link);
    expect(phone.clipboard.sensitive, isTrue);

    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Turn off link'));
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Turn off link').last);

    expect(writes(server), ['POST /api/calendar-feeds', 'DELETE /api/calendar-feeds/cal-alan']);
    expect(server.state, 'calendar-on');
    expect(find.text('Your calendar link is off.'), findsOneWidget);
    expect(find.text(link), findsNothing);
    expect(phone.clipboard.text, isNull, reason: 'a dead link is taken back off the clipboard');
  });

  testWidgets('warns that a link on a plain http server is fetched unencrypted', (tester) async {
    const origin = 'http://127.0.0.1:8080';
    final server = FixtureServer.load('household', state: 'calendar-on', origin: origin);
    final phone = TestPhone(server: server, allowLocalCleartext: true)..signedIn('viewer');
    phone.store.values['budget_owl.server'] = origin;
    phone.store.values['budget_owl.token_origin'] = origin;
    await pumpApp(tester, phone);
    await tapVisible(tester, find.text('More').last);
    await tapVisible(tester, find.text('Preferences').last);
    await openCalendarFeed(tester);

    await revealIn(tester, find.byKey(const ValueKey('calendar-plain-http')));
    expect(find.textContaining('fetch this link unencrypted'), findsOneWidget);
    expect(find.textContaining('Changing your password or leaving the household'), findsOneWidget);
  });

  testWidgets('an https server gets no such warning', (tester) async {
    await openFromMore(tester, 'Preferences', state: 'calendar-on', who: 'viewer');
    await openCalendarFeed(tester);

    await revealIn(tester, find.text('Make a calendar link'));
    expect(find.byKey(const ValueKey('calendar-plain-http')), findsNothing);
  });

  testWidgets('the administrator sees the switch and what turning it off does', (tester) async {
    final (server, _) = await openFromMore(tester, 'Admin');
    await openOptionalFeatures(tester);

    await revealIn(tester, find.text('Calendar links'));
    expect(find.text('Off. No calendar link works.'), findsOneWidget);
    expect(find.textContaining('Turning this off ends every link'), findsOneWidget);

    await tapVisible(tester, featureSwitch('Calendar links'));

    expect(writes(server), ['PATCH /api/admin/settings']);
    expect(server.state, 'calendar-on');
    expect(find.textContaining('Calendar links are on.'), findsOneWidget);
  });

  group('buildCalendarLink', () {
    final server = ServerAddress.tryRestore(testServerOrigin, allowLocalCleartext: false)!;

    test('joins the path to the server this phone is connected to', () {
      expect(buildCalendarLink('/cal/$token.ics', server), '$testServerOrigin/cal/$token.ics');
    });

    test('refuses anything but a token-shaped link on that origin', () {
      for (final path in [
        '//evil.test/cal/$token.ics',
        'https://evil.test/cal/$token.ics',
        '/cal/short.ics',
        '/cal/$token.ics?x=1',
        '/join/$token',
        '/cal/a/$token.ics',
      ]) {
        expect(buildCalendarLink(path, server), isNull, reason: path);
      }
    });
  });
}
