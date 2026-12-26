import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/l10n/message_lookup.g.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:intl/intl.dart';

/// The sentence a person is shown for [error], in their language.
///
/// The web's resolution order (frontend/src/app/core/i18n/error-text.ts): a code-and-reason key
/// (`error.transfer-pair-mismatch.same-sign`), a code-and-short key when the server said how much a
/// holding would be short by and the caller wrote it with its unit
/// (`error.metal-quantity-negative.short`, #90), then the code, then the
/// generic sentence. An unknown code — a newer server than this app — gets the generic sentence,
/// **never the raw code and never the server's `title` or `detail`**, which this app does not even
/// keep.
///
/// [values] are the caller's own words for a param it can say better than a bare number: the
/// shortfall with its unit ("2 g") from the screen that knows the holding. Without it the earlier
/// sentence is kept, never a bare number.
String errorText(
  AppLocalizations l,
  AppError error,
  String locale, {
  Map<String, String> values = const {},
}) {
  switch (error.kind) {
    case AppErrorKind.offline:
    case AppErrorKind.noAnswer:
      return l.error_network;
    case AppErrorKind.unexpected:
      return l.error_generic;
    case AppErrorKind.http:
      break;
  }
  final code = error.code;
  if (code == null) return l.error_generic;
  final numbers = NumberFormat.decimalPattern(locale);
  String number(String name) {
    final value = error.params[name];
    return value is int ? numbers.format(value) : '';
  }

  final args = <String, String>{
    'minimumLength': number('minimumLength'),
    'maximumBytes': number('maximumBytes'),
    'maximumMonths': number('maximumMonths'),
    'envelope': error.params['envelope'] is String ? error.params['envelope']! as String : '',
    'date': _dayText(error.params['date'], locale),
    'month': monthText(error.params['period'] as String?, locale),
    'minutes': durationText(l, error.retryAfterSeconds ?? 0, locale),
    // When a limit ends, in the reader's time: bank connections' `retryAt` (rule 15).
    'when': _whenText(error.params['retryAt'], locale),
    ...values,
  };
  final reason = error.reason;
  // The short sentence needs the caller's unit ("2 g"); without it, the earlier sentence (#90).
  final short =
      error.params['short'] is String &&
      error.params['short'] != '' &&
      (values['short']?.isNotEmpty ?? false);
  return (reason == null ? null : lookupMessage(l, 'error.$code.$reason', args)) ??
      (short ? lookupMessage(l, 'error.$code.short', args) : null) ??
      lookupMessage(l, 'error.$code', args) ??
      // Bank connections keep their codes' words under `bank.error.`, on both clients.
      lookupMessage(l, 'bank.error.$code', args) ??
      l.error_generic;
}

/// "45 seconds", "1 minute", "3 hours" — how long a rate limit asks a person to wait, rounded up so
/// trying again at the stated time never meets the limit a second time.
String durationText(AppLocalizations l, int seconds, String locale) {
  final numbers = NumberFormat.decimalPattern(locale);
  if (seconds < 60) return l.duration_seconds(numbers.format(seconds < 1 ? 1 : seconds));
  final minutes = (seconds + 59) ~/ 60;
  if (minutes == 1) return l.duration_minute;
  if (minutes < 60) return l.duration_minutes(numbers.format(minutes));
  final hours = (minutes + 59) ~/ 60;
  return hours == 1 ? l.duration_hour : l.duration_hours(numbers.format(hours));
}

/// An instant the server named (`retryAt`), as a local date and time; empty when it is not one.
String _whenText(Object? iso, String locale) {
  if (iso is! String) return '';
  final at = DateTime.tryParse(iso);
  return at == null ? '' : DateFormat.MMMd(locale).add_jm().format(at.toLocal());
}

/// A day the server named (`metal-quantity-negative`'s `date`), written for the reader's locale; empty
/// when it is not one.
String _dayText(Object? iso, String locale) {
  if (iso is! String) return '';
  try {
    return CalendarDate.parse(iso).medium(locale);
  } on FormatException {
    return '';
  }
}
