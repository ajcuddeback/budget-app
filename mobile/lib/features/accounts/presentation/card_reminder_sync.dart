import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/http/api_client.dart' show debugLogFailure;
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/platform/reminders.dart';
import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/domain/card_reminder.dart';
import 'package:budget_owl/features/accounts/presentation/card_screen.dart';
import 'package:budget_owl/features/preferences/data/card_reminders_choice.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Keeps this phone's card reminders in step with the server (money-flow.md, "Card reminders").
///
/// Each sync reads `GET /api/card-reminders`, books a reminder for each unpaid item whose time is
/// still to come, and cancels every booked one that is no longer wanted: its item paid (on any
/// device), the person signed out, a `VIEWER`, or reminders turned off. It runs at sign-in, after
/// every write ([dataRevisionProvider]), when the app comes back to the front, and when the switch
/// moves. A failed read keeps what is booked: the next sync decides again.
///
/// Permission is asked for the first time there is a reminder to book. Refusing it turns
/// reminders off on this phone, so the person is never asked twice unless they turn them back on.
///
/// Watched once by the app's root widget.
final cardReminderSyncProvider = Provider<void>((ref) {
  final platform = ref.watch(reminderPlatformProvider);
  var running = false;
  var again = false;

  // A tap's payload is untrusted: any app on Android can send the intent the plugin reads it from.
  // Only an id is acted on, and the card page resolves it through the household like any other
  // id. A tap waits, as a share does, until the app may open a screen and has left start-up.
  final router = ref.read(routerProvider);
  String? tapped;
  void openTapped() {
    final accountId = tapped;
    if (accountId == null) return;
    if (!canOpenFromOutside(ref.read(sessionProvider), locked: ref.read(appLockedProvider))) return;
    if (router.routerDelegate.currentConfiguration.uri.path == Routes.starting) return;
    final context = router.routerDelegate.navigatorKey.currentContext;
    if (context == null) return;
    tapped = null;
    unawaited(openCard(context, accountId));
  }

  Future<void> sync() async {
    if (running) {
      again = true;
      return;
    }
    running = true;
    try {
      do {
        again = false;
        // A failed pass must not drop the one queued behind it: that may be a sign-out's cancel.
        try {
          await _syncOnce(ref, platform);
        } on Object catch (error) {
          debugLogFailure('card reminders', error);
        }
      } while (again && ref.mounted);
    } finally {
      running = false;
    }
  }

  void onTap(String payload) {
    if (!_id.hasMatch(payload)) return;
    tapped = payload;
    openTapped();
  }

  final lifecycle = AppLifecycleListener(onResume: () => unawaited(sync()));
  // After the frame: a route pushed while the router is still swapping pages is dropped with
  // the page it was pushed on.
  void openTappedAfterFrame() {
    if (tapped != null) WidgetsBinding.instance.addPostFrameCallback((_) => openTapped());
  }

  router.routerDelegate.addListener(openTappedAfterFrame);
  ref
    ..onDispose(lifecycle.dispose)
    ..onDispose(() => router.routerDelegate.removeListener(openTappedAfterFrame))
    ..listen(appLockedProvider, (_, _) => openTapped())
    ..listen(sessionProvider, (_, _) => unawaited(sync()))
    ..listen(cardRemindersChoiceProvider, (_, _) => unawaited(sync()))
    ..listen(dataRevisionProvider, (_, _) => unawaited(sync()));
  unawaited(platform.listen(onTap));
  unawaited(sync());
});

final RegExp _id = RegExp(r'^[0-9A-Za-z-]{1,64}$');

Future<void> _syncOnce(Ref ref, ReminderPlatform platform) async {
  final session = ref.read(sessionProvider);
  final on = ref.read(cardRemindersChoiceProvider);
  if (session is SessionStarting || on == null) return;
  final api = ref.read(apiClientProvider);
  if (!on ||
      api == null ||
      session is! SessionSignedIn ||
      !(session.membership?.role.canWrite ?? false)) {
    await platform.cancelAll();
    return;
  }
  final body = await api.getJson('/api/card-reminders');
  if (!ref.mounted || ref.read(signedInProvider)?.epoch != session.epoch) return;

  final due = remindersFor([
    for (final item in body.objects('items')) UnpaidCardItem.fromJson(item),
  ], ref.read(clockProvider)());
  if (due.isNotEmpty && !await platform.ensureAllowed()) {
    await ref.read(cardRemindersChoiceProvider.notifier).choose(on: false);
    return;
  }
  final booked = await platform.booked();
  final wanted = {for (final reminder in due) reminder.id};
  for (final id in booked.difference(wanted)) {
    await platform.cancel(id);
  }
  // English is the only language the phone applies (mobile-app.md, Known gaps).
  final l = lookupAppLocalizations(const Locale('en'));
  for (final reminder in due) {
    if (booked.contains(reminder.id)) continue;
    await platform.book(
      id: reminder.id,
      at: reminder.at,
      // No amount, payee or card: the lock screen shows this to anyone holding the phone.
      title: l.reminders_cardTitle,
      body: l.reminders_cardBody('$reminderAfterDays'),
      channel: l.reminders_cardChannel,
      payload: reminder.accountId,
    );
  }
}
