import 'dart:async';
import 'dart:io';

import 'package:budget_owl/app.dart';
import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/http/http_adapter.dart';
import 'package:budget_owl/core/platform/reminders.dart';
import 'package:budget_owl/core/platform/sensitive_clipboard.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/storage/install_marker.dart';
import 'package:budget_owl/core/storage/secure_store.dart';
import 'package:budget_owl/core/storage/temp_files.dart';
import 'package:budget_owl/features/preferences/data/card_reminders_choice.dart';
import 'package:budget_owl/features/whats_new/data/whats_new_dismissed.dart';
import 'package:budget_owl/shared/widgets/place_tabs.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'fixture_server.dart';

/// The demo household's "now": 20 August 2026, midday UTC (DemoFixtureIT.DEMO_TODAY).
final DateTime demoNow = DateTime.utc(2026, 8, 20, 12);

/// Secure storage in memory, inspectable by a test: what the app left behind is the assertion.
final class MemorySecureStore implements SecureStore {
  final Map<String, String> values = {};

  /// Keys whose read throws while a value is stored, as a Keystore that cannot decrypt it does.
  /// Once the value is deleted, the read finds nothing and says so, as the Keystore does.
  final Set<String> unreadable = {};

  /// Keys whose read throws whether or not a value is stored: a store that can never say a key is
  /// gone, so a sign-out deliberately ends at "couldn't finish".
  final Set<String> alwaysUnreadable = {};

  /// Told of every write, before it lands: for tests of what happens in which order.
  void Function(String key)? onWrite;

  /// Keys whose delete throws.
  final Set<String> undeletable = {};

  /// Keys whose next deletes throw, this many times, then work: a store that recovers.
  final Map<String, int> failingDeletes = {};

  @override
  Future<void> delete(String key) async {
    if (undeletable.contains(key)) throw StateError('secure storage could not delete $key');
    final failures = failingDeletes[key] ?? 0;
    if (failures > 0) {
      failingDeletes[key] = failures - 1;
      throw StateError('secure storage could not delete $key, this time');
    }
    values.remove(key);
  }

  @override
  Future<String?> read(String key) async {
    if (alwaysUnreadable.contains(key)) {
      throw StateError('secure storage can never read $key');
    }
    if (unreadable.contains(key) && values.containsKey(key)) {
      throw StateError('secure storage could not read $key');
    }
    return values[key];
  }

  @override
  Future<void> write(String key, String value) async {
    onWrite?.call(key);
    values[key] = value;
  }
}

/// The phone's clipboard, as the native side sees it: what is on it, whether it was marked
/// sensitive, and a change count that any copy moves on — so "still our copy" is decided as the
/// device decides it, without anything reading the text.
final class MemoryClipboard implements ClipboardPlatform {
  String? text;
  bool sensitive = false;
  int clears = 0;
  int _changes = 0;

  /// While set, the app is not focused: Android defers the check (ClearOutcome.deferred).
  bool background = false;

  @override
  Future<Map<String, Object?>?> setSensitive(String text) async {
    this.text = text;
    sensitive = true;
    return {'changeCount': ++_changes};
  }

  @override
  Future<ClearOutcome> clearIfUnchanged(Map<String, Object?> receipt) async {
    if (background) return ClearOutcome.deferred;
    if (receipt['changeCount'] != _changes) return ClearOutcome.changed;
    clears++;
    text = null;
    sensitive = false;
    _changes++;
    return ClearOutcome.cleared;
  }

  /// The person copies something else, in this app or another.
  void copiedElsewhere(String other) {
    text = other;
    sensitive = false;
    _changes++;
  }
}

/// The phone's notifications, as the platform keeps them: what is booked, and whether the person
/// allows them. Allowed and unasked by default, as a fresh Android phone below 13 is.
final class MemoryReminders implements ReminderPlatform {
  final Map<int, ({DateTime at, String title, String body, String payload, bool summary})>
  bookedReminders = {};

  bool notificationsAllowed = true;

  /// What the person answers when asked.
  bool allowsWhenAsked = true;
  int asked = 0;

  /// The reminder the app was opened from, delivered as soon as the app listens.
  String? launchedFrom;

  /// While set, reading what is booked waits for it, then fails.
  Completer<void>? failBooked;
  void Function(String payload)? _onTap;

  @override
  Future<bool> allowed() async => notificationsAllowed;

  @override
  Future<bool> askToAllow() async {
    asked++;
    return notificationsAllowed = allowsWhenAsked;
  }

  @override
  Future<Set<int>> booked() async {
    final failing = failBooked;
    if (failing != null) {
      await failing.future;
      throw StateError('the phone could not read its reminders');
    }
    return bookedReminders.keys.toSet();
  }

  @override
  Future<void> book({
    required int id,
    required DateTime at,
    required String title,
    required String body,
    required String channel,
    required String payload,
    bool summary = false,
  }) async =>
      bookedReminders[id] = (at: at, title: title, body: body, payload: payload, summary: summary);

  @override
  Future<void> cancel(int id) async => bookedReminders.remove(id);

  @override
  Future<void> cancelAll() async {
    bookedReminders.clear();
  }

  @override
  Future<void> listen(void Function(String payload) onTap) async {
    _onTap = onTap;
    if (launchedFrom case final payload?) onTap(payload);
  }

  /// The person taps the reminder for [accountId].
  void tap(String accountId) => _onTap?.call(accountId);
}

/// The version a test phone's app reports: the real one, except in the golden tests, which set a
/// fixed one so a release bump redraws no screenshot (`test/goldens/golden_harness.dart`).
String testAppVersion = appVersion;

/// Everything a widget test controls about the phone around the app.
final class TestPhone {
  TestPhone({
    required this.server,
    MemorySecureStore? store,
    Directory? cacheDirectory,
    Directory? supportDirectory,
    Directory? temporaryDirectory,
    this.allowLocalCleartext = false,
    bool freshInstall = false,
    bool releaseNoticeSeen = true,
    bool cardReminders = true,
    bool cardReminderNames = false,
  }) : store = store ?? MemorySecureStore(),
       cacheDirectory = cacheDirectory ?? _scratch('budget-owl-cache'),
       supportDirectory = supportDirectory ?? _scratch('budget-owl-support'),
       temporaryDirectory = temporaryDirectory ?? _scratch('budget-owl-temp') {
    // Every phone has run the app before, unless a test says this launch is its first.
    if (!freshInstall) File(installMarker).writeAsStringSync('');
    // And has dismissed this release's "Updated to …" notice, unless a test is about it.
    if (releaseNoticeSeen) {
      File('${this.supportDirectory.path}/${WhatsNewDismissedNotifier.fileName}')
          .writeAsStringSync(version);
    }
    // Card reminders start on, as on a real phone, unless a test turns them off.
    if (!cardReminders) {
      File('${this.supportDirectory.path}/${CardRemindersChoiceNotifier.fileName}')
          .writeAsStringSync('off');
    }
    // And name no card, as on a real phone (#199), unless a test turns that on.
    if (cardReminderNames) {
      File('${this.supportDirectory.path}/${CardReminderNamesNotifier.fileName}')
          .writeAsStringSync('on');
    }
  }

  /// A folder of the system's temporary directory, deleted when the test ends: a full run makes
  /// thousands of phones, and left behind they fill the disk.
  static Directory _scratch(String prefix) {
    final dir = Directory.systemTemp.createTempSync(prefix);
    addTearDown(() {
      if (dir.existsSync()) dir.deleteSync(recursive: true);
    });
    return dir;
  }

  final HttpClientAdapter server;
  final MemorySecureStore store;
  final Directory cacheDirectory;

  /// Application Support, where the install marker lives.
  final Directory supportDirectory;

  /// The temporary directory: exports, and the plugins' copies (core/storage/temp_files.dart).
  final Directory temporaryDirectory;

  final MemoryClipboard clipboard = MemoryClipboard();

  /// The app version this phone reports, fixed when the phone is made ([testAppVersion]).
  final String version = testAppVersion;

  final MemoryReminders reminders = MemoryReminders();

  /// While set, asking for the temporary directory throws, as `getTemporaryDirectory` can.
  bool temporaryDirectoryFails = false;

  String get installMarker => '${supportDirectory.path}/${InstallMarker.fileName}';
  final bool allowLocalCleartext;
  DateTime now = demoNow;

  /// The platform the app believes it runs on: Android unless a test says otherwise.
  TargetPlatform platform = TargetPlatform.android;

  /// Already connected to the test server, as a returning member's phone is.
  void connected() => store.values['budget_owl.server'] = testServerOrigin;

  /// Already signed in as [who] (`owner`, `viewer`, `member`) with the fixture's token.
  void signedIn(String who) {
    connected();
    store.values['budget_owl.bearer_token'] = 'fixture-token-$who';
    store.values['budget_owl.token_origin'] = testServerOrigin;
  }

  List<Override> get overrides => [
    httpAdapterProvider.overrideWithValue(server),
    secureStoreProvider.overrideWithValue(store),
    cacheDirectoryProvider.overrideWith((ref) async => cacheDirectory),
    supportDirectoryProvider.overrideWith((ref) async => supportDirectory),
    temporaryDirectoryProvider.overrideWith((ref) async {
      if (temporaryDirectoryFails) {
        throw const FileSystemException('the platform gave no temporary directory');
      }
      return temporaryDirectory;
    }),
    clipboardPlatformProvider.overrideWithValue(clipboard),
    reminderPlatformProvider.overrideWithValue(reminders),
    pickerInboxProvider.overrideWith((ref) async => null),
    clockProvider.overrideWithValue(() => now),
    allowLocalCleartextProvider.overrideWithValue(allowLocalCleartext),
    targetPlatformProvider.overrideWithValue(platform),
    appVersionProvider.overrideWithValue(version),
  ];

  /// The cache file, which a wipe must remove.
  File get cacheFile => File('${cacheDirectory.path}/budget_owl_cache.db');
}

/// Pumps the whole app — router, theme, l10n, privacy cover — at a phone's size, against [phone].
Future<ProviderContainer> pumpApp(
  WidgetTester tester,
  TestPhone phone, {
  ThemeMode themeMode = ThemeMode.light,
  TextDirection? direction,
  double textScale = 1,
  Size size = const Size(390, 844),
  // A feature's own platform seams (a share sheet, a document picker) stood in for by its test.
  List<Override> overrides = const [],
}) async {
  // 1 for every golden in the repository. tools/promo.sh passes
  // --dart-define=GOLDEN_PIXEL_RATIO=3 to draw the same screens sharp enough for video.
  const pixelRatio = int.fromEnvironment('GOLDEN_PIXEL_RATIO', defaultValue: 1);
  tester.view
    ..physicalSize = size * pixelRatio.toDouble()
    ..devicePixelRatio = pixelRatio.toDouble();
  addTearDown(tester.view.reset);
  // flutter_test draws elevation as a solid black outline by default, which made every floating
  // button in the goldens look ringed in black. Real shadows, as the phone draws them.
  debugDisableShadows = false;
  addTearDown(() => debugDisableShadows = true);
  tester.platformDispatcher.textScaleFactorTestValue = textScale;
  addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
  final container = ProviderContainer(
    overrides: [
      ...phone.overrides,
      themeModeProvider.overrideWithValue(themeMode),
      textDirectionOverrideProvider.overrideWithValue(direction),
      ...overrides,
    ],
    retry: noRetry,
  );
  addTearDown(container.dispose);
  await tester.pumpWidget(
    UncontrolledProviderScope(container: container, child: const BudgetOwlApp()),
  );
  await settle(tester);
  // Start-up wipes whenever there is no token (R1), and the wipe's deletes are real I/O: wait for
  // the session to leave its starting state, not for a fixed time.
  await settleUntil(tester, () {
    final state = container.read(sessionProvider);
    return state is! SessionStarting || state.failure != null;
  }, what: 'start-up finished');
  return container;
}

/// Lets real I/O (the SQLCipher cache, file deletes) finish, then frames settle.
Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 6; i++) {
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 50));
  }
  await tester.pumpAndSettle();
}

/// Lets real I/O and frames run until [done] holds, for up to [timeout] of real time.
///
/// [settle] gives real I/O a fixed ~120 ms. A wipe's secure-storage and file deletes take longer
/// under load, so an assertion about what a wipe left must wait for the wipe, not for a time.
Future<void> settleUntil(
  WidgetTester tester,
  bool Function() done, {
  required String what,
  Duration timeout = const Duration(seconds: 10),
}) async {
  final end = DateTime.now().add(timeout);
  while (!done()) {
    if (DateTime.now().isAfter(end)) fail('never: $what');
    await tester.runAsync(() => Future<void>.delayed(const Duration(milliseconds: 20)));
    await tester.pump(const Duration(milliseconds: 20));
  }
  await tester.pumpAndSettle();
}

/// Until the session is a [T] — e.g. [SessionSignedOut] after connecting, which wipes first.
Future<void> untilSession<T extends SessionState>(WidgetTester tester) {
  final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
  return settleUntil(tester, () => container.read(sessionProvider) is T, what: 'the session is $T');
}

/// Until the session has ended — signed out or no server. The session moves there only **after**
/// its wipe has finished (`SessionController.signOut`), so what the wipe left can be asserted then.
Future<void> untilSignedOut(WidgetTester tester) {
  final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
  return settleUntil(tester, () {
    final state = container.read(sessionProvider);
    return state is SessionSignedOut || state is SessionNoServer;
  }, what: 'the session ended and its wipe finished');
}

/// On Accounts, opens the type tab labelled [label] (0.9.1) when it is there and not already open;
/// anywhere else it does nothing.
Future<void> showAccountsTab(WidgetTester tester, String label) async {
  final tab = find.descendant(of: find.byType(PlaceTabs), matching: find.text(label));
  if (tab.evaluate().isEmpty) return;
  // Centred, so a sticky header above the list never sits over the tab when it is tapped.
  await Scrollable.ensureVisible(tester.element(tab.first), alignment: 0.5);
  await tester.pumpAndSettle();
  await tester.tap(tab.first);
  await settle(tester);
}

/// Scrolls the front-most list until [finder] is built and on screen, then taps it.
Future<void> tapVisible(WidgetTester tester, Finder finder) async {
  await revealIn(tester, finder);
  await tester.tap(finder);
  await settle(tester);
}

/// Link accounts' one choice per bank account (0.8.0): opens the "Use it as" dropdown in [card],
/// or else the [index]th one (`-1` for the last), and picks [option].
Future<void> useAs(WidgetTester tester, String option, {Finder? card, int index = 0}) async {
  final labels = find.text('Use it as');
  final field = card != null
      ? find.descendant(of: card, matching: labels)
      : (index < 0 ? labels.last : labels.at(index));
  await tapVisible(tester, field);
  await tester.tap(find.text(option).last);
  await settle(tester);
}

/// Scrolls the front-most list until [finder] is built and on screen.
Future<void> revealIn(WidgetTester tester, Finder finder) async {
  if (finder.evaluate().isEmpty) {
    await tester.scrollUntilVisible(
      finder,
      200,
      scrollable: find.byType(Scrollable).last,
      maxScrolls: 30,
    );
  }
  await tester.ensureVisible(finder);
  await tester.pumpAndSettle();
}

/// Taps the bottom navigation's [label] tab. Signing in lands on Home; a test of another tab goes
/// there as a person would.
Future<void> openTab(WidgetTester tester, String label) async {
  await tester.tap(find.descendant(of: find.byType(NavigationBar), matching: find.text(label)));
  await settle(tester);
}

/// Closes the sheet on top, a bottom sheet or a full-screen one, as its close button or a swipe
/// down would. Not a tap at a fixed point: the shell's own controls can sit there.
Future<void> closeSheet(WidgetTester tester) async {
  final bottom = find.byType(BottomSheet);
  final top = bottom.evaluate().isNotEmpty ? bottom.last : find.byType(Scaffold).last;
  Navigator.of(tester.element(top)).pop();
  await settle(tester);
}

/// Opens Bills & income, Budget's second tab (0.9.0's places), as its own address: going through
/// This month first would read the envelopes, which a bills fixture does not record.
Future<void> openBillsTab(WidgetTester tester) async {
  ProviderScope.containerOf(tester.element(find.byType(MaterialApp)))
      .read(routerProvider)
      .go('/bills');
  await settle(tester);
}
