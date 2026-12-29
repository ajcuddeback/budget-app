import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart' show AccountBank;
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:budget_owl/features/bank/domain/bank_check.dart';
import 'package:budget_owl/features/bank/domain/sync_summary.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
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

/// The two facts, a line each: the day of the bank's own figure, and when Nightjar Budget last
/// reached the bank. The first is left out on the day of the check, so a figure checked and dated
/// today says one thing. A failing check says so in place of the second. A server a release behind
/// sends no check: only the first line.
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

/// Why *Sync now* (Banks) or *Check now* (Accounts) is held for a connection, or null when it may
/// be asked. The server's own answer comes first, so nothing is sent to be refused; then the
/// connection's state, as the web's.
String? checkHeld(AppLocalizations l, BankConnection c, DateTime now, String locale) {
  final until = c.syncNowAllowedAt;
  switch (c.syncNowBlockedReason) {
    case 'connections-not-configured':
      return l.bank_syncBlocked_key;
    case 'bank-connections-off':
      return l.bank_syncBlocked_off;
    case 'connection-suspended':
      return l.bank_syncBlocked_suspended;
    case 'sync-in-progress':
      return l.bank_syncBlocked_inProgress;
    case 'rate-limited':
      if (until == null) return l.bank_syncBlocked_limited;
      // A cached copy whose time has passed holds nothing.
      if (until.isAfter(now)) {
        final when = DateFormat.MMMd(locale).add_jm().format(until.toLocal());
        return l.bank_syncBlocked_until(when);
      }
  }
  return switch (c.status) {
    BankState.suspended => l.bank_syncBlocked_suspended,
    BankState.keyUnavailable => l.bank_syncBlocked_key,
    BankState.needsReconnect => l.bank_syncBlocked_reconnect,
    _ =>
      c.links.isEmpty && c.investments.isEmpty && c.loans.isEmpty
          ? l.bank_syncBlocked_noLinks
          : null,
  };
}

/// The card's **Last checked**: "Today, 6:00 AM", another day with its time, or "Not yet".
String lastCheckedFact(BuildContext context, DateTime? at, DateTime now) {
  final l = context.l10n;
  if (at == null) return l.bank_fact_never;
  return _today(at, now)
      ? l.bank_fact_today(_time(context, at))
      : l.bank_fact_on(_day(context, at), _time(context, at));
}

/// The card's **Next check**: "Around 12:00 PM" when the server sends a time; the schedule in
/// words, "About every 6 hours", when it sends none; null when it says none is scheduled.
String? nextCheckFact(
  BuildContext context, {
  required bool sent,
  required DateTime? at,
  required DateTime now,
}) {
  final l = context.l10n;
  if (!sent) return l.bank_fact_every;
  if (at == null) return null;
  return _today(at, now)
      ? l.bank_fact_around(_time(context, at))
      : l.bank_fact_aroundOn(_day(context, at), _time(context, at));
}

/// The Transactions header's last sync line (0.9.1), the web's `syncSummary` said in words:
/// "Synced today at 4:01 AM · AMEX, SoFi", or which bank is behind.
String syncLineText(BuildContext context, SyncSummary summary, DateTime now) {
  final l = context.l10n;
  final banks = [for (final name in summary.banks) name ?? l.bank_status_yourBank].join(', ');
  final at = summary.at;
  return switch (summary.said) {
    SyncSaid.failing => l.transactions_sync_failing(banks, _day(context, at!)),
    SyncSaid.failingNever => l.transactions_sync_failingNever(banks),
    SyncSaid.quiet =>
      summary.banks.length == 1
          ? l.transactions_sync_quiet(banks, _day(context, at!))
          : l.transactions_sync_quietMany(banks, _day(context, at!)),
    SyncSaid.never => l.transactions_sync_never(banks),
    SyncSaid.synced =>
      _today(at!, now)
          ? l.transactions_sync_today(_time(context, at), banks)
          : l.transactions_sync_on(_day(context, at), _time(context, at), banks),
  };
}

/// "Synced from AMEX · checked today at 4:01 AM." on a synced row's detail sheet (0.9.1): the
/// bank by its own name, else "your bank", and the connection's last successful check.
String syncedFromText(BuildContext context, AccountBank? bank, DateTime now) {
  final l = context.l10n;
  final named = bank?.bankName?.trim();
  final name = named == null || named.isEmpty ? l.transactions_panel_yourBank : named;
  final at = bank?.lastSyncedAt;
  if (at == null) return l.transactions_panel_syncedFrom(name);
  return _today(at, now)
      ? l.transactions_panel_syncedToday(name, _time(context, at))
      : l.transactions_panel_syncedOn(name, _day(context, at), _time(context, at));
}
