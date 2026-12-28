import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The bills marked paid on their own (#163, ADR-0083), each with Undo, in "Needs you"'s review of
/// what was matched for you, under the bank's own matches (ADR-0082). Home counts them in its one
/// line. Draws nothing when nothing was marked, or on a server without it. A viewer reads them and
/// has no buttons.
class BillMarksSection extends ConsumerStatefulWidget {
  const BillMarksSection({super.key});

  @override
  ConsumerState<BillMarksSection> createState() => _BillMarksSectionState();
}

class _BillMarksSectionState extends ConsumerState<BillMarksSection> {
  bool _busy = false;
  String? _error;

  Future<void> _undo(BillMark mark) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(statementNamesWriterProvider).undo(mark.id);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      answering.end();
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final marked = ref.watch(billMatchesProvider).data?.marked ?? const <BillMark>[];
    if (marked.isEmpty && _error == null) return const SizedBox.shrink();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (_error != null)
          Gutter(
            child: NoticeBanner(text: _error!, icon: Icons.error_outline),
          ),
        for (final mark in marked)
          Gutter(
            child: InboxItem(
              key: ValueKey('bill-mark-${mark.id}'),
              title: l.billMatch_review_item(
                mark.billName,
                context.money(mark.amount),
                mark.accountName,
                context.date(mark.date),
              ),
              actions: [
                if (writer)
                  InboxAction(
                    l.billMatch_review_undo,
                    online && !_busy && !ref.watch(needsYouAnsweringProvider)
                        ? () => _undo(mark)
                        : null,
                  ),
              ],
            ),
          ),
      ],
    );
  }
}
