import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/investment_repository.dart';
import 'package:budget_owl/features/assets/data/moves_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/moves.dart';
import 'package:budget_owl/features/assets/presentation/move_money_sheet.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The one sentence an investment says about money moved over the range (#161): put in, taken
/// out, and what it grew by, worked out by the server. Null with nothing moved yet.
String? growthText(BuildContext context, Moves moved) {
  if (moved.count == 0) return null;
  final l = context.l10n;
  final date = context.date(moved.from);
  final putIn = context.money(moved.putIn);
  final takenOut = context.money(moved.takenOut);
  final growth = moved.growth;
  if (growth == null) return l.moves_growthNone(date, putIn, takenOut);
  final down = growth.amount < Decimal.zero;
  final size = context.money(Money(growth.amount.abs(), growth.currency));
  return down
      ? l.moves_growthDown(date, putIn, takenOut, size)
      : l.moves_growth(date, putIn, takenOut, size);
}

/// Inside the investment's value card: the growth sentence, which opens the moves with Undo, and
/// one **Add or take out money** button. A server a release behind has no moves: nothing shows.
class MoneyMovedSection extends ConsumerStatefulWidget {
  const MoneyMovedSection({
    required this.asset,
    required this.range,
    required this.canWrite,
    required this.onSaid,
    super.key,
  });

  final Asset asset;
  final String range;
  final bool canWrite;
  final ValueChanged<String> onSaid;

  @override
  ConsumerState<MoneyMovedSection> createState() => _MoneyMovedSectionState();
}

class _MoneyMovedSectionState extends ConsumerState<MoneyMovedSection> {
  bool _busy = false;
  AppError? _error;

  HoldingsKey get _key => (assetId: widget.asset.id, range: widget.range);

  Future<void> _open(Moves moved) async {
    final said = await openSheet(
      context,
      MoveMoneySheet(asset: widget.asset, rule: moved.valueRule),
    );
    if (!mounted || said == null) return;
    widget.onSaid(said);
  }

  Future<void> _undo(Move move) async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(movesWriterProvider).undo(widget.asset.id, move.id);
      if (mounted) widget.onSaid(l.moves_undone);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final moved = ref.watch(movesProvider(_key)).data;
    if (moved == null) return const SizedBox.shrink();
    final online = canWriteNow(ref);
    final sentence = growthText(context, moved);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (sentence != null)
          Theme(
            data: Theme.of(context).copyWith(dividerColor: Colors.transparent),
            child: ExpansionTile(
              key: const ValueKey('growth-line'),
              tilePadding: EdgeInsetsDirectional.zero,
              childrenPadding: EdgeInsetsDirectional.zero,
              title: Text(sentence, style: Theme.of(context).textTheme.bodyMedium),
              children: [
                for (final move in moved.moves)
                  ListTile(
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(
                      move.contribution
                          ? l.moves_added(move.accountName)
                          : l.moves_takenOut(move.accountName),
                    ),
                    subtitle: Text(context.date(move.date)),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        AmountText(move.amount),
                        if (widget.canWrite) ...[
                          const SizedBox(width: SpaceTokens.s2),
                          TextButton(
                            onPressed: _busy || !online ? null : () => unawaited(_undo(move)),
                            child: Text(l.moves_undo),
                          ),
                        ],
                      ],
                    ),
                  ),
              ],
            ),
          ),
        if (_error != null) NoticeBanner(text: context.errorMessage(_error!)),
        if (widget.canWrite && !widget.asset.sold) ...[
          const SizedBox(height: SpaceTokens.s2),
          OutlinedButton(
            key: const ValueKey('move-money'),
            onPressed: online ? () => unawaited(_open(moved)) : null,
            child: Text(l.moves_open),
          ),
        ],
      ],
    );
  }
}
