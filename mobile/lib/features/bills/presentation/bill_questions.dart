import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The bill questions in the one Needs you list (#163, ADR-0083): a row whose statement name
/// matched, but whose amount, date or bill was not certain. A line of detail and at most two taps
/// each. Draws nothing when there is none, or on a server without them. A viewer reads them and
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
    final l = context.l10n;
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
          gutter(
            Card(
              key: ValueKey(ask.id),
              margin: EdgeInsetsDirectional.zero,
              child: Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  spacing: SpaceTokens.s2,
                  children: [
                    Text(_title(context, ask), style: Theme.of(context).textTheme.titleMedium),
                    CardNote(_detail(context, ask)),
                    if (writer)
                      Wrap(
                        spacing: SpaceTokens.s2,
                        runSpacing: SpaceTokens.s2,
                        children: [
                          for (final choice in ask.choices.where((c) => c.dueDate != null))
                            FilledButton(
                              onPressed: online && _busy == null
                                  ? () => _answer(ask, choice)
                                  : null,
                              child: Text(
                                ask.reason == AskReason.severalBills
                                    ? l.billMatch_action_markBill(choice.billName)
                                    : l.billMatch_action_markPaid,
                              ),
                            ),
                          OutlinedButton(
                            onPressed: online && _busy == null ? () => _answer(ask, null) : null,
                            child: Text(l.billMatch_action_notThisBill),
                          ),
                        ],
                      ),
                  ],
                ),
              ),
            ),
          ),
      ],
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
