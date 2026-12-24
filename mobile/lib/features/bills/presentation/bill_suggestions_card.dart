import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show Bidi;
import 'package:material_ui/material_ui.dart';

/// "Looks like a bill" on Bills & Income (#98): steady charges with no bill, each with **Add it**
/// (the bill sheet, filled in), **Already have it** (link it to a bill) and **Not a bill**, which
/// is remembered and can be undone at once. Nothing is added unless the person adds it. Shown only
/// when there is something to say: a server a release behind has no suggestions.
class BillSuggestionsCard extends ConsumerStatefulWidget {
  const BillSuggestionsCard({
    required this.canWrite,
    required this.bills,
    required this.onAdd,
    super.key,
  });

  final bool canWrite;

  /// Active bills, for "Already have it".
  final List<Bill> bills;
  final void Function(BillSuggestion suggestion) onAdd;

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
    final suggestions = ref.watch(billSuggestionsProvider).data ?? const <BillSuggestion>[];
    final dismissed = _dismissed;
    if (suggestions.isEmpty && dismissed == null && _notice == null) {
      return const SizedBox.shrink();
    }
    final online = canWriteNow(ref);
    final writer = ref.read(billSuggestionsWriterProvider);
    final notice = _notice;
    final error = _error;
    return PlanCard(
      title: l.bills_suggest_heading,
      children: [
        CardNote(l.bills_suggest_intro),
        if (notice != null) NoticeBanner(text: notice, success: true),
        if (error != null) NoticeBanner(text: error),
        if (dismissed != null) ...[
          NoticeBanner(text: l.bills_suggest_dismissed(dismissed.payeeName), success: true),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: _busy || !online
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
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  suggestion.payeeName,
                  textDirection: Bidi.detectRtlDirectionality(suggestion.payeeName)
                      ? TextDirection.rtl
                      : null,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                Text(
                  l.bills_suggest_summary(
                    context.money(Money.fromWire(suggestion.amount, _currencyOf(ref))),
                    context.message(cadenceKey(suggestion.cadence)),
                    context.date(suggestion.nextDate),
                  ),
                ),
                Text(
                  l.bills_suggest_seen('${suggestion.occurrences}', suggestion.accountName ?? ''),
                  style: Theme.of(context).textTheme.bodySmall
                      ?.copyWith(color: context.colors.muted),
                ),
                if (widget.canWrite)
                  Wrap(
                    spacing: SpaceTokens.s2,
                    children: [
                      FilledButton(
                        onPressed: _busy || !online ? null : () => widget.onAdd(suggestion),
                        child: Text(l.bills_suggest_add),
                      ),
                      if (widget.bills.isNotEmpty)
                        OutlinedButton(
                          onPressed: _busy || !online ? null : () => _link(suggestion),
                          child: Text(l.bills_suggest_have),
                        ),
                      OutlinedButton(
                        onPressed: _busy || !online
                            ? null
                            : () => _act(() async {
                                await writer.dismiss(suggestion);
                                if (mounted) setState(() => _dismissed = suggestion);
                              }),
                        child: Text(l.bills_suggest_notABill),
                      ),
                    ],
                  ),
              ],
            ),
          ),
      ],
    );
  }
}

/// Suggestions are in the household's own currency: a bill's.
String _currencyOf(WidgetRef ref) => ref.read(signedInProvider)?.membership?.baseCurrency ?? 'USD';
