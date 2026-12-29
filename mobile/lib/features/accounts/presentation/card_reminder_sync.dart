import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/http/api_client.dart' show ApiClient, debugLogFailure;
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/platform/reminders.dart';
import 'package:budget_owl/core/platform/shared_file.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/domain/card_reminder.dart';
import 'package:budget_owl/features/accounts/presentation/card_screen.dart';
import 'package:budget_owl/features/preferences/data/card_reminders_choice.dart';
import 'package:budget_owl/features/preferences/domain/notification_settings.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Keeps this phone's card reminders in step with the server (money-flow.md, "Card reminders").
///
/// Each sync reads `GET /api/card-reminders`, books one reminder per card per day for the unpaid
/// items whose time is still to come (naming the card only when this phone's "Name the card in
/// reminders" or the member's "Include names and amounts" is on), and cancels every booked one that
/// is no longer wanted: its item paid (on any device), the person signed out, a `VIEWER`, or
/// reminders turned off. It runs at sign-in, after every write ([dataRevisionProvider]), when the
/// app comes back to the front, and when either switch moves. A failed read keeps what is booked: the next sync decides again.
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
  // id. A tap waits in [reminderTapInboxProvider], as a share does in its inbox, until the app may
  // open a screen and has left start-up.
  final router = ref.read(routerProvider);
  void openTapped() {
    if (ref.read(reminderTapInboxProvider) == null) return;
    if (!canOpenFromOutside(ref.read(sessionProvider), locked: ref.read(appLockedProvider))) return;
    if (router.routerDelegate.currentConfiguration.uri.path == Routes.starting) return;
    final context = router.routerDelegate.navigatorKey.currentContext;
    if (context == null) return;
    final accountId = ref.read(reminderTapInboxProvider.notifier).consume();
    if (accountId != null) unawaited(openCard(context, accountId));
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
    if (_id.hasMatch(payload)) ref.read(reminderTapInboxProvider.notifier).offer(payload);
  }

  final lifecycle = AppLifecycleListener(onResume: () => unawaited(sync()));
  // After the frame: a route pushed while the router is still swapping pages is dropped with
  // the page it was pushed on.
  void openTappedAfterFrame() {
    if (ref.read(reminderTapInboxProvider) != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => openTapped());
    }
  }

  router.routerDelegate.addListener(openTappedAfterFrame);
  ref
    ..onDispose(lifecycle.dispose)
    ..onDispose(() => router.routerDelegate.removeListener(openTappedAfterFrame))
    ..listen(reminderTapInboxProvider, (_, _) => openTapped())
    ..listen(appLockedProvider, (_, _) => openTapped())
    ..listen(sessionProvider, (_, _) => unawaited(sync()))
    ..listen(cardRemindersChoiceProvider, (_, _) => unawaited(sync()))
    ..listen(cardReminderNamesProvider, (_, _) => unawaited(sync()))
    ..listen(dataRevisionProvider, (_, _) => unawaited(sync()));
  // Once this provider has built: a reminder that opened the app is handed over at once, and a
  // provider may not change another while it builds.
  unawaited(
    Future<void>.microtask(() async {
      if (ref.mounted) await platform.listen(onTap);
    }),
  );
  unawaited(sync());
});

/// The card a tapped reminder asked to open, waiting until the app may open it. Kept as the share
/// inbox keeps a share (shared_file.dart, `SharedFileInbox`), and for the same reason: a tap's
/// payload comes from outside, and any Android app can send it.
///
/// - **Held** only during start-up (a reminder that opened the app) or while signed in. A tap that
///   arrives once the session has settled anywhere else (signed out, no server) is dropped, so it
///   can never open a screen for whoever signs in next.
/// - **Cleared** when the signed-in session it waited in ends or changes, when the session settles
///   anywhere but signed in, and when the app locks.
/// - **Consumed once**, and memory only.
final class ReminderTapInbox extends Notifier<String?> {
  @override
  String? build() {
    ref.listen<SessionState>(sessionProvider, (previous, next) {
      final sameSignIn =
          previous is SessionSignedIn && next is SessionSignedIn && next.epoch == previous.epoch;
      if ((previous is SessionSignedIn && !sameSignIn) || !_mayHold(next)) state = null;
    });
    ref.listen<bool>(appLockedProvider, (_, locked) {
      if (locked) state = null;
    });
    return null;
  }

  /// A tap for [accountId] arrived: it replaces whatever waited, if a tap may wait now.
  void offer(String accountId) {
    if (_mayHold(ref.read(sessionProvider))) state = accountId;
  }

  /// The waiting card, forgotten as it is handed over.
  String? consume() {
    final waiting = state;
    state = null;
    return waiting;
  }

  static bool _mayHold(SessionState session) =>
      session is SessionStarting || session is SessionSignedIn;
}

final reminderTapInboxProvider = NotifierProvider<ReminderTapInbox, String?>(ReminderTapInbox.new);

final RegExp _id = RegExp(r'^[0-9A-Za-z-]{1,64}$');

Future<void> _syncOnce(Ref ref, ReminderPlatform platform) async {
  final session = ref.read(sessionProvider);
  final on = ref.read(cardRemindersChoiceProvider);
  final namedHere = ref.read(cardReminderNamesProvider);
  if (session is SessionStarting || on == null || namedHere == null) return;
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
  final summaries = summariesFor(due);
  // Card names only when this phone's "Name the card in reminders" is on (#199), or else when the
  // member lets their messages say names and amounts, asked of the server each time so turning it
  // off anywhere takes effect at the next sync: the lock screen shows this to anyone holding the
  // phone. Either one names the card; with this phone's on, the server is not asked. A failed read,
  // or no copy of the accounts, keeps the text generic.
  final household = session.membership?.householdId;
  final names = <String, String>{
    if (due.isNotEmpty && household != null && (namedHere || await _includeDetails(api)))
      for (final account
          in await AccountsResource().cachedCopy(ref, household) ?? const <Account>[])
        account.id: account.name,
  };
  if (!ref.mounted || ref.read(signedInProvider)?.epoch != session.epoch) return;

  final booked = await platform.booked();
  final wanted = {
    for (final reminder in due) reminder.id,
    for (final summary in summaries) summary.id,
  };
  for (final id in booked.difference(wanted)) {
    await platform.cancel(id);
  }
  // English is the only language the phone applies (mobile-app.md, Known gaps).
  final l = lookupAppLocalizations(const Locale('en'));
  // Every wanted one is booked again, which replaces it: a charge paid since lowers its count, and
  // the setting may have changed. No amount or payee, ever: the API does not send them.
  for (final reminder in due) {
    final text = reminderText(l, reminder, cardName: names[reminder.accountId]);
    await platform.book(
      id: reminder.id,
      at: reminder.at,
      title: text.title,
      body: text.body,
      channel: l.reminders_cardChannel,
      payload: reminder.accountId,
    );
  }
  for (final summary in summaries) {
    await platform.book(
      id: summary.id,
      at: summary.at,
      title: l.reminders_cardSummaryTitle,
      body: l.reminders_cardSummaryBody('${summary.cards}', '$reminderAfterDays'),
      channel: l.reminders_cardChannel,
      // Opens the app, no card: the tap check acts only on an id.
      payload: '',
      summary: true,
    );
  }
}

/// Whether the member's "Include names and amounts" is on; false if it cannot be read.
Future<bool> _includeDetails(ApiClient api) async {
  try {
    return NotificationSettings.fromJson(await api.getJson('/api/notification-settings'))
        .includeDetails;
  } on Object {
    return false;
  }
}
