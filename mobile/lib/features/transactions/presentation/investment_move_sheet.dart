import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/moves_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Moved to an investment" on money that left an account, or "Came from an investment" on money
/// that arrived (#161): the row is then neither spending nor income and needs no category. The
/// person chooses the investment; **nothing is pre-selected**. Only investments in the row's
/// currency are offered.
class InvestmentMoveSheet extends ConsumerStatefulWidget {
  const InvestmentMoveSheet({required this.transaction, super.key});

  final Transaction transaction;

  @override
  ConsumerState<InvestmentMoveSheet> createState() => _InvestmentMoveSheetState();
}

class _InvestmentMoveSheetState extends ConsumerState<InvestmentMoveSheet> {
  final _form = GlobalKey<FormState>();
  String? _assetId;
  AppError? _error;
  bool _busy = false;

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final assetId = _assetId;
    if (assetId == null) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(movesWriterProvider).file(widget.transaction.id, assetId);
      if (mounted) Navigator.of(context).pop(l.moves_filed);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final t = widget.transaction;
    final online = canWriteNow(ref);
    final title = t.outgoing ? l.moves_field_movedTo : l.moves_field_cameFrom;
    final figure = context.money(Money(t.amount.amount.abs(), t.amount.currency));
    return SheetFrame(
      title: title,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.moves_sheet_rowLede(figure, t.payeeName ?? t.accountName)),
        fieldGap,
        SnapshotView<AssetPage>(
          snapshot: ref.watch(assetsProvider),
          onRetry: () => ref.read(assetsProvider.notifier).refresh(),
          builder: (context, page, stale) {
            final choices = [
              for (final asset in page.content)
                if (asset.isInvestment && !asset.sold && asset.currency == t.amount.currency) asset,
            ];
            if (choices.isEmpty) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [?stale, Sentence(l.moves_sheet_none(t.amount.currency))],
              );
            }
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ?stale,
                DropdownButtonFormField<String>(
                  initialValue: _assetId,
                  isExpanded: true,
                  hint: Text(l.moves_sheet_chooseInvestment),
                  decoration: InputDecoration(labelText: l.moves_sheet_investment),
                  items: [
                    for (final asset in choices)
                      DropdownMenuItem(value: asset.id, child: Text(asset.name)),
                  ],
                  onChanged: (chosen) => setState(() => _assetId = chosen),
                  validator: (chosen) => chosen == null ? l.validation_required : null,
                ),
                fieldGap,
                FilledButton(
                  onPressed: _busy || !online ? null : _save,
                  child: Text(_busy ? l.common_saving : l.common_save),
                ),
                const OfflineNote(),
              ],
            );
          },
        ),
      ],
    );
  }
}
