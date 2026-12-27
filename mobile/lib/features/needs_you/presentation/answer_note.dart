import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart' show cadenceKey;
import 'package:budget_owl/features/needs_you/domain/needs_you.dart';
import 'package:budget_owl/shared/widgets/inbox.dart' show InboxItem;
import 'package:material_ui/material_ui.dart';

/// What [note] says, in the reader's language.
String answerNoteText(BuildContext context, AnswerNote note) {
  final l = context.l10n;
  return switch (note) {
    BillMarkNote(:final bill) => l.needsYou_note_billMark(bill),
    BillChooseNote() => l.needsYou_note_billChoose,
    NotThisBillNote() => l.needsYou_note_notThisBill,
    CardExtraNote() => l.needsYou_note_cardExtra,
    ClaimNote(:final debt) => l.needsYou_note_claim(debt),
    HeldNote(:final debt) => l.needsYou_note_held(debt),
    CardPaymentNote(card: final card?) => l.needsYou_note_cardPaymentOne(card),
    CardPaymentNote() => l.needsYou_note_cardPaymentMany,
    SameOneNote() => l.needsYou_note_sameOne,
    PairNote() => l.needsYou_note_pair,
    OutsideNote() => l.needsYou_note_outside,
    KeptDebtNote(:final debt) => l.needsYou_note_keptDebt(debt),
    KeptPaidNote(:final amount, :final account) => l.needsYou_note_keptPaid(
      context.money(amount),
      account,
    ),
    KeptChooseNote() => l.needsYou_note_keptChoose,
    SuggestionNote(:final amount, :final cadence) => l.needsYou_note_suggestion(
      context.money(amount),
      context.message(cadenceKey(cadence)),
    ),
  };
}

/// The note under answers drawn outside [InboxItem] ("Same one?"), as [InboxItem] draws it: read
/// with the primary button, so not read again here.
class AnswerNoteText extends StatelessWidget {
  const AnswerNoteText(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: Text(
      text,
      style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink3),
    ),
  );
}
