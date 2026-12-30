import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/bank/data/bank_pairs_repository.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/pair_choices.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

Future<String?> showPairSheet(
  BuildContext context, {
  required Transaction row,
  required List<Transaction> ledger,
}) => Navigator.of(context, rootNavigator: true).push<String>(
  MaterialPageRoute(
    fullscreenDialog: true,
    builder: (_) => PairSheet(row: row, ledger: ledger),
  ),
);

/// "This is a transfer…": choose the other half from the ledger (transfers.md, rule 12).
///
/// **Nothing is preselected.** The candidates are the rows the pair would take: another account,
/// the other way round, not already a leg, not a balance correction ([pairChoices]). A synced row
/// lists its likely other half first, tagged *Same amount* (ADR-0082's 2026-12-30 amendment; the
/// server's suggestions and the ledger's own rows); a typed or imported row's list stays in ledger
/// order (rule 12). The sheet says — before the button — that both rows lose their category and
/// payee and stop counting as income or spending. Both versions are sent, so an edit elsewhere is
/// a `409` rather than a silent overwrite.
class PairSheet extends ConsumerStatefulWidget {
  const PairSheet({required this.row, required this.ledger, super.key});

  final Transaction row;
  final List<Transaction> ledger;

  @override
  ConsumerState<PairSheet> createState() => _PairSheetState();
}

class _PairSheetState extends ConsumerState<PairSheet> {
  Transaction? _chosen;
  String? _error;
  bool _busy = false;

  List<PairChoice> _choices(List<Transaction> suggestions) =>
      pairChoices(widget.row, widget.ledger, suggestions: suggestions);

  Future<void> _pair() async {
    final other = _chosen;
    if (other == null) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(transactionsWriterProvider).pair(widget.row, other);
      if (mounted) Navigator.of(context).pop(l.pairing_paired);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final row = widget.row;
    final suggestions = row.synced
        ? ref.watch(pairSuggestionsProvider(row.id)).value ?? const <Transaction>[]
        : const <Transaction>[];
    final choices = _choices(suggestions);
    final candidates = [for (final choice in choices) choice.row];
    final error = _error;
    String describe(Transaction t) =>
        l.pairing_candidate(context.date(t.date), t.accountName, context.money(t.amount));

    return Scaffold(
      appBar: AppBar(
        title: Text(l.pairing_title, maxLines: 2),
        leading: IconButton(
          icon: const Icon(Icons.close),
          tooltip: l.common_cancel,
          onPressed: _busy ? null : () => Navigator.of(context).pop(),
        ),
      ),
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          children: [
            Text(l.pairing_intro, style: text.bodyMedium),
            const SizedBox(height: SpaceTokens.s3),
            Text(l.pairing_thisRow, style: text.labelLarge),
            Text(describe(row), style: text.bodyMedium),
            const SizedBox(height: SpaceTokens.s3),
            Text(l.pairing_candidatesLabel, style: text.labelLarge),
            if (candidates.isEmpty) Text(l.pairing_none, style: text.bodyMedium),
            RadioGroup<String>(
              groupValue: _chosen?.id,
              onChanged: (id) =>
                  setState(() => _chosen = candidates.where((t) => t.id == id).firstOrNull),
              child: Column(
                children: [
                  for (final choice in choices)
                    RadioListTile<String>(
                      key: ValueKey('pair-choice-${choice.row.id}'),
                      value: choice.row.id,
                      title: Text(describe(choice.row)),
                      subtitle: choice.row.payeeName == null && !choice.sameAmount
                          ? null
                          : Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              spacing: SpaceTokens.s1,
                              children: [
                                if (choice.row.payeeName case final String payee) Text(payee),
                                if (choice.sameAmount)
                                  StatusChip(tone: ChipTone.accent, label: l.pairing_sameAmount),
                              ],
                            ),
                    ),
                ],
              ),
            ),
            const SizedBox(height: SpaceTokens.s3),
            NoticeBanner(text: l.pairing_loss),
            if (error != null) ...[
              const SizedBox(height: SpaceTokens.s3),
              NoticeBanner(text: error),
            ],
            const SizedBox(height: SpaceTokens.s4),
            FilledButton(
              onPressed: _busy || !online || _chosen == null ? null : _pair,
              child: Text(l.pairing_confirm),
            ),
            if (_chosen == null)
              Padding(
                padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                child: Text(l.pairing_chooseFirst, style: text.bodySmall),
              ),
            const OfflineNote(),
          ],
        ),
      ),
    );
  }
}
