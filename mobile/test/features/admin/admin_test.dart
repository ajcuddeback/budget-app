import 'dart:ui' show Tristate;

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/admin/data/admin_repository.dart';
import 'package:budget_owl/features/admin/domain/admin.dart';
import 'package:budget_owl/features/admin/presentation/admin_screen.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../household/helpers.dart';

/// The admin console, against the fixtures `MobileHouseholdFixtureIT` recorded: shown only to the
/// instance administrator, refused by the server to anybody else (a household `OWNER` included),
/// and every rule the web console keeps — the secret never shown, the lockout explained, the
/// provider's switch-off confirmed, and a stale save told rather than overwritten.
void main() {
  Future<(FixtureServer, TestPhone)> openConsole(
    WidgetTester tester, {
    String state = 'household',
  }) => openFromMore(tester, 'Admin', state: state);

  Finder switchFor(String title) => find.widgetWithText(SwitchListTile, title);

  Future<void> save(WidgetTester tester) =>
      tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

  /// What the console sent, recorded by `MobileHouseholdFixtureIT` as [path] in [state].
  Map<String, Object?> recorded(String state, {String? then}) =>
      fixtureRequest('household', state: state, path: '/api/admin/settings', then: then);

  group('who sees it', () {
    testWidgets('More lists Admin for the administrator, last', (tester) async {
      await signInAs(tester, 'owner');
      await tapVisible(tester, find.text('More').last);
      expect(find.text('Admin'), findsOneWidget);
    });

    testWidgets("More → About names this app's version, and the server's for the administrator", (
      tester,
    ) async {
      await signInAs(tester, 'owner');
      await tapVisible(tester, find.text('More').last);
      await tapVisible(tester, find.text('About'));

      expect(find.text('This app'), findsOneWidget);
      expect(find.text(appVersion), findsOneWidget);
      expect(find.text('Your server'), findsOneWidget);
      expect(find.text('0.2.0+1a2b3c4'), findsOneWidget);
    });

    testWidgets('a household OWNER who is not the administrator is not offered it', (tester) async {
      final server = await signInAs(tester, 'member', state: 'grace-owner');
      await tapVisible(tester, find.text('More').last);
      expect(find.text('Household'), findsOneWidget);
      expect(find.text('Admin'), findsNothing);
      // Nor the server's version, which only the administrator's API carries.
      await tapVisible(tester, find.text('About'));
      expect(find.text(appVersion), findsOneWidget);
      expect(find.text('Your server'), findsNothing);
      expect(server.served.where((s) => s.contains('/api/admin/')), isEmpty);
    });

    testWidgets('a deep link to the console takes anybody else back to More, unread', (
      tester,
    ) async {
      final server = await signInAs(tester, 'member', state: 'grace-owner');
      containerOf(tester).read(routerProvider).go('/more/admin');
      await settle(tester);

      expect(find.byType(AdminScreen), findsNothing);
      expect(find.text('Debt plan'), findsOneWidget);
      expect(server.served.where((s) => s.contains('/api/admin/')), isEmpty);
    });

    testWidgets('the server refuses anybody else regardless, and the refusal is translated', (
      tester,
    ) async {
      await signInAs(tester, 'member', state: 'grace-owner');
      final container = containerOf(tester);
      final settings = container.listen(settingsProvider, (_, _) {});
      addTearDown(settings.close);
      await settle(tester);

      final read = container.read(settingsProvider).error;
      final write = await tester.runAsync(
        () => refusal(
          () => container.read(adminWriterProvider).saveSettings({
            'registrationOpen': true,
            'version': 0,
          }),
        ),
      );

      for (final refused in [read, write]) {
        expect(refused?.status, 403);
        expect(refused?.code, 'not-instance-admin');
        expect(english(refused!), 'Only the instance administrator can do that.');
      }
    });
  });

  group('optional features fold', () {
    testWidgets('start folded under a heading that says how many are on', (tester) async {
      final handle = tester.ensureSemantics();
      final (server, _) = await openConsole(tester);
      final heading = find.byType(FeaturesHeading);

      await revealIn(tester, heading);
      // The recorded console has every switch off.
      expect(find.text('Optional features (all off)', findRichText: true), findsOneWidget);
      expect(find.text('All off by default. Each says what it sends.'), findsOneWidget);
      expect(featureSwitch('Live metal prices'), findsNothing);
      var node = tester.getSemantics(heading);
      expect(node.label, 'Optional features (all off)');
      expect(node.getSemanticsData().flagsCollection.isButton, isTrue);
      expect(node.getSemanticsData().flagsCollection.isHeader, isTrue);
      expect(node.getSemanticsData().flagsCollection.isExpanded, Tristate.isFalse);

      await tester.tap(heading);
      await settle(tester);

      await revealIn(tester, featureSwitch('Live metal prices'));
      expect(featureSwitch('Live metal prices'), findsOneWidget);
      node = tester.getSemantics(heading);
      expect(node.getSemanticsData().flagsCollection.isExpanded, Tristate.isTrue);

      await revealIn(tester, heading);
      await tester.tap(heading);
      await settle(tester);
      expect(featureSwitch('Live metal prices'), findsNothing);
      expect(writes(server), isEmpty, reason: 'folding writes nothing');
      handle.dispose();
    });

    test('count the switches that are on, and none an older server does not send', () {
      InstanceSettings settings(Map<String, Object?> features) => InstanceSettings.fromJson({
        'registrationOpen': false,
        'passwordLoginEnabled': true,
        'passwordLoginLocked': true,
        'oidcEnabled': false,
        'oidcClientSecretSet': false,
        'oidcProvisioningEnabled': false,
        'version': 1,
        ...features,
      });

      expect(optionalFeaturesOn(settings({})), 0);
      expect(
        optionalFeaturesOn(
          settings({
            'bankConnectionsEnabled': true,
            'metalPricesEnabled': true,
            'securityPricesEnabled': false,
            'housePriceIndexEnabled': false,
            'vinLookupEnabled': true,
            'notificationsEnabled': false,
            'calendarFeedsEnabled': true,
          }),
        ),
        4,
      );
    });
  });

  group('the console', () {
    testWidgets('shows the instance, the rules beside their switches, and who can sign in', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester);

      expect(find.text('0.2.0+1a2b3c4'), findsOneWidget);
      expect(find.text('ada@example.com'), findsWidgets);
      expect(find.text('3'), findsOneWidget);
      expect(
        find.textContaining('Anyone who can reach this server can make an account'),
        findsOneWidget,
      );
      // Locked: the rule, and no switch that would answer 409.
      expect(find.text('Email and password sign-in is on.'), findsOneWidget);
      expect(switchFor('Offer sign-in with an email address and a password'), findsNothing);
      // The provider is off: none of its fields, and so no secret field at all.
      expect(find.widgetWithText(TextFormField, 'Client secret'), findsNothing);
      await revealIn(tester, find.text('Instance admin').last);
      expect(find.text('Active'), findsNWidgets(3));
      expect(writes(server), isEmpty);
    });

    testWidgets('investment prices are off, say what would be sent, and need a key first', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester);
      await openOptionalFeatures(tester);

      await revealIn(tester, find.text('Investment prices'));
      // Live metal prices say the same when off.
      expect(find.text('Off. This server looks nothing up.'), findsNWidgets(2));
      expect(
        find.textContaining('security-prices.invalid sees your server’s IP address'),
        findsOneWidget,
      );
      // The recording's server has no key: no switch, the variable named instead.
      expect(
        find.text('Needs your own free Tiingo API key in BUDGETOWL_SECURITY_PRICES_API_KEY.'),
        findsOneWidget,
      );
      expect(featureSwitch('Investment prices'), findsNothing);
      expect(writes(server), isEmpty);
    });

    testWidgets(
      'the house price index is off and says what is downloaded, and that nothing is sent',
      (tester) async {
        final (server, _) = await openConsole(tester);
        await openOptionalFeatures(tester);

        await revealIn(tester, find.text('House price index'));
        expect(find.text('Off. This server downloads nothing.'), findsOneWidget);
        expect(
          find.textContaining('downloads FHFA’s House Price Index from www.fhfa.gov once a month'),
          findsOneWidget,
        );
        expect(
          find.text(
            'It is a free public file. Nothing about your household or your homes is sent.',
          ),
          findsOneWidget,
        );
        expect(find.text('www.fhfa.gov sees your server’s IP address.'), findsOneWidget);
        expect(featureSwitch('House price index'), findsOneWidget);
        expect(writes(server), isEmpty);
      },
    );
    testWidgets('VIN lookup is off and says only the VIN would be sent, and to whom', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester);
      await openOptionalFeatures(tester);

      await revealIn(tester, find.text('VIN lookup'));
      expect(find.text('Off. This server sends no VIN anywhere.'), findsOneWidget);
      expect(
        find.textContaining(
          'Only when a member taps Fill in from the VIN, your server sends the VIN to vin-lookup.invalid',
        ),
        findsOneWidget,
      );
      expect(find.textContaining('Only the VIN is sent.'), findsOneWidget);
      await revealIn(tester, featureSwitch('VIN lookup'));
      expect(writes(server), isEmpty);
    });

    testWidgets('opening registration says so first, then sends only it, with the version', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester);

      await tapVisible(tester, find.text('Anyone'));
      expect(find.textContaining('Saving now will open registration.'), findsOneWidget);
      await save(tester);

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(server.state, 'registration-open');
      expect(recorded('household', then: 'registration-open'), {
        'registrationOpen': true,
        'version': 0,
      });
      expect(find.text('Saved.'), findsOneWidget);
    });

    testWidgets('an untouched form sends nothing, and says so', (tester) async {
      final (server, _) = await openConsole(tester);
      await save(tester);

      expect(find.text('Nothing had changed, so nothing was saved.'), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets('a provider: the issuer must be https, the secret is sent once and never shown', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester);
      await tapVisible(tester, find.text('Anyone'));
      await save(tester);
      final body = recorded('registration-open', then: 'oidc-on');

      await tapVisible(tester, switchFor('Offer sign-in through my provider'));
      expect(find.text('No secret set.'), findsOneWidget);
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Issuer URL'),
        'http://id.example.org',
      );
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Client ID'),
        body['oidcClientId']! as String,
      );
      final secret = body['oidcClientSecret']! as String;
      await tester.enterText(find.widgetWithText(TextFormField, 'Client secret'), secret);
      await save(tester);
      // Refused here, before anything is sent, and for the issuer alone: over http:// the client
      // secret would cross the network in clear.
      expect(find.textContaining('http:// only on this machine'), findsOneWidget);
      expect(find.text('This field is required.'), findsNothing);
      expect(writes(server), ['PATCH /api/admin/settings']);

      await tester.enterText(
        find.widgetWithText(TextFormField, 'Issuer URL'),
        body['oidcIssuerUri']! as String,
      );
      final field = tester.widget<EditableText>(
        find.descendant(
          of: find.widgetWithText(TextFormField, 'Client secret'),
          matching: find.byType(EditableText),
        ),
      );
      expect(field.obscureText, isTrue);
      expect(field.enableSuggestions, isFalse);
      // Not visiblePassword: on Android that variation tells the keyboard the text is shown in
      // clear, and some keyboards then offer it in their suggestion strip.
      expect(field.keyboardType, isNot(TextInputType.visiblePassword));
      expect(drawn(secret), findsNothing);
      await save(tester);

      expect(writes(server), ['PATCH /api/admin/settings', 'PATCH /api/admin/settings']);
      expect(server.state, 'oidc-on');
      expect(find.text('Saved.'), findsOneWidget);
      expect(find.text('A secret is set.'), findsOneWidget);
      // Empty after the save, as on every load: there is no value to put in it.
      final after = tester.widget<TextFormField>(
        find.widgetWithText(TextFormField, 'Client secret'),
      );
      expect(after.controller?.text, isEmpty);
    });

    testWidgets('turning the provider off is confirmed; cancelling puts the switch back', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester, state: 'oidc-on');

      await tapVisible(tester, switchFor('Offer sign-in through my provider'));
      expect(find.textContaining('turns email and password sign-in back on'), findsOne);
      await save(tester);
      expect(find.text('Turn off single sign-on?'), findsOneWidget);
      await tapVisible(tester, find.text('Cancel'));

      expect(writes(server), isEmpty);
      expect(
        tester.widget<SwitchListTile>(switchFor('Offer sign-in through my provider')).value,
        isTrue,
      );

      await tapVisible(tester, switchFor('Offer sign-in through my provider'));
      await save(tester);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Turn it off'));

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(recorded('oidc-on', then: 'oidc-off'), {'oidcEnabled': false, 'version': 2});
      expect(server.state, 'oidc-off');
    });

    testWidgets('somebody saved first: a 409 names what moved and keeps what was typed', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester, state: 'admin-stale');
      final body = recorded('admin-stale', then: 'admin-conflict');

      await tapVisible(tester, switchFor('Offer sign-in through my provider'));
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Client secret'),
        body['oidcClientSecret']! as String,
      );
      await save(tester);

      expect(server.state, 'admin-conflict');
      expect(find.textContaining('Somebody else saved first'), findsOneWidget);
      // Names only — one of these fields is a secret.
      expect(find.textContaining('•  New sign-ups'), findsOneWidget);
      expect(drawn('placeholder'), findsNothing);
      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save')).onPressed,
        isNull,
      );
      expect(
        tester.widget<SwitchListTile>(switchFor('Offer sign-in through my provider')).value,
        isTrue,
      );

      await tapVisible(tester, find.text('Save my changes anyway'));

      expect(writes(server), ['PATCH /api/admin/settings', 'PATCH /api/admin/settings']);
      expect(server.state, 'conflict-saved');
      expect(recorded('admin-conflict')['version'], 4);
      expect(find.text('Saved.'), findsOneWidget);
    });

    testWidgets('"take the latest" drops what was typed and sends nothing', (tester) async {
      final (server, _) = await openConsole(tester, state: 'admin-stale');
      final body = recorded('admin-stale', then: 'admin-conflict');

      await tapVisible(tester, switchFor('Offer sign-in through my provider'));
      await tester.enterText(
        find.widgetWithText(TextFormField, 'Client secret'),
        body['oidcClientSecret']! as String,
      );
      await save(tester);
      await tapVisible(tester, find.text('Take the latest'));

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(
        tester.widget<SwitchListTile>(switchFor('Offer sign-in through my provider')).value,
        isFalse,
      );
      expect(find.textContaining('Somebody else saved first'), findsNothing);
    });

    testWidgets(
      'once an owner has proved the provider, password sign-in can go — the way back named first',
      (tester) async {
        final (server, _) = await openConsole(tester, state: 'oidc-proven');
        final password = switchFor('Offer sign-in with an email address and a password');
        expect(password, findsOneWidget);

        await tapVisible(tester, password);
        expect(find.text('deploy/restore-password-login.sh'), findsOneWidget);
        await save(tester);

        expect(writes(server), ['PATCH /api/admin/settings']);
        expect(recorded('oidc-proven'), {'passwordLoginEnabled': false, 'version': 5});
        expect(server.state, 'password-off');
        // Off, the switch stays offered, so turning it back on is never unreachable from here.
        expect(tester.widget<SwitchListTile>(password).value, isFalse);
      },
    );

    testWidgets('proof withdrawn meanwhile: the 409 explains itself and the screen re-reads', (
      tester,
    ) async {
      final (server, _) = await openConsole(tester, state: 'proof-withdrawn');

      await tapVisible(tester, switchFor('Offer sign-in with an email address and a password'));
      await save(tester);

      expect(server.state, 'locked-refused');
      expect(
        find.textContaining("Can't turn off password sign-in until an owner signs in"),
        findsOne,
      );
      expect(switchFor('Offer sign-in with an email address and a password'), findsNothing);
      expect(find.text('Email and password sign-in is on.'), findsOneWidget);
    });

    testWidgets('offline, saving is disabled and the writer refuses on its own', (tester) async {
      final (server, _) = await openConsole(tester);
      // The server stays reachable, so a write the writer did not refuse would be served.
      final container = containerOf(tester);
      container.read(reachabilityProvider.notifier).record(Reachability.offline);
      await settle(tester);

      expect(
        tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'Save')).onPressed,
        isNull,
      );
      final refused = await tester.runAsync(
        () => refusal(
          () => container.read(adminWriterProvider).saveSettings({
            'registrationOpen': true,
            'version': 0,
          }),
        ),
      );
      expect(refused?.kind, AppErrorKind.offline);
      expect(writes(server), isEmpty);
    });
  });

  group('the time zone', () {
    Override deviceZone(String? name) => deviceTimeZoneProvider.overrideWithValue(() async => name);

    testWidgets('is a row under This instance, saying none is chosen yet', (tester) async {
      final (server, _) = await openConsole(tester);

      expect(find.text('Time zone'), findsWidgets);
      expect(find.text('Choose a time zone'), findsOneWidget);
      expect(find.textContaining('Today and this month follow this zone'), findsOneWidget);
      expect(writes(server), isEmpty);
      // The list is read when the picker opens, not before.
      expect(server.served.where((s) => s.contains('time-zones')), isEmpty);
    });

    testWidgets('opens a searchable list from the server, by region, and saves the one picked', (
      tester,
    ) async {
      final (server, _) = await openFromMore(tester, 'Admin', overrides: [deviceZone(null)]);

      await tapVisible(tester, find.text('Time zone').last);
      expect(server.served, contains('GET /api/admin/time-zones'));
      expect(find.text('Search time zones'), findsOneWidget);
      await tester.enterText(find.widgetWithText(TextField, 'Search time zones'), 'tokyo');
      await tester.pumpAndSettle();
      expect(find.text('Asia'), findsOneWidget);
      expect(find.text('Tokyo'), findsOneWidget);
      expect(find.text('Paris'), findsNothing);
      await tester.tap(find.text('Tokyo'));
      await settle(tester);

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(server.state, 'zone-picked');
      expect(recorded('household', then: 'zone-picked'), {'timeZone': 'Asia/Tokyo', 'version': 0});
      expect(find.text('Time zone saved: Asia/Tokyo.'), findsOneWidget);
      expect(find.text('Asia/Tokyo'), findsOneWidget);
    });

    testWidgets('a search that matches nothing says so', (tester) async {
      await openFromMore(tester, 'Admin', overrides: [deviceZone(null)]);

      await tapVisible(tester, find.text('Time zone').last);
      await tester.enterText(find.widgetWithText(TextField, 'Search time zones'), 'zzzz');
      await tester.pumpAndSettle();

      expect(find.text('No time zone matches.'), findsOneWidget);
    });

    testWidgets('takes this device’s zone once, when none was ever chosen, and says so', (
      tester,
    ) async {
      final (server, _) = await openFromMore(
        tester,
        'Admin',
        overrides: [deviceZone('America/New_York')],
      );

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(server.state, 'zone-from-device');
      expect(recorded('household', then: 'zone-from-device'), {
        'timeZone': 'America/New_York',
        'version': 0,
      });
      expect(find.textContaining("Set from this device's time zone."), findsOneWidget);
      expect(find.text('America/New_York'), findsOneWidget);
    });

    testWidgets('leaves a zone that was chosen alone', (tester) async {
      final (server, _) = await openFromMore(
        tester,
        'Admin',
        state: 'zone-picked',
        overrides: [deviceZone('America/New_York')],
      );

      expect(find.text('Asia/Tokyo'), findsOneWidget);
      expect(writes(server), isEmpty);
    });

    testWidgets('says why a save was refused, and does not try again', (tester) async {
      final (server, _) = await openFromMore(
        tester,
        'Admin',
        overrides: [deviceZone('Mars/Olympus_Mons')],
      );

      expect(writes(server), ['PATCH /api/admin/settings']);
      expect(find.byIcon(Icons.error_outline), findsOneWidget);
      expect(find.textContaining("Set from this device's time zone."), findsNothing);
      expect(find.text('Choose a time zone'), findsOneWidget);
    });

    testWidgets('is hidden from a server that does not send one', (tester) async {
      final (server, _) = await openFromMore(
        tester,
        'Admin',
        overrides: [
          deviceZone('America/New_York'),
          settingsProvider.overrideWith(_OlderServer.new),
        ],
      );

      expect(find.text('Time zone'), findsNothing);
      expect(find.text('Choose a time zone'), findsNothing);
      expect(writes(server), isEmpty);
    });
  });
}

/// What `GET /api/admin/settings` is from a server a release behind: no `timeZone` at all.
final class _OlderServer extends SettingsResource {
  @override
  InstanceSettings decode(JsonMap json) => super.decode({...json}..remove('timeZone'));
}

/// Text that is **drawn** containing [value]: a `Text` or `RichText`. An obscured field's
/// `EditableText` holds what was typed and draws dots, so it is deliberately not matched.
Finder drawn(String value) => find.byWidgetPredicate(
  (widget) => switch (widget) {
    Text(:final data?) => data.contains(value),
    RichText(:final text) => text.toPlainText().contains(value),
    _ => false,
  },
);

/// Signed in as [who], on the Transactions tab.
Future<FixtureServer> signInAs(
  WidgetTester tester,
  String who, {
  String state = 'household',
}) async {
  final server = FixtureServer.load('household', state: state);
  await pumpApp(tester, TestPhone(server: server)..signedIn(who));
  return server;
}
