import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart' show Tag;
import 'package:material_ui/material_ui.dart';

/// What a row says where a payee's name goes.
String rowTitle(BuildContext context, Transaction t) {
  final l = context.l10n;
  if (t.transfer) return t.outgoing ? l.transactions_transferOut : l.transactions_transferIn;
  if (t.balanceCorrection) return l.transactions_balanceCorrection;
  return t.payeeName ?? l.transactions_noPayee;
}

/// What a row says where a category goes: the category, "Between your accounts" for a transfer
/// (which has none and never will), "Waiting for the payment from your bank" for a card payment the
/// bank's side has not reached yet (ADR-0082), or "Needs a category" — a state to act on.
String rowCategory(BuildContext context, Transaction t, {bool waiting = false}) {
  final l = context.l10n;
  if (t.transfer) return l.transactions_betweenAccounts;
  if (t.balanceCorrection) return l.transactions_balanceCorrectionHint;
  if (t.isSplit) return '${l.transactions_splitBadge} · ${splitSummary(context, t)}';
  // Money moved to or from an investment (#161) is neither spending nor income.
  if (t.investment case final InvestmentChip moved) {
    return moved.contribution ? l.moves_row_movedTo(moved.name) : l.moves_row_cameFrom(moved.name);
  }
  final name = t.categoryName;
  if (name == null && waiting) return l.bank_pairs_waiting;
  if (name == null) return l.transactions_needsCategory;
  final parent = t.categoryParentName;
  // "›", not the web's "→": the bundled Figtree has no U+2192, and "›" mirrors in RTL.
  return parent == null ? name : l.transactions_categoryTrail(parent, name);
}

/// A split's line categories, for its row: "Groceries, Household +1". Each category once, in the
/// order entered; a line with none says so, since it is what the row needs.
String splitSummary(BuildContext context, Transaction t) {
  final l = context.l10n;
  final names = <String>[];
  for (final line in t.splits) {
    final name = line.categoryName ?? l.transactions_needsCategory;
    if (!names.contains(name)) names.add(name);
  }
  const shown = 2;
  final head = names.take(shown).join(', ');
  return names.length > shown ? l.transactions_splitMore(head, '${names.length - shown}') : head;
}

/// One ledger row, as the mobile artboard draws it: an initial on a circle, the payee and its
/// category and account, and the amount in a column that lines up down the list.
///
/// The amount keeps its sign and its own currency (ADR-0022). Incoming money is coloured **and**
/// signed; "Needs a category" is coloured **and** worded — neither relies on colour alone. A row
/// that fulfils something in the plan says what: "Envelope: Groceries", "Bill: Rent".
class LedgerRow extends StatelessWidget {
  const LedgerRow({
    required this.transaction,
    required this.showAccount,
    this.onTap,
    this.onMarkCleared,
    this.first = false,
    this.last = false,
    this.waiting = false,
    this.isNew = false,
    super.key,
  });

  final Transaction transaction;

  /// New to this member from the bank (#184, rule 33d): a small *New* marker by the payee.
  final bool isNew;

  /// A card payment waiting for the bank's side: said instead of "Needs a category".
  final bool waiting;
  final bool showAccount;
  final VoidCallback? onTap;

  /// "Mark cleared", offered on a pending row to someone who may write. Null: not offered.
  final VoidCallback? onMarkCleared;
  final bool first;
  final bool last;

  @override
  Widget build(BuildContext context) {
    final t = transaction;
    final palette = context.palette;
    final c = palette.tokens;
    final text = Theme.of(context).textTheme;
    final l = context.l10n;
    // A correction is neither income nor spending, so it is never styled as a deposit.
    final incoming = !t.outgoing && !t.transfer && !t.balanceCorrection;
    final category = rowCategory(context, t, waiting: waiting);
    final secondary = [category, if (showAccount) t.accountName].join(' · ');
    final amount = context.money(t.amount);
    final badges = [
      if (isNew) l.transactions_newFromBank_said,
      if (t.status != TransactionStatus.cleared) context.message(t.status.messageKey),
      if (t.transfer) l.transactions_transfer,
      if (t.synced) l.bank_synced,
    ];
    final fulfils = [
      if (t.envelope case final EnvelopeChip envelope)
        l.transactions_fulfilsEnvelope(envelope.name),
      if (t.bill case final BillChip bill) l.transactions_fulfilsBill(bill.name),
      if (t.income case final IncomeChip paycheck) l.transactions_fulfilsIncome(paycheck.name),
      if (t.goalName case final String goal) l.moneyFlow_goalChip(goal),
      if (t.debtPayment case final DebtChip debt) l.transactions_fulfilsDebt(debt.name),
    ];

    const big = Radius.circular(RadiusTokens.md + 2);
    const small = Radius.circular(6);
    final shape = BorderRadius.vertical(top: first ? big : small, bottom: last ? big : small);

    final avatar = Container(
      width: 36,
      height: 36,
      alignment: Alignment.center,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        color: incoming
            ? palette.avatarIncoming
            : t.needsCategory || t.transfer || t.balanceCorrection
            ? c.surface
            : palette.avatar,
      ),
      child: t.transfer
          ? Icon(Icons.swap_horiz, size: 18, color: c.text)
          : t.balanceCorrection
          ? Icon(Icons.balance, size: 18, color: c.text)
          : Text(
              incoming
                  ? '↓'
                  : t.needsCategory
                  ? '?'
                  : (t.payeeName?.characters.first.toUpperCase() ?? '·'),
              style: typeface(
                size: 14,
                heading: true,
                color: incoming ? palette.onAvatarIncoming : palette.onAvatar,
              ),
            ),
    );

    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s4, vertical: 1),
      child: Material(
        color: c.card,
        borderRadius: shape,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            InkWell(
              borderRadius: shape,
              onTap: onTap,
              child: Semantics(
                button: onTap != null,
                label:
                    '${rowTitle(context, t)}, $amount, $secondary, ${context.date(t.date)}'
                    '${badges.isEmpty ? '' : ', ${badges.join(', ')}'}'
                    '${fulfils.isEmpty ? '' : ', ${fulfils.join(', ')}'}'
                    '${t.tags.isEmpty ? '' : ', ${l.transactions_tagsSaid} ${t.tags.map((tag) => tag.name).join(', ')}'}',
                excludeSemantics: true,
                child: ConstrainedBox(
                  constraints: const BoxConstraints(minHeight: 48),
                  child: Padding(
                    padding: const EdgeInsetsDirectional.symmetric(
                      horizontal: SpaceTokens.s4,
                      vertical: SpaceTokens.s3,
                    ),
                    child: _layout(
                      // Large text: the amount moves under the payee rather than squeezing the
                      // payee's name into a column one word wide (rows grow, never clip).
                      stacked: MediaQuery.textScalerOf(context).scale(1) > 1.5,
                      avatar: avatar,
                      details: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          if (isNew)
                            Wrap(
                              spacing: SpaceTokens.s2,
                              runSpacing: SpaceTokens.s1,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              children: [
                                Text(rowTitle(context, t), style: text.titleMedium),
                                Tag(l.transactions_newFromBank_chip, strong: true),
                              ],
                            )
                          else
                            Text(rowTitle(context, t), style: text.titleMedium),
                          // Typed by a person: drawn as text, never interpreted.
                          if (t.tags.isNotEmpty)
                            Padding(
                              padding: const EdgeInsetsDirectional.symmetric(
                                vertical: SpaceTokens.s1 / 2,
                              ),
                              child: Wrap(
                                spacing: SpaceTokens.s1,
                                runSpacing: SpaceTokens.s1,
                                children: [for (final tag in t.tags) Tag(tag.name)],
                              ),
                            ),
                          Text(
                            secondary,
                            style: text.bodySmall?.copyWith(
                              color: t.needsCategory ? palette.needsCategory : c.muted,
                              fontWeight: t.needsCategory ? FontWeight.w600 : null,
                            ),
                          ),
                          if (t.note != null)
                            Text(t.note!, style: text.bodySmall?.copyWith(color: c.muted)),
                          if (fulfils.isNotEmpty)
                            Padding(
                              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                              child: Wrap(
                                spacing: SpaceTokens.s2,
                                runSpacing: SpaceTokens.s1,
                                children: [for (final chip in fulfils) Tag(chip)],
                              ),
                            ),
                        ],
                      ),
                      figure: Column(
                        crossAxisAlignment: CrossAxisAlignment.end,
                        children: [
                          Text(
                            amount,
                            textDirection: context.amountDirection,
                            style: text.titleMedium?.copyWith(
                              color: incoming ? palette.incoming : c.text,
                              fontFeatures: const [FontFeature.tabularFigures()],
                            ),
                          ),
                          for (final badge in isNew ? badges.skip(1) : badges)
                            Text(badge, style: text.labelSmall?.copyWith(color: c.accentText)),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ),
            // Outside the row's tap and semantics, which hide everything beneath them, and on a
            // line of its own so it never narrows the payee or the amount.
            if (onMarkCleared != null)
              Align(
                alignment: AlignmentDirectional.centerEnd,
                child: Padding(
                  padding: const EdgeInsetsDirectional.only(end: SpaceTokens.s2),
                  child: Semantics(
                    button: true,
                    label: l.transactions_markClearedFor(rowTitle(context, t)),
                    excludeSemantics: true,
                    child: TextButton.icon(
                      style: TextButton.styleFrom(minimumSize: const Size(48, 44)),
                      onPressed: onMarkCleared,
                      icon: const Icon(Icons.check, size: 18),
                      label: Text(l.transactions_markCleared),
                    ),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  static Widget _layout({
    required bool stacked,
    required Widget avatar,
    required Widget details,
    required Widget figure,
  }) {
    if (!stacked) {
      return Row(
        children: [
          avatar,
          const SizedBox(width: SpaceTokens.s3),
          Expanded(child: details),
          const SizedBox(width: SpaceTokens.s2),
          figure,
        ],
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            avatar,
            const SizedBox(width: SpaceTokens.s3),
            Expanded(child: details),
          ],
        ),
        Align(alignment: AlignmentDirectional.centerEnd, child: figure),
      ],
    );
  }
}
