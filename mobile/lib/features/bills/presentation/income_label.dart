import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:material_ui/material_ui.dart';

/// An income source as the household reads it. One-time sources may share a name (#129), so each
/// carries its date beside it ("Bonus · Mar 3, 2027"); a recurring source is just its name.
String incomeLabel(BuildContext context, IncomeSource source) {
  final date = source.schedule.anchorDate;
  if (source.schedule.kind != ScheduleKind.oneTime || date == null) return source.name;
  return '${source.name} · ${context.date(date)}';
}
