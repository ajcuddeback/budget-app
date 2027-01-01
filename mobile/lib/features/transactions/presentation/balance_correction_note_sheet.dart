import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// The only edit a balance correction allows (#133): its note. The amount, date, payee, category
/// and status are the server's to refuse (`409 balance-correction-fixed`), so they are not offered.
class BalanceCorrectionNoteSheet extends ConsumerStatefulWidget {
  const BalanceCorrectionNoteSheet({required this.transaction, super.key});

  final Transaction transaction;

  @override
  ConsumerState<BalanceCorrectionNoteSheet> createState() => _NoteSheetState();
}

class _NoteSheetState extends ConsumerState<BalanceCorrectionNoteSheet> {
  late final TextEditingController _note = TextEditingController(
    text: widget.transaction.note ?? '',
  );
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _note.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(transactionsWriterProvider).setNote(widget.transaction, _note.text);
      if (mounted) Navigator.of(context).pop(l.transactions_updated);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.transactions_balanceCorrection,
      busy: _busy,
      error: _error,
      children: [
        Sentence(l.transactions_balanceCorrectionHint),
        fieldGap,
        TextFormField(
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          maxLines: null,
          decoration: InputDecoration(labelText: l.transactions_note),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
