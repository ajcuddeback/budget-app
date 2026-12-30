import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// **Follow the linked card** (ADR-0092): one confirm step that says what changes, the web's
/// `app-follow-card-dialog`. It names the card and sets the two balances side by side, what the plan
/// will use (the card's ledger, the bank's figure when the card is linked) and what it uses now,
/// computing nothing from them. Pops with the id of the card-backed debt that took this one over.
class FollowCardSheet extends ConsumerStatefulWidget {
  const FollowCardSheet({required this.debt, required this.cards, this.start, super.key});

  final Debt debt;

  /// The cards this debt may follow (`followCandidates`), never empty.
  final List<Account> cards;

  /// The card to start on: the one Accounts named or the look-alike, else the first.
  final String? start;

  @override
  ConsumerState<FollowCardSheet> createState() => _FollowCardSheetState();
}

class _FollowCardSheetState extends ConsumerState<FollowCardSheet> {
  late String _chosen = widget.cards.any((card) => card.id == widget.start)
      ? widget.start!
      : widget.cards.first.id;
  AppError? _error;
  bool _busy = false;

  Account get _card => widget.cards.firstWhere((card) => card.id == _chosen);

  Future<void> _follow() async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final id = await ref.read(debtWriterProvider).followCard(widget.debt, _chosen);
      if (mounted) Navigator.of(context).pop(id);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final debt = widget.debt;
    final card = _card;
    final owes = context.money(card.balance.abs());
    final now = context.money(debt.money(debt.balance));
    return SheetFrame(
      title: l.debt_follow_title(card.name),
      busy: _busy,
      error: _error,
      children: [
        if (widget.cards.length > 1) ...[
          Text(l.debt_follow_card, style: Theme.of(context).textTheme.labelLarge),
          RadioGroup<String>(
            groupValue: _chosen,
            onChanged: (id) {
              if (!_busy && id != null) setState(() => _chosen = id);
            },
            child: Column(
              children: [
                for (final one in widget.cards)
                  RadioListTile<String>(
                    value: one.id,
                    contentPadding: EdgeInsets.zero,
                    title: Text(
                      one.lastFour == null
                          ? one.name
                          : l.accounts_nameWithDigits(one.name, one.lastFour!),
                    ),
                  ),
              ],
            ),
          ),
          fieldGap,
        ],
        Sentence(
          card.bank != null
              ? l.debt_follow_differenceBank(owes, now)
              : l.debt_follow_differenceHand(owes, now),
        ),
        fieldGap,
        Sentence(l.debt_follow_keeps),
        fieldGap,
        Sentence(l.debt_follow_archives),
        fieldGap,
        Sentence(l.debt_follow_notCarried),
        for (final line in [
          l.debt_follow_notCarriedTerms,
          l.debt_follow_notCarriedExtra,
          l.debt_follow_notCarriedSplit,
        ])
          Padding(
            padding: const EdgeInsetsDirectional.only(start: SpaceTokens.s3, top: SpaceTokens.s1),
            child: Sentence('• $line'),
          ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _follow,
          child: Text(_busy ? l.common_saving : l.debt_follow_confirm),
        ),
        const OfflineNote(),
      ],
    );
  }
}
