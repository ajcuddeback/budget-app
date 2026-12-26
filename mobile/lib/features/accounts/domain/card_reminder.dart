import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';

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

/// A reminder to book: one per unpaid item, at most once (money-flow.md, "Card reminders").
final class CardReminder {
  const CardReminder({required this.id, required this.at, required this.accountId});

  /// The notification's id, the same for the same item on every sync ([reminderId]).
  final int id;

  /// When it shows, in the phone's own time.
  final DateTime at;

  /// The card it opens.
  final String accountId;
}

/// How long an item sits unpaid before its reminder, and the hour of that day it shows.
const int reminderAfterDays = 5;
const int reminderHour = 9;

/// The reminders [items] call for at [now]: each one at 9 am, five days after its item's date, in
/// the phone's time zone. One whose time has passed is not booked, so an item is reminded of once
/// at most: the next sync no longer books it, whether or not it was shown.
List<CardReminder> remindersFor(List<UnpaidCardItem> items, DateTime now) => [
  for (final item in items)
    if (_remindAt(item.date) case final at when at.isAfter(now))
      CardReminder(id: reminderId(item.transactionId), at: at, accountId: item.accountId),
];

// DateTime normalises the day past a month's end (31 Jan + 5 is 5 Feb), and a local DateTime
// keeps 9 am across a clock change.
DateTime _remindAt(CalendarDate date) =>
    DateTime(date.year, date.month, date.day + reminderAfterDays, reminderHour);

/// A stable notification id for an item: FNV-1a over its id, kept to 31 bits as Android requires.
int reminderId(String transactionId) {
  var hash = 0x811c9dc5;
  for (final unit in transactionId.codeUnits) {
    hash = ((hash ^ unit) * 0x01000193) & 0xffffffff;
  }
  return hash & 0x7fffffff;
}
