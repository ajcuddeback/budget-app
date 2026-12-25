import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Match to a bill" on a money-out row (#163): *Always match "TECO PEOPLES" to TECO*. Saving
/// adds that payee, exactly, to the bill's statement names and decides this row at once. It says
/// what happened in one line.
class MatchToBill extends ConsumerStatefulWidget {
  const MatchToBill({
    required this.transactionId,
    required this.payee,
    required this.date,
    this.enabled = true,
    super.key,
  });

  final String transactionId;
  final String payee;

  /// The row's: which month's bills to list.
  final CalendarDate date;
  final bool enabled;

  @override
  ConsumerState<MatchToBill> createState() => _MatchToBillState();
}

class _MatchToBillState extends ConsumerState<MatchToBill> {
  bool _open = false;
  bool _busy = false;
  String? _chosen;
  String? _error;
  String? _said;

  Future<void> _save(List<Bill> bills) async {
    final bill = bills.where((one) => one.id == _chosen).firstOrNull;
    if (bill == null) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final decided = await ref
          .read(statementNamesWriterProvider)
          .add(bill.id, widget.payee, widget.transactionId);
      if (mounted) {
        setState(
          () => _said = switch (decided) {
            'MARKED' => l.billMatch_row_marked(bill.name),
            'ASKED' => l.billMatch_row_asked,
            _ => l.billMatch_row_saved,
          },
        );
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    if (_said case final said?) return NoticeBanner(text: said, success: true);
    if (!_open) {
      return Align(
        alignment: AlignmentDirectional.centerStart,
        child: TextButton(
          onPressed: widget.enabled ? () => setState(() => _open = true) : null,
          child: Text(l.billMatch_row_action),
        ),
      );
    }
    final snapshot = ref.watch(
      billsProvider(BillsQuery(YearMonth.of(widget.date), includeInactive: false)),
    );
    final bills = [
      for (final bill in snapshot.data?.content ?? const <Bill>[])
        if (bill.active) bill,
    ];
    final chosen = _chosen ?? (bills.isEmpty ? null : bills.first.id);
    _chosen = chosen;
    final online = canWriteNow(ref);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (bills.isEmpty && snapshot.data != null)
          Text(l.billMatch_row_noBills)
        else
          DropdownButtonFormField<String>(
            initialValue: chosen,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.billMatch_row_label(widget.payee)),
            items: [
              for (final bill in bills) DropdownMenuItem(value: bill.id, child: Text(bill.name)),
            ],
            onChanged: _busy ? null : (id) => setState(() => _chosen = id),
          ),
        if (_error != null) NoticeBanner(text: _error!, icon: Icons.error_outline),
        Wrap(
          spacing: SpaceTokens.s2,
          children: [
            FilledButton(
              onPressed: _busy || !online || chosen == null ? null : () => _save(bills),
              child: Text(l.common_save),
            ),
            OutlinedButton(
              onPressed: _busy ? null : () => setState(() => _open = false),
              child: Text(l.common_cancel),
            ),
          ],
        ),
      ],
    );
  }
}
