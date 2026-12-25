import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Home's one quiet line for bills marked paid on their own (#163, ADR-0083): *"Budget Owl marked
/// 2 bills paid · Review"*. Review lists each with Undo; Done clears the line. Nothing shows when
/// nothing was marked, or against a server without it. A viewer reads the list and changes nothing.
class BillMarksLine extends ConsumerWidget {
  const BillMarksLine({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final marked = ref.watch(billMatchesProvider).data?.marked ?? const <BillMark>[];
    if (marked.isEmpty) return const SizedBox.shrink();
    final line = marked.length == 1
        ? l.billMatch_home_markedOne
        : l.billMatch_home_marked('${marked.length}');
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        child: Padding(
          padding: const EdgeInsetsDirectional.fromSTEB(
            SpaceTokens.s4,
            SpaceTokens.s2,
            SpaceTokens.s2,
            SpaceTokens.s2,
          ),
          child: Row(
            children: [
              Expanded(child: Text(line, style: Theme.of(context).textTheme.bodyMedium)),
              TextButton(
                onPressed: () => showModalBottomSheet<void>(
                  useRootNavigator: true,
                  context: context,
                  isScrollControlled: true,
                  builder: (_) => const BillMarksSheet(),
                ),
                child: Text(l.billMatch_home_review),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Review: each mark with Undo, and Done.
class BillMarksSheet extends ConsumerStatefulWidget {
  const BillMarksSheet({super.key});

  @override
  ConsumerState<BillMarksSheet> createState() => _BillMarksSheetState();
}

class _BillMarksSheetState extends ConsumerState<BillMarksSheet> {
  bool _busy = false;
  String? _error;

  Future<void> _run(Future<void> Function(StatementNamesWriter writer) call) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await call(ref.read(statementNamesWriterProvider));
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final marked = ref.watch(billMatchesProvider).data?.marked ?? const <BillMark>[];
    return SafeArea(
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Gutter(
              child: Semantics(
                header: true,
                child: Text(l.billMatch_review_title, style: text.titleMedium),
              ),
            ),
            if (_error != null)
              Gutter(
                child: NoticeBanner(text: _error!, icon: Icons.error_outline),
              ),
            if (marked.isEmpty) Gutter(child: Text(l.billMatch_review_empty)),
            for (final mark in marked)
              ListTile(
                key: ValueKey(mark.id),
                title: Text(
                  l.billMatch_review_item(
                    mark.billName,
                    context.money(mark.amount),
                    mark.accountName,
                    context.date(mark.date),
                  ),
                ),
                trailing: writer
                    ? TextButton(
                        onPressed: online && !_busy ? () => _run((w) => w.undo(mark.id)) : null,
                        child: Semantics(
                          label: l.billMatch_review_undoFor(mark.billName),
                          excludeSemantics: true,
                          child: Text(l.billMatch_review_undo),
                        ),
                      )
                    : null,
              ),
            Gutter(
              child: Align(
                alignment: AlignmentDirectional.centerEnd,
                child: FilledButton(
                  onPressed: _busy
                      ? null
                      : () async {
                          final navigator = Navigator.of(context);
                          if (writer && online && marked.isNotEmpty) {
                            await _run((w) => w.reviewed([for (final m in marked) m.id]));
                          }
                          if (mounted && _error == null) navigator.pop();
                        },
                  child: Text(l.billMatch_review_done),
                ),
              ),
            ),
            const SizedBox(height: SpaceTokens.s2),
          ],
        ),
      ),
    );
  }
}
