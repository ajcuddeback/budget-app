import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Put in envelope": count a transaction already recorded against one of its month's envelopes
/// (money-flow.md).
///
/// The person chooses; **nothing is pre-selected**, because a transaction never files itself
/// (envelopes.md). The entry takes the transaction's figure, and the account is not touched — the
/// money already left it. The month is the transaction's own.
class PutInEnvelopeSheet extends ConsumerStatefulWidget {
  const PutInEnvelopeSheet({required this.transaction, super.key});

  final Transaction transaction;

  @override
  ConsumerState<PutInEnvelopeSheet> createState() => _PutInEnvelopeSheetState();
}

class _PutInEnvelopeSheetState extends ConsumerState<PutInEnvelopeSheet> {
  final _form = GlobalKey<FormState>();
  String? _envelopeId;
  AppError? _error;
  bool _busy = false;

  String get _period => widget.transaction.date.iso.substring(0, 7);

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final envelopeId = _envelopeId;
    if (envelopeId == null) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(envelopesWriterProvider).putIn(envelopeId, widget.transaction.id);
      if (mounted) Navigator.of(context).pop(l.transactions_putInEnvelopeDone);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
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
    // The figure the entry will count: spending, so said without its minus sign.
    final figure = context.money(Money(t.amount.amount.abs(), t.amount.currency));
    return SheetFrame(
      title: l.transactions_putInEnvelope,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.transactions_putInEnvelopeLede(figure, t.payeeName ?? t.accountName)),
        fieldGap,
        SnapshotView<EnvelopePage>(
          snapshot: ref.watch(envelopesProvider(_period)),
          onRetry: () => ref.read(envelopesProvider(_period).notifier).refresh(),
          builder: (context, page, stale) {
            final open = [
              for (final envelope in page.envelopes)
                if (!envelope.archived) envelope,
            ];
            if (open.isEmpty) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [?stale, Sentence(l.transactions_putInEnvelopeNone)],
              );
            }
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ?stale,
                DropdownButtonFormField<String>(
                  initialValue: _envelopeId,
                  isExpanded: true,
                  hint: Text(l.transactions_chooseEnvelope),
                  decoration: InputDecoration(labelText: l.transactions_envelope),
                  items: [
                    for (final envelope in open)
                      DropdownMenuItem(value: envelope.id, child: Text(envelope.name)),
                  ],
                  onChanged: (chosen) => setState(() => _envelopeId = chosen),
                  validator: (chosen) => chosen == null ? l.validation_required : null,
                ),
                fieldGap,
                FilledButton(
                  onPressed: _busy || !online ? null : _save,
                  child: Text(_busy ? l.common_saving : l.transactions_putInEnvelope),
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
