import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';

/// An unpaid card item, as `GET /api/card-reminders` lists it: no amount, payee or note.
final class UnpaidCardItem {
  const UnpaidCardItem({required this.transactionId, required this.accountId, required this.date});

  factory UnpaidCardItem.fromJson(JsonMap json) => UnpaidCardItem(
    transactionId: json.string('transactionId'),
    accountId: json.string('accountId'),
    date: CalendarDate.parse(json.string('date')),
  );

  final String transactionId;
  final String accountId;
  final CalendarDate date;
}

/// A reminder to book: one per card per reminder day, however many of its items fall due that day,
/// and at most once (money-flow.md, "Card reminders").
final class CardReminder {
  const CardReminder({
    required this.id,
    required this.at,
    required this.accountId,
    required this.charges,
  });

  /// The notification's id, the same for the same card and day on every sync ([reminderId]).
  final int id;

  /// When it shows, in the phone's own time.
  final DateTime at;

  /// The card it opens.
  final String accountId;

  /// How many of the card's unpaid items it reminds of. A payment lowers it; the sync rebooks.
  final int charges;
}

/// The Android summary over every card's reminder due at one time, so they stack under one.
final class CardReminderSummary {
  const CardReminderSummary({required this.id, required this.at, required this.cards});

  final int id;
  final DateTime at;

  /// How many cards' reminders it sums up: always two or more.
  final int cards;
}

/// How long an item sits unpaid before its reminder, and the hour of that day it shows.
const int reminderAfterDays = 5;
const int reminderHour = 9;

/// The reminders [items] call for at [now]: one per card for each day, at 9 am, five days after its
/// items' date, in the phone's time zone. One whose time has passed is not booked, so an item is
/// reminded of once at most: the next sync no longer books it, whether or not it was shown.
List<CardReminder> remindersFor(List<UnpaidCardItem> items, DateTime now) {
  final grouped = <(String, DateTime), int>{};
  for (final item in items) {
    final at = _remindAt(item.date);
    if (!at.isAfter(now)) continue;
    grouped.update((item.accountId, at), (n) => n + 1, ifAbsent: () => 1);
  }
  return [
    for (final MapEntry(key: (accountId, at), value: charges) in grouped.entries)
      CardReminder(
        id: reminderId('card|$accountId|${_day(at)}'),
        at: at,
        accountId: accountId,
        charges: charges,
      ),
  ];
}

/// A summary for each time two or more cards are reminded of at once. One card alone needs none.
List<CardReminderSummary> summariesFor(List<CardReminder> reminders) {
  final cards = <DateTime, int>{};
  for (final reminder in reminders) {
    cards.update(reminder.at, (n) => n + 1, ifAbsent: () => 1);
  }
  return [
    for (final MapEntry(key: at, value: n) in cards.entries)
      if (n > 1) CardReminderSummary(id: reminderId('summary|${_day(at)}'), at: at, cards: n),
  ];
}

// DateTime normalises the day past a month's end (31 Jan + 5 is 5 Feb), and a local DateTime
// keeps 9 am across a clock change.
DateTime _remindAt(CalendarDate date) =>
    DateTime(date.year, date.month, date.day + reminderAfterDays, reminderHour);

String _day(DateTime at) =>
    '${at.year}-${at.month.toString().padLeft(2, '0')}-${at.day.toString().padLeft(2, '0')}';

/// A stable notification id for a key: FNV-1a over it, kept to 31 bits as Android requires.
int reminderId(String key) {
  var hash = 0x811c9dc5;
  for (final unit in key.codeUnits) {
    hash = ((hash ^ unit) * 0x01000193) & 0xffffffff;
  }
  return hash & 0x7fffffff;
}

/// What [reminder] says. With [cardName] (only when the member's "Include names and amounts" is on)
/// it names the card; without, it says only that a card has charges waiting, as the lock screen
/// shows it to anyone holding the phone. Never an amount or payee: the API does not send them.
({String title, String body}) reminderText(
  AppLocalizations l,
  CardReminder reminder, {
  String? cardName,
}) {
  const days = '$reminderAfterDays';
  final count = '${reminder.charges}';
  final one = reminder.charges == 1;
  if (cardName == null) {
    return (
      title: l.reminders_cardTitleHidden,
      body: one
          ? l.reminders_cardBodyHiddenOne(days)
          : l.reminders_cardBodyHiddenOther(count, days),
    );
  }
  return (
    title: l.reminders_cardTitleNamed(cardName),
    body: one ? l.reminders_cardBodyNamedOne(days) : l.reminders_cardBodyNamedOther(count, days),
  );
}
