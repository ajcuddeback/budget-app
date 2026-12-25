import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The bill questions in the one Needs you list (#163, ADR-0083): a row whose statement name
/// matched, but whose amount, date or bill was not certain: each one shared [InboxItem], a line of
/// detail and at most two taps. Draws nothing when there is none, or on a server without them. A viewer reads them and
/// has no buttons.
class BillQuestionsSection extends ConsumerStatefulWidget {
  const BillQuestionsSection({this.gutter = true, super.key});

  /// False inside the check-in's step, which already has its own gutters.
  final bool gutter;

  @override
  ConsumerState<BillQuestionsSection> createState() => _BillQuestionsSectionState();
}

class _BillQuestionsSectionState extends ConsumerState<BillQuestionsSection> {
  String? _busy;
  String? _error;

  /// The question whose bills are showing (several bills share the name).
  String? _open;

  Future<void> _answer(BillAsk ask, AskChoice? choice) async {
    setState(() {
      _busy = ask.id;
      _error = null;
    });
    try {
      final writer = ref.read(statementNamesWriterProvider);
      if (choice == null) {
        await writer.notThisBill(ask.id);
      } else {
        await writer.markPaid(ask.id, choice);
      }
    } on AppError catch (error) {
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final inbox = ref.watch(billMatchesProvider).data;
    if (inbox == null || (inbox.asks.isEmpty && _error == null)) {
      return const SizedBox.shrink();
    }
    Widget gutter(Widget child) => widget.gutter ? Gutter(child: child) : child;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        if (_error != null) gutter(NoticeBanner(text: _error!, icon: Icons.error_outline)),
        for (final ask in inbox.asks)
          gutter(_item(context, ask, canAnswer: writer, online: online)),
      ],
    );
  }

  /// One shared inbox item (as the bank matcher's are): Mark paid and Not this bill. When the name
  /// fits several bills, Mark paid opens the short list of them in place.
  Widget _item(BuildContext context, BillAsk ask, {required bool canAnswer, required bool online}) {
    final l = context.l10n;
    final payable = [
      for (final choice in ask.choices)
        if (choice.dueDate != null) choice,
    ];
    final enabled = online && _busy == null;
    return InboxItem(
      key: ValueKey(ask.id),
      title: _title(context, ask),
      detail: _detail(context, ask),
      actions: canAnswer
          ? [
              if (payable.isNotEmpty)
                InboxAction(
                  l.billMatch_action_markPaid,
                  !enabled
                      ? null
                      : payable.length == 1
                      ? () => _answer(ask, payable.single)
                      : () => setState(() => _open = _open == ask.id ? null : ask.id),
                  primary: true,
                ),
              InboxAction(
                l.billMatch_action_notThisBill,
                enabled ? () => _answer(ask, null) : null,
              ),
            ]
          : const [],
      child: canAnswer && _open == ask.id
          ? Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                for (final choice in payable)
                  OutlinedButton(
                    onPressed: enabled ? () => _answer(ask, choice) : null,
                    child: Text(l.billMatch_action_markBill(choice.billName)),
                  ),
              ],
            )
          : null,
    );
  }

  String _title(BuildContext context, BillAsk ask) {
    final l = context.l10n;
    final amount = context.money(ask.amount);
    final date = context.date(ask.date);
    final bill = ask.choices.isEmpty ? null : ask.choices.first.billName;
    return ask.reason == AskReason.severalBills || bill == null
        ? l.billMatch_ask_titlePayee(amount, ask.payeeName, date)
        : l.billMatch_ask_title(bill, amount, date);
  }

  String _detail(BuildContext context, BillAsk ask) {
    final l = context.l10n;
    final first = ask.choices.isEmpty ? null : ask.choices.first;
    return switch (ask.reason) {
      AskReason.outOfRange when first == null => '',
      AskReason.outOfRange =>
        first!.low.amount == first.high.amount
            ? l.billMatch_ask_fixed(context.money(first.low))
            : l.billMatch_ask_range(context.money(first.low), context.money(first.high)),
      AskReason.twoDates => l.billMatch_ask_twoDates(first?.billName ?? ''),
      AskReason.noDate => l.billMatch_ask_noDate(first?.billName ?? ''),
      AskReason.severalBills => l.billMatch_ask_severalBills(
        ask.choices.isEmpty ? '' : ask.choices[0].billName,
        ask.choices.length < 2 ? '' : ask.choices[1].billName,
      ),
    };
  }
}
