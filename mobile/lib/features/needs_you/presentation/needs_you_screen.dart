import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/presentation/bill_marks_section.dart';
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/features/needs_you/data/needs_you_repository.dart';
import 'package:budget_owl/features/needs_you/presentation/needs_you_list.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// *Needs you* (bank-connections.md, *Redesign (A)*): every question Nightjar Budget could not
/// settle, one tap each, then what it matched on its own with Undo, then "Everything else is
/// handled." Listed whether or not bank connections are in use: bill suggestions and rows with no
/// category need no bank.
class NeedsYouScreen extends ConsumerWidget {
  const NeedsYouScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    // The cards listed here, from the same reads; the badges read the server's summary.
    final count = ref.watch(needsYouProvider).count;
    final reads = <Snapshot<Object?>>[
      ref.watch(billMatchesProvider),
      ref.watch(bankQuestionsProvider),
      ref.watch(bankPairsProvider),
      ref.watch(billSuggestionsProvider),
      ref.watch(ledgerProvider(uncategorisedQuery)),
    ];
    final loading = reads.every((r) => r.data == null) && reads.any((r) => r.loading);
    // A server a release behind answers 404 for a kind it does not have: that is not a failure.
    final failed = reads.any((r) => r.error != null && r.error!.status != 404);
    return Screen(
      title: l.needsYou_title,
      onRefresh: () => refreshNeedsYou(ref),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.needsYou_lede),
          if (failed)
            Gutter(
              child: NoticeBanner(text: l.needsYou_failed, icon: Icons.error_outline),
            ),
          if (loading)
            const _Shapes()
          else ...[
            if (count > 0) ...[
              Gutter(
                child: Semantics(
                  header: true,
                  child: Text(
                    count == 1
                        ? l.needsYou_countOne
                        : l.needsYou_count(
                            intl.NumberFormat.decimalPattern(context.localeName).format(count),
                          ),
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                ),
              ),
              if (!writer) Gutter(child: CardNote(l.needsYou_readOnly)),
            ],
            const NeedsYouList(),
            const _DoneForYou(),
            const HandledFooter(),
          ],
        ],
      ),
    );
  }
}

/// What was matched from the bank on its own, each with Undo, and **Hide all** for a member.
class _DoneForYou extends ConsumerStatefulWidget {
  const _DoneForYou();

  @override
  ConsumerState<_DoneForYou> createState() => _DoneForYouState();
}

class _DoneForYouState extends ConsumerState<_DoneForYou> {
  bool _hiding = false;

  Future<void> _hideAll() async {
    setState(() => _hiding = true);
    try {
      await hideMatched(ref);
    } on AppError {
      // A failure leaves them listed, which is true.
    } finally {
      if (mounted) setState(() => _hiding = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final paired = ref.watch(bankPairsProvider).data?.paired ?? const [];
    final marked = ref.watch(billMatchesProvider).data?.marked ?? const [];
    if (paired.isEmpty && marked.isEmpty) return const SizedBox.shrink();
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Gutter(
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Semantics(header: true, child: Text(l.needsYou_done_title, style: text.titleLarge)),
              if (writer)
                TextButton(
                  onPressed: online && !_hiding && !ref.watch(needsYouAnsweringProvider)
                      ? _hideAll
                      : null,
                  child: Text(l.needsYou_done_hideAll),
                ),
            ],
          ),
        ),
        Gutter(child: CardNote(l.needsYou_done_lede)),
        const BankPairInboxSection(review: true, headed: false),
        const BillMarksSection(),
      ],
    );
  }
}

/// Three card shapes while nothing has landed yet. Still: nothing pulses.
class _Shapes extends StatelessWidget {
  const _Shapes();

  @override
  Widget build(BuildContext context) => Semantics(
    label: context.l10n.common_loading,
    child: Column(
      children: [
        for (var i = 0; i < 3; i++)
          Gutter(
            child: Container(
              height: SizeTokens.touchLg * 2,
              decoration: BoxDecoration(
                color: context.colors.surfaceSunk,
                borderRadius: BorderRadius.circular(RadiusTokens.md),
              ),
            ),
          ),
      ],
    ),
  );
}
