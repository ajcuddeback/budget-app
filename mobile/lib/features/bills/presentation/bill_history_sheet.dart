import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/terms.dart';
import 'package:budget_owl/features/debt/presentation/debt_formats.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/terms_history_list.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// A bill's amount history, to read and nothing else (ADR-0056).
///
/// What a `VIEWER` gets in place of the edit sheet: the same rows, with no form and no Remove. A
/// server that keeps no history (a release behind, 404) is said plainly rather than shown as an
/// empty list. Nothing here writes, so it opens offline too, from the cached copy.
class BillHistorySheet extends ConsumerWidget {
  const BillHistorySheet({required this.bill, super.key});

  final Bill bill;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final snapshot = ref.watch(billTermsProvider(bill.id));
    final rows = snapshot.error?.status == 404 ? null : snapshot.data;
    return SheetFrame(
      title: l.terms_bill_heading,
      busy: false,
      children: [
        Text(bill.name, style: Theme.of(context).textTheme.titleMedium),
        if (rows != null) ...[
          CardNote(l.terms_bill_lede),
          TermsHistoryList(
            rows: billTermsHistory(rows, formatsOf(context)),
            label: l.terms_bill_heading,
            onRemove: (_) {},
          ),
          if (rows.length < 2) CardNote(l.terms_none_yet),
        ] else if (snapshot.loading)
          const Center(child: CircularProgressIndicator())
        else
          CardNote(l.terms_unavailable),
      ],
    );
  }
}
