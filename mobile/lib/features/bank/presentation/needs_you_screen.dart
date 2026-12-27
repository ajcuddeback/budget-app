import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/data/needs_you_count.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/presentation/bill_marks_section.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// *Needs you*: every question Budget Owl could not settle, and what it matched on its own with
/// Undo — the web's `/needs-you`. The app bar's inbox opens it. The same sections the bank screen
/// has carried since 0.8.0; phase 2 of the redesign rebuilds the page around them.
class NeedsYouScreen extends ConsumerWidget {
  const NeedsYouScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final empty = ref.watch(needsYouCountProvider) == 0;
    return Screen(
      title: l.bank_questions_title,
      onRefresh: () => Future.wait([
        ref.read(bankStatusProvider.notifier).refresh(),
        ref.read(bankQuestionsProvider.notifier).refresh(),
        ref.read(bankPairsProvider.notifier).refresh(),
        ref.read(billMatchesProvider.notifier).refresh(),
      ]),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.bank_questions_lede),
          if (empty) Gutter(child: Text(l.bank_questions_empty)),
          const BankPairInboxSection(review: true),
          const BillMarksSection(),
          const BankQuestionsSection(),
          const BankPairInboxSection(),
          const BillQuestionsSection(),
        ],
      ),
    );
  }
}
