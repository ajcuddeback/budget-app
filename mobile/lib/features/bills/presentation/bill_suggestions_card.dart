import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show Bidi;
import 'package:material_ui/material_ui.dart';

/// "Looks like a bill" on Bills & Income (#98): steady charges with no bill, each the shared
/// [InboxItem] (Needs you, kind 6) with **Add it** (the bill sheet, filled in), **Already have it**
/// (link it to a bill) and **Not a bill**, which is remembered and can be undone at once. At most
/// [shownHere], with *See all* opening Needs you. Nothing is added unless the person adds it. Shown
/// only when there is something to say: a server a release behind has no suggestions.
class BillSuggestionsCard extends ConsumerStatefulWidget {
  const BillSuggestionsCard({
    required this.canWrite,
    required this.bills,
    required this.onAdd,
    this.onSeeAll,
    super.key,
  });

  final bool canWrite;

  /// Active bills, for "Already have it".
  final List<Bill> bills;
  final void Function(BillSuggestion suggestion) onAdd;

  /// *See all*, opening Needs you; shown only when there are more than [shownHere].
  final VoidCallback? onSeeAll;

  @override
  ConsumerState<BillSuggestionsCard> createState() => _BillSuggestionsCardState();
}

class _BillSuggestionsCardState extends ConsumerState<BillSuggestionsCard> {
  BillSuggestion? _dismissed;
  String? _notice;
  String? _error;
  bool _busy = false;

  Future<void> _act(Future<void> Function() action) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
    });
    try {
      await action();
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _link(BillSuggestion suggestion) async {
    final l = context.l10n;
    final billId = await showModalBottomSheet<String>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (sheetContext) => SafeArea(
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
                child: Text(
                  l.bills_suggest_whichBill,
                  style: Theme.of(sheetContext).textTheme.titleMedium,
                ),
              ),
              for (final bill in widget.bills)
                ListTile(
                  title: Text(bill.name),
                  onTap: () => Navigator.of(sheetContext).pop(bill.id),
                ),
            ],
          ),
        ),
      ),
    );
    if (billId == null || !mounted) return;
    await _act(() async {
      await ref.read(billSuggestionsWriterProvider).link(suggestion, billId);
      if (mounted) setState(() => _notice = l.bills_suggest_linked);
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final all = ref.watch(billSuggestionsProvider).data ?? const <BillSuggestion>[];
    final dismissed = _dismissed;
    if (all.isEmpty && dismissed == null && _notice == null) {
      return const SizedBox.shrink();
    }
    // Three here; the rest wait in Needs you (bills-and-income.md, *Redesign (A)*).
    final suggestions = all.take(shownHere).toList();
    final online = canWriteNow(ref);
    final writer = ref.read(billSuggestionsWriterProvider);
    final notice = _notice;
    final error = _error;
    final text = Theme.of(context).textTheme;
    final quiet = _busy || !online;
    return PlanCard(
      title: l.bills_suggest_heading,
      action: all.length > shownHere && widget.onSeeAll != null
          ? TextButton(
              onPressed: widget.onSeeAll,
              child: Text(l.bills_tab_seeAll, semanticsLabel: l.bills_tab_seeAllLabel),
            )
          : null,
      children: [
        CardNote(l.bills_suggest_intro),
        if (notice != null) NoticeBanner(text: notice, success: true),
        if (error != null) NoticeBanner(text: error),
        if (dismissed != null) ...[
          NoticeBanner(text: l.bills_suggest_dismissed(dismissed.payeeName), success: true),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: quiet
                  ? null
                  : () => _act(() async {
                      await writer.undismiss(dismissed);
                      if (mounted) setState(() => _dismissed = null);
                    }),
              child: Text(l.bills_suggest_undo),
            ),
          ),
        ],
        for (final suggestion in suggestions)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            child: InboxItem(
              // From a bank file: its own direction, whatever the layout's.
              title: Bidi.detectRtlDirectionality(suggestion.payeeName)
                  ? isolated(suggestion.payeeName)
                  : suggestion.payeeName,
              // The summary, then how often the bank has seen it and where, as on the web.
              detail: [
                l.bills_suggest_summary(
                  context.money(Money.fromWire(suggestion.amount, _currencyOf(ref))),
                  context.message(cadenceKey(suggestion.cadence)),
                  context.date(suggestion.nextDate),
                ),
                l.bills_suggest_seen('${suggestion.occurrences}', suggestion.accountName ?? ''),
              ].join('\n'),
              leading: PayeeAvatar(name: suggestion.payeeName, size: AvatarSize.sm),
              // What Add it moves: a plan, never money (CLAUDE.md #13). Said only beside answers.
              note: widget.canWrite
                  ? l.bills_suggest_note(
                      context.money(Money.fromWire(suggestion.amount, _currencyOf(ref))),
                      context.message(cadenceKey(suggestion.cadence)),
                    )
                  : null,
              // A VIEWER reads them and is given no answers.
              actions: [
                if (widget.canWrite) ...[
                  InboxAction(
                    l.bills_suggest_add,
                    quiet ? null : () => widget.onAdd(suggestion),
                    primary: true,
                  ),
                  if (widget.bills.isNotEmpty)
                    InboxAction(l.bills_suggest_have, quiet ? null : () => _link(suggestion)),
                ],
              ],
              // *Not a bill* is the quiet third answer, as a text button (bank-connections.md, kind 6).
              child: widget.canWrite
                  ? Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: TextButton(
                        onPressed: quiet
                            ? null
                            : () => _act(() async {
                                await writer.dismiss(suggestion);
                                if (mounted) setState(() => _dismissed = suggestion);
                              }),
                        child: Text(l.bills_suggest_notABill, style: text.labelLarge),
                      ),
                    )
                  : null,
            ),
          ),
      ],
    );
  }
}

/// How many suggestions Bills & income shows before *See all*.
const int shownHere = 3;

/// Suggestions are in the household's own currency: a bill's.
String _currencyOf(WidgetRef ref) => ref.read(signedInProvider)?.membership?.baseCurrency ?? 'USD';
