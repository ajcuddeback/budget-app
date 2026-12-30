import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/platform/shared_file.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/domain/card_reminder.dart';
import 'package:nightjar/features/accounts/presentation/card_reminder_sync.dart';
import 'package:nightjar/features/household/presentation/section_card.dart';
import 'package:nightjar/features/preferences/data/card_reminders_choice.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Card reminders (money-flow.md, "Card reminders"; #23): what the phone books from
/// `cards.generated.json`, when it cancels, and when it asks for notifications.
///
/// In `card-interest` the Travel Card has one unpaid item from the last week: the interest logged
/// on 20 August, the demo's today. Its reminder is due at 9 am on 25 August.
void main() {
  group('which reminders unpaid items call for', () {
    UnpaidCardItem item(String date, {String id = 'txn-1', String card = 'acc-1'}) =>
        UnpaidCardItem(transactionId: id, accountId: card, date: CalendarDate.parse(date));

    test('one, at 9 am five days after its date, on the card it opens', () {
      final due = remindersFor([item('2026-08-20')], DateTime(2026, 8, 20, 12));

      expect(due, hasLength(1));
      expect(due.single.at, DateTime(2026, 8, 25, 9));
      expect(due.single.accountId, 'acc-1');
      expect(due.single.charges, 1);
      expect(due.single.id, reminderId('card|acc-1|2026-08-25'));
    });

    test('several charges on one card on one day are one reminder that counts them', () {
      final due = remindersFor([
        item('2026-08-20', id: 'a'),
        item('2026-08-20', id: 'b'),
        item('2026-08-20', id: 'c'),
      ], DateTime(2026, 8, 20, 12));

      expect(due, hasLength(1));
      expect(due.single.charges, 3);
      expect(summariesFor(due), isEmpty, reason: 'one card alone needs no summary');
    });

    test('two cards on one day are two reminders under one summary', () {
      final due = remindersFor([
        item('2026-08-20', id: 'a'),
        item('2026-08-20', id: 'b'),
        item('2026-08-20', id: 'c', card: 'acc-2'),
      ], DateTime(2026, 8, 20, 12));

      expect({for (final r in due) r.accountId: r.charges}, {'acc-1': 2, 'acc-2': 1});
      expect(due.map((r) => r.id).toSet(), hasLength(2));
      final summary = summariesFor(due).single;
      expect(summary.cards, 2);
      expect(summary.at, DateTime(2026, 8, 25, 9));
      expect(summary.id, isNot(anyOf(due.map((r) => r.id))));
    });

    test('a charge paid since lowers the count and keeps the id', () {
      final now = DateTime(2026, 8, 21);
      final before = remindersFor([item('2026-08-20', id: 'a'), item('2026-08-20', id: 'b')], now);
      final after = remindersFor([item('2026-08-20', id: 'b')], now);

      expect(after.single.id, before.single.id);
      expect(before.single.charges, 2);
      expect(after.single.charges, 1);
    });

    test('charges on either side of midnight are reminded of on their own days', () {
      final due = remindersFor([
        item('2026-08-20', id: 'a'),
        item('2026-08-21', id: 'b'),
      ], DateTime(2026, 8, 20, 12));

      expect(due.map((r) => r.at), [DateTime(2026, 8, 25, 9), DateTime(2026, 8, 26, 9)]);
      expect(due.map((r) => r.charges), [1, 1]);
      expect(due.first.id, isNot(due.last.id));
      expect(summariesFor(due), isEmpty, reason: 'they show on different days');
    });

    test('across a month end and onto a leap day', () {
      final now = DateTime(2026, 1, 2);
      expect(remindersFor([item('2026-01-29')], now).single.at, DateTime(2026, 2, 3, 9));
      expect(remindersFor([item('2026-12-30')], now).single.at, DateTime(2027, 1, 4, 9));
      expect(
        remindersFor([item('2028-02-24')], DateTime(2028, 2, 2)).single.at,
        DateTime(2028, 2, 29, 9),
      );
    });

    test('none once its time has come: a card and day is reminded of once at most', () {
      final items = [item('2026-08-20'), item('2026-08-20', id: 'txn-2')];

      expect(remindersFor(items, DateTime(2026, 8, 25, 8, 59)), hasLength(1));
      expect(remindersFor(items, DateTime(2026, 8, 25, 9)), isEmpty);
      expect(remindersFor(items, DateTime(2026, 9, 2)), isEmpty);
      expect(remindersFor(const [], DateTime(2026, 8, 20)), isEmpty);
    });

    test('a card and day keep their id on every sync, and no other pair shares it', () {
      final now = DateTime(2026, 8, 20);
      final id = remindersFor([item('2026-08-20', id: 'x')], now).single.id;

      expect(remindersFor([item('2026-08-20', id: 'y')], now).single.id, id);
      expect(remindersFor([item('2026-08-20', card: 'acc-2')], now).single.id, isNot(id));
      expect(remindersFor([item('2026-08-21')], now).single.id, isNot(id));
      expect(id, inInclusiveRange(0, 0x7fffffff));
      expect(reminderId('card|acc-1|2026-08-25'), reminderId('card|acc-1|2026-08-25'));
    });
  });

  group('what a reminder says', () {
    final l = lookupAppLocalizations(const Locale('en'));
    CardReminder of(int charges) =>
        CardReminder(id: 1, at: DateTime(2026, 8, 25, 9), accountId: 'acc-1', charges: charges);

    test('with names and amounts on, it names the card and counts its charges', () {
      expect(reminderText(l, of(3), cardName: 'Travel Card'), (
        title: 'Time to pay Travel Card',
        body: '3 charges unpaid for 5 days',
      ));
      expect(reminderText(l, of(1), cardName: 'Travel Card'), (
        title: 'Time to pay Travel Card',
        body: '1 charge unpaid for 5 days',
      ));
    });

    test('with them off, it names no card', () {
      expect(reminderText(l, of(3)), (
        title: 'Time to pay a card',
        body: '3 card charges unpaid for 5 days',
      ));
      expect(reminderText(l, of(1)), (
        title: 'Time to pay a card',
        body: '1 card charge unpaid for 5 days',
      ));
    });
  });

  // Held as a share is (shared_file_test.dart, "the holder"): a tap's payload comes from outside.
  group('a tapped reminder waiting to open', () {
    Future<ProviderContainer> phoneAt(TestPhone phone, {bool settled = true}) async {
      final c = ProviderContainer(overrides: phone.overrides);
      addTearDown(c.dispose);
      c
        ..listen(sessionProvider, (_, _) {})
        ..listen(reminderTapInboxProvider, (_, _) {});
      for (var i = 0; settled && i < 200 && c.read(sessionProvider) is SessionStarting; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }
      return c;
    }

    TestPhone owner() =>
        TestPhone(server: FixtureServer.load('cards', state: 'card-interest'))..signedIn('owner');

    test('is handed over once', () async {
      final c = await phoneAt(owner());
      expect(c.read(sessionProvider), isA<SessionSignedIn>());
      final inbox = c.read(reminderTapInboxProvider.notifier)..offer('acc-travel-card');

      expect(inbox.consume(), 'acc-travel-card');
      expect(inbox.consume(), isNull);
    });

    test('is cleared when the app locks', () async {
      final c = await phoneAt(owner());
      c.read(reminderTapInboxProvider.notifier).offer('acc-travel-card');

      c.read(appLockedProvider.notifier).lock();

      expect(c.read(reminderTapInboxProvider), isNull);
      c.read(appLockedProvider.notifier).unlock();
      expect(c.read(reminderTapInboxProvider), isNull);
    });

    test('is cleared on sign-out', () async {
      final phone = owner();
      final c = await phoneAt(phone);
      c.read(reminderTapInboxProvider.notifier).offer('acc-travel-card');
      // The card story records no logout: the sign-out ends locally whatever the server says.
      (phone.server as FixtureServer).offline = true;

      await c.read(sessionProvider.notifier).signOut();

      expect(c.read(sessionProvider), isA<SessionSignedOut>());
      expect(c.read(reminderTapInboxProvider), isNull);
    });

    test('is never held while signed out, so nobody signing in next is sent anywhere', () async {
      // Any Android app can send the intent a tap arrives on, signed in or not.
      final phone = TestPhone(server: FixtureServer.load('cards', state: 'card-interest'))
        ..connected();
      final c = await phoneAt(phone);
      expect(c.read(sessionProvider), isA<SessionSignedOut>());

      c.read(reminderTapInboxProvider.notifier).offer('acc-travel-card');

      expect(c.read(reminderTapInboxProvider), isNull);
    });

    test('survives start-up and the sign-in that follows it', () async {
      // A reminder that opened the app arrives before the session is known.
      final c = await phoneAt(owner(), settled: false);
      c.read(reminderTapInboxProvider.notifier).offer('acc-travel-card');
      for (var i = 0; i < 200 && c.read(sessionProvider) is! SessionSignedIn; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 5));
      }

      expect(c.read(sessionProvider), isA<SessionSignedIn>());
      expect(c.read(reminderTapInboxProvider), 'acc-travel-card');
    });
  });

  group('the phone', () {
    Future<(FixtureServer, TestPhone, ProviderContainer)> start(
      WidgetTester tester, {
      String state = 'card-interest',
      String who = 'owner',
      bool on = true,
      bool named = false,
      void Function(TestPhone phone)? setup,
    }) async {
      final server = FixtureServer.load('cards', state: state);
      final phone = TestPhone(server: server, cardReminders: on, cardReminderNames: named)
        ..signedIn(who);
      setup?.call(phone);
      final container = await pumpApp(tester, phone);
      await settle(tester);
      return (server, phone, container);
    }

    int reads(FixtureServer server) =>
        server.served.where((line) => line == 'GET /api/card-reminders').length;

    Future<void> resync(WidgetTester tester, ProviderContainer container) async {
      container.read(dataRevisionProvider.notifier).bump();
      await settle(tester);
    }

    testWidgets('books one reminder per card and day, saying nothing about it', (tester) async {
      final (server, phone, _) = await start(tester);

      expect(reads(server), greaterThanOrEqualTo(1));
      final booked = phone.reminders.bookedReminders.values.single;
      expect(booked.at, DateTime(2026, 8, 25, 9));
      expect(booked.payload, 'acc-travel-card');
      // "Include names and amounts" is off (the recording has no settings): no card named.
      expect(booked.title, 'Time to pay a card');
      expect(booked.body, '1 card charge unpaid for 5 days');
      expect(booked.summary, isFalse);
      // No asking: notifications were already allowed.
      expect(phone.reminders.asked, 0);
    });

    testWidgets('names the card only while Include names and amounts is on', (tester) async {
      final (server, phone, container) = await start(tester);
      var details = true;
      server.intercept = (method, uri, body) => uri.path == '/api/notification-settings'
          ? (status: 200, body: _settings(includeDetails: details))
          : null;
      // The name comes from the phone's own copy of the accounts, as the Accounts tab leaves it.
      final accounts = container.listen(accountsProvider, (_, _) {});
      await settle(tester);
      accounts.close();

      await resync(tester, container);
      final named = phone.reminders.bookedReminders.values.single;
      expect(named.title, 'Time to pay Travel Card');
      expect(named.body, '1 charge unpaid for 5 days');
      expect(named.payload, 'acc-travel-card');

      // Turned off anywhere, the next sync takes the name back off the lock screen.
      details = false;
      await resync(tester, container);
      final hidden = phone.reminders.bookedReminders.values.single;
      expect(hidden.title, 'Time to pay a card');
      expect(hidden.body, '1 card charge unpaid for 5 days');
    });

    // #199: this phone's own "Name the card in reminders", off by default.
    testWidgets("names the card with this phone's switch on, without asking the server", (
      tester,
    ) async {
      final (server, phone, container) = await start(tester, named: true);
      var details = false;
      server.intercept = (method, uri, body) => uri.path == '/api/notification-settings'
          ? (status: 200, body: _settings(includeDetails: details))
          : null;
      final accounts = container.listen(accountsProvider, (_, _) {});
      await settle(tester);
      accounts.close();

      await resync(tester, container);
      final named = phone.reminders.bookedReminders.values.single;
      expect(named.title, 'Time to pay Travel Card');
      expect(named.body, '1 charge unpaid for 5 days');
      // Never an amount: only the name and the count.
      expect('${named.title} ${named.body}', isNot(contains(RegExp(r'\d+\.\d'))));
      expect(
        server.served,
        isNot(contains('GET /api/notification-settings')),
        reason: "with this phone's switch on, the server's setting is not needed",
      );

      // Turned off here, with the server's setting off too: the next sync names no card.
      await tester.runAsync(
        () => container.read(cardReminderNamesProvider.notifier).choose(on: false),
      );
      await settle(tester);
      final hidden = phone.reminders.bookedReminders.values.single;
      expect(hidden.title, 'Time to pay a card');
      expect(hidden.body, '1 card charge unpaid for 5 days');
      final stored = File('${phone.supportDirectory.path}/${CardReminderNamesNotifier.fileName}');
      expect(await tester.runAsync(stored.readAsString), 'off');

      // Either switch names it: the server's on, this phone's off.
      details = true;
      await resync(tester, container);
      expect(phone.reminders.bookedReminders.values.single.title, 'Time to pay Travel Card');
    });

    testWidgets('stacks two cards under one summary, and drops it once one card is paid', (
      tester,
    ) async {
      final (server, phone, container) = await start(tester);
      var items = [
        {'transactionId': 't-1', 'accountId': 'acc-travel-card', 'date': '2026-08-20'},
        {'transactionId': 't-2', 'accountId': 'acc-travel-card', 'date': '2026-08-20'},
        {'transactionId': 't-3', 'accountId': 'acc-other-card', 'date': '2026-08-20'},
      ];
      server.intercept = (method, uri, body) =>
          uri.path == '/api/card-reminders' ? (status: 200, body: {'items': items}) : null;

      await resync(tester, container);
      final booked = phone.reminders.bookedReminders.values;
      expect(booked, hasLength(3));
      final summary = booked.singleWhere((r) => r.summary);
      expect(summary.title, 'Time to pay your cards');
      expect(summary.body, '2 cards have charges unpaid for 5 days');
      expect(summary.payload, isEmpty, reason: 'a summary opens no card');
      final travel = booked.singleWhere((r) => r.payload == 'acc-travel-card');
      expect(travel.body, '2 card charges unpaid for 5 days');

      // The other card's charge and one travel charge are paid: one reminder, no summary.
      items = [items.first];
      await resync(tester, container);
      final left = phone.reminders.bookedReminders.values.single;
      expect(left.payload, 'acc-travel-card');
      expect(left.body, '1 card charge unpaid for 5 days');
      expect(left.summary, isFalse);
    });

    testWidgets('books nothing twice, and keeps what it booked when the server cannot be read', (
      tester,
    ) async {
      final (server, phone, container) = await start(tester);
      final first = Map.of(phone.reminders.bookedReminders);

      await resync(tester, container);
      expect(phone.reminders.bookedReminders, first);

      server.offline = true;
      await resync(tester, container);
      expect(phone.reminders.bookedReminders, first);
    });

    testWidgets('cancels a reminder once its item is paid, on this phone or another', (
      tester,
    ) async {
      final (server, phone, container) = await start(tester);
      expect(phone.reminders.bookedReminders, hasLength(1));

      // The server now lists no recent unpaid item, as after a payment from the web.
      server.state = 'card-paid';
      await resync(tester, container);

      expect(phone.reminders.bookedReminders, isEmpty);
    });

    testWidgets('books none for an item whose reminder time has passed', (tester) async {
      final (_, phone, _) = await start(
        tester,
        setup: (phone) => phone.now = DateTime(2026, 8, 25, 10),
      );

      expect(phone.reminders.bookedReminders, isEmpty);
      expect(phone.reminders.asked, 0);
    });

    testWidgets('a VIEWER is never reminded and never asked: there is nothing for them to pay', (
      tester,
    ) async {
      final (server, phone, _) = await start(tester, state: 'card-viewer', who: 'viewer');

      expect(reads(server), 0);
      expect(phone.reminders.bookedReminders, isEmpty);
      expect(phone.reminders.asked, 0);
    });

    testWidgets('turned off, the phone asks nothing of the server and cancels what it booked', (
      tester,
    ) async {
      final (server, phone, container) = await start(tester);
      expect(phone.reminders.bookedReminders, hasLength(1));

      await tester.runAsync(
        () => container.read(cardRemindersChoiceProvider.notifier).choose(on: false),
      );
      await settle(tester);
      final before = reads(server);
      await resync(tester, container);

      expect(phone.reminders.bookedReminders, isEmpty);
      expect(reads(server), before);
      final stored = File('${phone.supportDirectory.path}/${CardRemindersChoiceNotifier.fileName}');
      expect(await tester.runAsync(stored.readAsString), 'off');
    });

    testWidgets('asks for notifications when the first reminder is booked, and only then', (
      tester,
    ) async {
      final (_, phone, container) = await start(
        tester,
        setup: (phone) => phone.reminders.notificationsAllowed = false,
      );

      expect(phone.reminders.asked, 1);
      expect(phone.reminders.bookedReminders, hasLength(1));
      await resync(tester, container);
      expect(phone.reminders.asked, 1);
    });

    testWidgets('a refusal turns reminders off on this phone, so it is not asked again', (
      tester,
    ) async {
      final (_, phone, container) = await start(
        tester,
        setup: (phone) => phone.reminders
          ..notificationsAllowed = false
          ..allowsWhenAsked = false,
      );

      expect(phone.reminders.asked, 1);
      expect(phone.reminders.bookedReminders, isEmpty);
      expect(container.read(cardRemindersChoiceProvider), isFalse);
      await resync(tester, container);
      expect(phone.reminders.asked, 1);
    });

    testWidgets('signing out cancels every reminder', (tester) async {
      final (server, phone, _) = await start(tester);
      expect(phone.reminders.bookedReminders, hasLength(1));

      // Offline, so the sign-out is local only: it ends the session whether or not the server
      // hears of it, and the fixtures record no logout for the card story.
      server.offline = true;
      await tapVisible(tester, find.text('More').last);
      await tapVisible(tester, find.text('Sign out').last);
      await tapVisible(tester, find.text('Sign out').last);
      await untilSignedOut(tester);
      await settle(tester);

      expect(phone.reminders.bookedReminders, isEmpty);
    });

    testWidgets('a pass that fails while signing out does not stop the cancel queued behind it', (
      tester,
    ) async {
      final (server, phone, container) = await start(tester);
      expect(phone.reminders.bookedReminders, hasLength(1));

      final failing = phone.reminders.failBooked = Completer<void>();
      await resync(tester, container);
      server.offline = true;
      await tapVisible(tester, find.text('More').last);
      await tapVisible(tester, find.text('Sign out').last);
      await tapVisible(tester, find.text('Sign out').last);
      await untilSignedOut(tester);
      phone.reminders.failBooked = null;
      failing.complete();
      await settle(tester);

      expect(phone.reminders.bookedReminders, isEmpty);
    });

    testWidgets('tapping a reminder opens its card', (tester) async {
      final (_, phone, _) = await start(tester);

      phone.reminders.tap('acc-travel-card');
      await settle(tester);

      expect(find.text('Pay from…'), findsOneWidget);
    });

    testWidgets('a reminder that opened the app opens its card once signed in', (tester) async {
      await start(tester, setup: (phone) => phone.reminders.launchedFrom = 'acc-travel-card');

      expect(find.text('Pay from…'), findsOneWidget);
    });

    testWidgets('a tap behind the lock opens its card only once unlocked', (tester) async {
      final (_, phone, container) = await start(tester);
      container.read(appLockedProvider.notifier).lock();

      phone.reminders.tap('acc-travel-card');
      await settle(tester);
      expect(find.text('Pay from…'), findsNothing);

      container.read(appLockedProvider.notifier).unlock();
      await settle(tester);
      expect(find.text('Pay from…'), findsOneWidget);
    });

    testWidgets('a tap whose payload is not an account id opens nothing', (tester) async {
      final (server, phone, _) = await start(tester);
      final served = server.served.length;

      phone.reminders.tap('../../api/admin');
      await settle(tester);

      expect(find.text('Pay from…'), findsNothing);
      expect(server.served, hasLength(served));
    });

    group('in Preferences', () {
      Future<void> openPreferences(WidgetTester tester) async {
        await tapVisible(tester, find.text('More').last);
        await tapVisible(tester, find.text('Preferences').last);
      }

      // Redesign (A): the switch sits at the end of the Card reminders row.
      Finder reminderSwitch() => find.descendant(
        of: find.ancestor(of: find.text('Card reminders'), matching: find.byType(SettingsRow)),
        matching: find.byType(Switch),
      );

      testWidgets('turning reminders on asks for notifications and books at once', (tester) async {
        final (_, phone, _) = await start(
          tester,
          on: false,
          setup: (phone) => phone.reminders.notificationsAllowed = false,
        );
        expect(phone.reminders.bookedReminders, isEmpty);
        await openPreferences(tester);
        expect(tester.widget<Switch>(reminderSwitch()).value, isFalse);

        await tapVisible(tester, reminderSwitch());

        expect(phone.reminders.asked, 1);
        expect(tester.widget<Switch>(reminderSwitch()).value, isTrue);
        expect(phone.reminders.bookedReminders, hasLength(1));
      });

      testWidgets('if the phone says no, the switch stays off and says where to allow them', (
        tester,
      ) async {
        final (_, phone, _) = await start(
          tester,
          on: false,
          setup: (phone) => phone.reminders
            ..notificationsAllowed = false
            ..allowsWhenAsked = false,
        );
        await openPreferences(tester);

        await tapVisible(tester, reminderSwitch());

        expect(tester.widget<Switch>(reminderSwitch()).value, isFalse);
        expect(
          find.text(
            "Notifications are off for Nightjar Budget. Turn them on in your phone's settings.",
          ),
          findsOneWidget,
        );
        expect(phone.reminders.bookedReminders, isEmpty);
      });

      Finder namesSwitch() => find.descendant(
        of: find.ancestor(
          of: find.text('Name the card in reminders'),
          matching: find.byType(SettingsRow),
        ),
        matching: find.byType(Switch),
      );

      testWidgets('naming the card is off at first, says it is this phone only, and names it', (
        tester,
      ) async {
        final (_, phone, container) = await start(tester);
        final accounts = container.listen(accountsProvider, (_, _) {});
        await settle(tester);
        accounts.close();
        await openPreferences(tester);
        await revealIn(tester, find.text('Name the card in reminders'));

        expect(tester.widget<Switch>(namesSwitch()).value, isFalse);
        expect(
          find.text("Shows the card's name on your lock screen, never amounts. This phone only."),
          findsOneWidget,
        );
        expect(phone.reminders.bookedReminders.values.single.title, 'Time to pay a card');

        await tapVisible(tester, namesSwitch());

        expect(tester.widget<Switch>(namesSwitch()).value, isTrue);
        expect(phone.reminders.bookedReminders.values.single.title, 'Time to pay Travel Card');
      });

      testWidgets('naming the card is offered only while reminders are on', (tester) async {
        await start(tester, on: false);
        await openPreferences(tester);
        await revealIn(tester, find.text('Card reminders'));

        expect(find.text('Name the card in reminders'), findsNothing);
      });

      testWidgets('a VIEWER is not offered the switch', (tester) async {
        await start(tester, state: 'card-viewer', who: 'viewer');
        await openPreferences(tester);

        expect(find.text('Card reminders'), findsNothing);
        expect(find.text('Name the card in reminders'), findsNothing);
      });
    });
  });
}

/// `GET /api/notification-settings`, as the server answers a member who has set nothing else.
Map<String, Object?> _settings({required bool includeDetails}) => {
  'available': true,
  'instanceEnabled': true,
  'keyConfigured': true,
  'lanHosts': <String>[],
  'destination': null,
  'billsDue': false,
  'debtPaymentsDue': false,
  'bankSync': false,
  'systemHealth': false,
  'systemHealthOffered': false,
  'leadDays': 1,
  'includeDetails': includeDetails,
  'lastSuccessAt': null,
  'lastFailureAt': null,
  'lastFailure': null,
  'lastFailureStatus': null,
  'retryAfter': null,
  'version': 0,
};
