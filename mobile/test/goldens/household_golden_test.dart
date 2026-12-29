import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/session/current_user.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/logs_shape.dart';
import 'golden_harness.dart';

/// Household, Preferences and Admin (slice 15, phase 2), drawn at 390×844 from the fixtures
/// `MobileHouseholdFixtureIT` recorded from the real API. `tools/mobile-check.sh` renders them;
/// **read every PNG** — a golden nobody looked at is not a check.
void main() => runGoldens(scenarios);

/// Signed in as [who] against the household fixtures, then More → [entry].
Future<TestPhone> openFromMore(
  WidgetTester tester,
  Variant v,
  String entry, {
  String file = 'household',
  String state = 'household',
  String who = 'owner',
  bool cardReminders = true,
}) async {
  final phone = await signedInPhone(
    tester,
    v,
    file: file,
    state: state,
    who: who,
    cardReminders: cardReminders,
  );
  await tapText(tester, 'More');
  await tapText(tester, entry);
  return phone;
}

/// The phone loses its connection, two hours pass, and the screen is pulled to refresh: what it
/// shows then is the cached copy with its stale label, and every write disabled.
Future<void> goStale(WidgetTester tester, TestPhone phone) async {
  (phone.server as FixtureServer).offline = true;
  phone.now = demoNow.add(const Duration(hours: 2));
  await tester.fling(find.byType(ListView).first, const Offset(0, 400), 1000);
  await settle(tester);
}

/// Scrolls the screen until [text] is in view, for a state further down a long screen.
Future<void> scrollTo(WidgetTester tester, String text) async {
  await revealIn(tester, find.text(text).last);
  await settle(tester);
}

/// Taps [text] in the invite sheet, scrolling **the sheet's list** to it. Not the harness's
/// "last Scrollable": a text field and the link's SelectableText each have one inside them.
Future<void> tapInSheet(WidgetTester tester, String text) async {
  final target = find.text(text);
  // Dragged on plain text that is on screen: a drag that starts on the selectable link or a text
  // field selects text instead of scrolling, and the list builds a little past its edge.
  Finder plain() => find
      .descendant(
        of: find.byType(ListView).last,
        matching: find.byWidgetPredicate((w) => w is Text && w.data != null),
      )
      .hitTestable();
  if (target.evaluate().isEmpty) {
    // The sheet keeps its scroll offset when its content changes: start from the top.
    await tester.drag(plain().first, const Offset(0, 3000));
    await tester.pumpAndSettle();
  }
  for (var i = 0; i < 30 && target.evaluate().isEmpty; i++) {
    await tester.drag(plain().last, const Offset(0, -200));
    await tester.pumpAndSettle();
  }
  await tester.ensureVisible(target.last);
  await tester.pumpAndSettle();
  await tester.tap(target.last);
  await settle(tester);
}

Future<void> inviteEdsger(WidgetTester tester) async {
  await tapText(tester, 'Invite someone');
  await tester.enterText(
    find.widgetWithText(TextFormField, 'Their email address'),
    'edsger@example.com',
  );
  await tapInSheet(tester, 'Viewer');
  await tapInSheet(tester, 'Create link');
}

final List<Scenario> scenarios = [
  // ---- Household
  Scenario('household', everyWay, (tester, v) => openFromMore(tester, v, 'Household')),

  Scenario('household-members', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await scrollTo(tester, 'Alan');
    return phone;
  }),

  Scenario('household-details', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await scrollTo(tester, 'Rules for new rows');
    return phone;
  }),

  Scenario('household-edit', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Rename'));
    return phone;
  }),

  Scenario('household-role-menu', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapVisible(tester, find.byType(PopupMenuButton<Role>).first);
    return phone;
  }),

  Scenario('household-role-confirm', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapVisible(tester, find.byType(PopupMenuButton<Role>).first);
    await tapText(tester, 'Viewer');
    return phone;
  }),

  Scenario('household-viewer', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household', who: 'viewer');
    await scrollTo(tester, 'Leave');
    return phone;
  }),

  Scenario('household-refused', bothThemes, (tester, v) async {
    // Grace's phone read the household while she was an owner; demoted since, the server refuses.
    final phone = await openFromMore(tester, v, 'Household', state: 'grace-demoted', who: 'member');
    await scrollTo(tester, 'Alan');
    await tapVisible(tester, find.byType(PopupMenuButton<Role>).last);
    await tapText(tester, 'Member');
    await tapText(tester, 'Make member');
    await scrollTo(tester, 'People');
    return phone;
  }),

  Scenario('household-offline-stale', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('household-error', bothThemes, (tester, v) async {
    final phone = await signedInPhone(tester, v, file: 'household', state: 'household');
    final server = phone.server as FixtureServer;
    await tapText(tester, 'More');
    server.offline = true;
    await tapText(tester, 'Household');
    return phone;
  }),

  Scenario('household-remove-confirm', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);
    return phone;
  }),

  Scenario('invite-form', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapText(tester, 'Invite someone');
    return phone;
  }),

  Scenario('invite-link', [light, dark, rtl], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await inviteEdsger(tester);
    await tapInSheet(tester, 'Copy link');
    return phone;
  }),

  Scenario('invite-revoked', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await inviteEdsger(tester);
    await tapInSheet(tester, 'Revoke link');
    return phone;
  }),

  Scenario('invite-refused', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Household');
    await tapText(tester, 'Invite someone');
    await tester.enterText(
      find.widgetWithText(TextFormField, 'Their email address'),
      'grace@example.com',
    );
    await tapInSheet(tester, 'Create link');
    return phone;
  }),

  // ---- Preferences
  Scenario('preferences', everyWay, (tester, v) {
    return openFromMore(tester, v, 'Preferences', who: 'viewer');
  }),

  // Card reminders (#23): an owner on a household with a card, reminders on.
  Scenario('preferences-card-reminders', const [light, dark, large], (tester, v) async {
    final phone = await openFromMore(
      tester,
      v,
      'Preferences',
      file: 'cards',
      state: 'card-interest',
    );
    await revealIn(tester, find.text('Card reminders'));
    return phone;
  }),

  // #199: this phone names the card in its reminders.
  Scenario('preferences-card-reminder-names', const [light, dark, large], (tester, v) async {
    final phone = TestPhone(
      server: FixtureServer.load('cards', state: 'card-interest'),
      cardReminderNames: true,
    )..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'More');
    await tapText(tester, 'Preferences');
    await revealIn(tester, find.text('Name the card in reminders'));
    return phone;
  }),

  // Turned on where the phone refuses notifications: the switch stays off and says why.
  Scenario('preferences-card-reminders-refused', bothThemes, (tester, v) async {
    final phone = await openFromMore(
      tester,
      v,
      'Preferences',
      file: 'cards',
      state: 'card-interest',
      cardReminders: false,
    );
    phone.reminders
      ..notificationsAllowed = false
      ..allowsWhenAsked = false;
    await revealIn(tester, find.text('Card reminders'));
    // Redesign (A): the switch sits at the row's end, apart from its words.
    await tapVisible(
      tester,
      find.descendant(
        of: find.ancestor(of: find.text('Card reminders'), matching: find.byType(SettingsRow)),
        matching: find.byType(Switch),
      ),
    );
    await revealIn(tester, find.textContaining('Notifications are off'));
    return phone;
  }),

  Scenario('preferences-saved', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', state: 'prefs-saved', who: 'viewer');
    return phone;
  }),

  Scenario('preferences-offline', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', who: 'viewer');
    (phone.server as FixtureServer).offline = true;
    ProviderScope.containerOf(tester.element(find.byType(MaterialApp)))
        .read(reachabilityProvider.notifier)
        .record(Reachability.offline);
    await settle(tester);
    return phone;
  }),

  // ---- Settings, Redesign (A): the cards further down, and the password form.
  Scenario('preferences-privacy', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', who: 'viewer');
    await scrollTo(tester, 'Reminders and calendars');
    return phone;
  }),

  Scenario('preferences-about', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', who: 'viewer');
    await scrollTo(tester, 'Stored on your server only.');
    return phone;
  }),

  Scenario('password-form', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', who: 'viewer');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Change'));
    return phone;
  }),

  Scenario('password-wrong-current', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', who: 'viewer');
    (phone.server as FixtureServer).intercept = (method, uri, body) =>
        method == 'POST' && uri.path == '/api/auth/password'
        ? (status: 403, body: {'status': 403, 'code': 'current-password-incorrect'})
        : null;
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Change'));
    await tester.enterText(find.widgetWithText(TextFormField, 'Current password'), 'not it');
    await tester.enterText(
      find.widgetWithText(TextFormField, 'New password'),
      'a new and longer passphrase',
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Change password'));
    return phone;
  }),

  // ---- Calendar link (#153, ADR-0075): before one is made, and the link shown once.
  Scenario('calendar-link-none', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', state: 'calendar-on', who: 'viewer');
    await tapVisible(tester, find.byTooltip('Calendar feed'));
    await scrollTo(tester, 'Make a calendar link');
    return phone;
  }),

  Scenario('calendar-link-made', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Preferences', state: 'calendar-on', who: 'viewer');
    await tapVisible(tester, find.byTooltip('Calendar feed'));
    await scrollTo(tester, 'Make a calendar link');
    await tapText(tester, 'Make a calendar link');
    await scrollTo(tester, 'Copy link');
    return phone;
  }),

  // ---- Admin
  Scenario('admin', everyWay, (tester, v) => openFromMore(tester, v, 'Admin')),

  // ---- Admin → System health (ADR-0070)
  Scenario('system-health', everyWay, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await tapVisible(tester, find.text('Health'));
    return phone;
  }),

  Scenario('system-health-jobs', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await tapVisible(tester, find.text('Health'));
    await scrollTo(tester, 'Net worth history');
    return phone;
  }),

  Scenario('system-health-attention', everyWay, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'health-attention');
    await tapVisible(tester, find.text('Health'));
    return phone;
  }),

  Scenario('system-health-failed', everyWay, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'health-failed');
    await tapVisible(tester, find.text('Health'));
    return phone;
  }),

  Scenario('system-health-no-backup', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'health-none');
    await tapVisible(tester, find.text('Health'));
    await scrollTo(tester, 'No backup record');
    return phone;
  }),

  // ---- Admin → Logs (ADR-0090), against the hand-written shapes in logs_shape.dart
  const Scenario('logs', everyWay, _openLogs),

  Scenario('logs-filters', bothThemes, (tester, v) async {
    final phone = await _openLogs(tester, v);
    await tester.tap(find.byTooltip('Filters'));
    await settle(tester);
    return phone;
  }),

  Scenario('logs-one-request', bothThemes, (tester, v) async {
    final phone = await _openLogs(tester, v, shape: LogsShape(totalPages: 3, page0Total: 130));
    await tapText(tester, 'bank sync link refused reason=rate-limited');
    await tapText(tester, 'Show everything from this request');
    return phone;
  }),

  Scenario('logs-entry', everyWay, (tester, v) async {
    final phone = await _openLogs(tester, v);
    await tapText(tester, 'bank sync link refused reason=rate-limited');
    return phone;
  }),

  Scenario('logs-download', bothThemes, (tester, v) async {
    final phone = await _openLogs(tester, v);
    await tapVisible(tester, find.widgetWithText(TextButton, 'Download'));
    return phone;
  }),

  Scenario('logs-older-server', bothThemes, (tester, v) {
    return _openLogs(tester, v, shape: LogsShape()..listStatus = 404);
  }),

  Scenario('log-settings', everyWay, (tester, v) async {
    final phone = await _openLogs(tester, v);
    await tapVisible(tester, find.widgetWithText(TextButton, 'Log settings'));
    return phone;
  }),

  Scenario('log-settings-storage', bothThemes, (tester, v) async {
    final phone = await _openLogs(tester, v);
    await tapVisible(tester, find.widgetWithText(TextButton, 'Log settings'));
    await scrollTo(tester, 'Most entries kept');
    return phone;
  }),

  // ---- Admin → Notifications (ADR-0074): the switch and the home-network list
  Scenario('admin-notifications', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await openFeatures(tester);
    await scrollTo(tester, 'Servers on your own network');
    return phone;
  }),

  // ---- Admin → Bank connections (#158, ADR-0077): the switch, and where the key is kept
  Scenario('admin-bank-connections', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await openFeatures(tester);
    await scrollTo(tester, 'This server itself and cloud metadata addresses are always refused.');
    return phone;
  }),

  // Folded by default (the owner's decision, 2026-12-27): the heading says how many are on.
  Scenario('admin-features', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    // The time zone is the last thing above the card: the folded card sits under it whole.
    await scrollTo(tester, 'Time zone');
    return phone;
  }),

  Scenario('admin-features-open', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await openFeatures(tester);
    await scrollTo(tester, 'Time zone');
    return phone;
  }),

  Scenario('admin-tiles-attention', bothThemes, (tester, v) {
    return openFromMore(tester, v, 'Admin', state: 'health-attention');
  }),

  Scenario('admin-tiles-no-backup', bothThemes, (tester, v) {
    return openFromMore(tester, v, 'Admin', state: 'health-none');
  }),

  Scenario('admin-signing-in', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await tapText(tester, 'Anyone');
    await revealIn(tester, find.textContaining('Saving now will open registration.'));
    await settle(tester);
    return phone;
  }),

  Scenario(
    'admin-time-zone',
    bothThemes,
    (tester, v) => openFromMore(tester, v, 'Admin', state: 'zone-picked'),
  ),

  Scenario('admin-time-zone-picker', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await tapText(tester, 'Time zone');
    return phone;
  }),

  Scenario('admin-accounts', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await scrollTo(tester, 'Alan');
    return phone;
  }),

  Scenario('admin-provider', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'oidc-on');
    await scrollTo(tester, 'Issuer URL');
    return phone;
  }),

  Scenario('admin-provider-off-confirm', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'oidc-on');
    await tapVisible(
      tester,
      find.widgetWithText(SwitchListTile, 'Offer sign-in through my provider'),
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    return phone;
  }),

  Scenario('admin-conflict', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'admin-stale');
    await tapVisible(
      tester,
      find.widgetWithText(SwitchListTile, 'Offer sign-in through my provider'),
    );
    final body = fixtureRequest(
      'household',
      state: 'admin-stale',
      path: '/api/admin/settings',
      then: 'admin-conflict',
    );
    await tester.enterText(
      find.widgetWithText(TextFormField, 'Client secret'),
      body['oidcClientSecret']! as String,
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    await scrollTo(tester, 'Sign-ups and sign-in');
    return phone;
  }),

  Scenario('admin-password-off', [light, dark, large], (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'oidc-proven');
    await tapVisible(
      tester,
      find.widgetWithText(SwitchListTile, 'Offer sign-in with an email address and a password'),
    );
    // At large text the command is what has to be seen: on one line, scrolling, with its bar.
    await scrollTo(
      tester,
      v.textScale > 1 ? 'deploy/restore-password-login.sh' : 'Email and password',
    );
    return phone;
  }),

  Scenario('admin-locked-refused', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin', state: 'proof-withdrawn');
    await tapVisible(
      tester,
      find.widgetWithText(SwitchListTile, 'Offer sign-in with an email address and a password'),
    );
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));
    await scrollTo(tester, 'Sign-ups and sign-in');
    return phone;
  }),

  Scenario('admin-offline-stale', bothThemes, (tester, v) async {
    final phone = await openFromMore(tester, v, 'Admin');
    await goStale(tester, phone);
    return phone;
  }),

  // ---- What's new: the server's release notes, and Home's notice that the app was updated
  Scenario('whats-new', bothThemes, (tester, v) => openFromMore(tester, v, "What's new")),

  Scenario('whats-new-home-notice', bothThemes, (tester, v) {
    final phone = TestPhone(
      server: FixtureServer.load('household', state: 'household'),
      releaseNoticeSeen: false,
    )..signedIn('owner');
    return pumpPhone(tester, v, phone);
  }),

  // ---- About: this app's version, and the server's for its administrator
  Scenario('about', bothThemes, (tester, v) => openFromMore(tester, v, 'About')),

  // ---- Who sees Admin
  Scenario('more-non-admin-owner', bothThemes, (tester, v) async {
    final phone = await signedInPhone(
      tester,
      v,
      file: 'household',
      state: 'grace-owner',
      who: 'member',
    );
    await tapText(tester, 'More');
    return phone;
  }),
];

/// Opens Admin's folded *Optional features*.
Future<void> openFeatures(WidgetTester tester) =>
    tapVisible(tester, find.text('Optional features (all off)', findRichText: true));

/// Preferences for the owner of the card story (`cards.generated.json`), which records the
/// reminders read that a phone with reminders on makes.

/// Admin, then Logs, with the logs routes answered by [shape].
Future<TestPhone> _openLogs(WidgetTester tester, Variant v, {LogsShape? shape}) async {
  final phone = await openFromMore(tester, v, 'Admin');
  (shape ?? LogsShape()).install(phone.server as FixtureServer);
  await tapText(tester, 'Open Logs');
  return phone;
}
