import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/features/admin/presentation/admin_screen.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Signs [who] in against `household.generated.json` in [state], then opens More → [entry].
Future<(FixtureServer, TestPhone)> openFromMore(
  WidgetTester tester,
  String entry, {
  String state = 'household',
  String who = 'owner',
  List<Override> overrides = const [],
}) async {
  final server = FixtureServer.load('household', state: state);
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpApp(tester, phone, overrides: overrides);
  await tapVisible(tester, find.text('More').last);
  await tapVisible(tester, find.text(entry).last);
  return (server, phone);
}

ProviderContainer containerOf(WidgetTester tester) =>
    ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));

/// Everything sent that was not a read.
List<String> writes(FixtureServer server) =>
    server.served.where((s) => !s.startsWith('GET')).toList();

/// Opens a dropdown and chooses [item], scrolling its menu, which builds its rows lazily and opens
/// at the current choice — so [up] when the item sorts before it.
Future<void> pickFromMenu(
  WidgetTester tester, {
  required Finder open,
  required String item,
  bool up = true,
}) async {
  // Built is not enough: on a long page the field can sit under the top or bottom bar, and the tap
  // then lands on the bar and never opens the menu. Centred, it is clear of both.
  await revealIn(tester, open);
  await Scrollable.ensureVisible(tester.element(open), alignment: 0.5);
  await tester.pumpAndSettle();
  await tester.tap(open);
  await settle(tester);
  final choice = find.text(item);
  for (var i = 0; i < 60 && choice.evaluate().isEmpty; i++) {
    await tester.drag(find.byType(Scrollable).last, Offset(0, up ? 300 : -300));
    await tester.pumpAndSettle();
  }
  // A row can be built in the menu's cache extent and still be out of sight; a tap there lands
  // outside the menu and closes it without choosing anything.
  await tester.ensureVisible(choice.last);
  await tester.pumpAndSettle();
  await tester.tap(choice.last);
  await settle(tester);
}

/// What a write refused with, or null if it was not refused. Bounded, so a write that should have
/// been refused and instead hangs fails the test rather than the run.
Future<AppError?> refusal(Future<Object?> Function() write) async {
  try {
    await write().timeout(const Duration(seconds: 10));
    return null;
  } on AppError catch (error) {
    return error;
  }
}

/// The sentence a person is shown for [error], in English.
String english(AppError error) => errorText(AppLocalizationsEn(), error, 'en_US');

/// The switch of Admin's Optional features row [name] (Redesign (A)): it carries the row's name.
Finder featureSwitch(String name) => find.descendant(
  of: find.byWidgetPredicate((w) => w is Semantics && w.properties.label == name),
  matching: find.byType(Switch),
);

/// Preferences → Reminders and calendars → Calendar feed (Redesign (A): its own page).
Future<void> openCalendarFeed(WidgetTester tester) =>
    tapVisible(tester, find.byTooltip('Calendar feed'));

/// Preferences → Reminders and calendars → Notifications.
Future<void> openNotifications(WidgetTester tester) =>
    tapVisible(tester, find.byTooltip('Notifications'));

/// Admin's *Optional features* start folded (admin-console.md, *Redesign (A)*): opens them, and
/// leaves them open if they already are.
Future<void> openOptionalFeatures(WidgetTester tester) async {
  final heading = find.byType(FeaturesHeading);
  await revealIn(tester, heading);
  if (!tester.widget<FeaturesHeading>(heading).open) {
    await tester.tap(heading);
    await settle(tester);
  }
}
