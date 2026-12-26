import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bank/domain/bank_check.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

/// The web's `bank-check.ts`: the sentences a figure from the bank carries (#174). Every time is
/// the reader's own.

String _time(BuildContext context, DateTime at) =>
    DateFormat.jm(context.localeName).format(at.toLocal());

String _day(BuildContext context, DateTime at) => context.date(CalendarDate.of(at.toLocal()));

bool _today(DateTime at, DateTime now) =>
    CalendarDate.of(at.toLocal()) == CalendarDate.of(now.toLocal());

/// "Checked with your bank today at 3:12 PM", or on another day; null before the first check.
String? checkedText(BuildContext context, DateTime? at, DateTime now) {
  if (at == null) return null;
  final l = context.l10n;
  return _today(at, now)
      ? l.bank_check_today(_time(context, at))
      : l.bank_check_on(_day(context, at), _time(context, at));
}

/// The two facts, a line each: the day of the bank's own figure, and when Budget Owl last reached
/// the bank. The first is left out on the day of the check, so a figure checked and dated today
/// says one thing. A failing check says so in place of the second. A server a release behind sends
/// no check: only the first line.
List<String> bankLines(
  BuildContext context, {
  required CalendarDate? figureDay,
  required BankCheck? check,
  required DateTime now,
}) {
  final l = context.l10n;
  final at = check?.checkedAt;
  final sameDay = at != null && figureDay == CalendarDate.of(at.toLocal());
  return [
    if (figureDay != null && !sameDay) l.bank_check_figure(context.date(figureDay)),
    if (check != null && check.failing && at == null) l.bank_check_failingNever,
    if (check != null && check.failing && at != null) l.bank_check_failing(_day(context, at)),
    if (check != null && !check.failing) checkedText(context, at, now) ?? l.bank_check_never,
  ];
}

/// "Next check about 9:15 PM"; null when the schedule will not try it.
String? nextCheckText(BuildContext context, DateTime? at, DateTime now) {
  if (at == null) return null;
  final l = context.l10n;
  return _today(at, now)
      ? l.bank_next_today(_time(context, at))
      : l.bank_next_on(_day(context, at), _time(context, at));
}
