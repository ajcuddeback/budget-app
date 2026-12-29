import 'package:flutter/widgets.dart';
import 'package:intl/intl.dart' show NumberFormat;
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/debt/domain/plan_view.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/said.dart';
import 'package:nightjar/shared/year_month.dart';

/// The reader's formatters, for the debt screens' sentences: every amount through [formatMoney] in
/// its own currency, every month and count through intl.
Formats formatsOf(BuildContext context) {
  final locale = context.localeName;
  final numbers = NumberFormat.decimalPattern(locale);
  return Formats(
    money: (wire, currency) => context.money(Money.fromWire(wire, currency)),
    month: (wire) => monthText(wire, locale),
    rate: (wire) => formatRate(wire, locale),
    date: context.date,
    count: numbers.format,
    message: context.said,
  );
}
