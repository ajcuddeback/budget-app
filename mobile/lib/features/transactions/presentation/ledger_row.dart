import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/transactions/domain/timeline.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/bo_icons.g.dart';
import 'package:nightjar/shared/widgets/payee_avatar.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';

/// What a row says where a payee's name goes.
String rowTitle(BuildContext context, Transaction t) {
  final l = context.l10n;
  if (t.transfer) return t.outgoing ? l.transactions_transferOut : l.transactions_transferIn;
  if (t.balanceCorrection) return l.transactions_balanceCorrection;
  return t.payeeName ?? l.transactions_noPayee;
}

/// A row's category in words, or null when it has none (its chip then says so).
String? categoryText(AppLocalizations l, Transaction t) {
  final name = t.categoryName;
  if (name == null) return null;
  final parent = t.categoryParentName;
  // "›", not the web's "→", inside a trail: it mirrors in RTL.
  return parent == null ? name : l.transactions_categoryTrail(parent, name);
}

String chipText(AppLocalizations l, RowChip chip) => switch (chip.kind) {
  ChipKind.isItBill => l.transactions_chip_isItBill(chip.name!),
  ChipKind.whichBill => l.transactions_chip_whichBill,
  ChipKind.alreadyTyped => l.transactions_chip_alreadyTyped,
  ChipKind.whichAccount => l.transactions_chip_whichAccount,
  ChipKind.waiting => l.bank_pairs_waiting,
  ChipKind.waitingForCard => l.bank_pairs_waitingCard,
  ChipKind.needsCategory => l.transactions_needsCategory,
  ChipKind.paidBill => l.transactions_chip_paidBill(chip.name!),
  ChipKind.envelope => l.transactions_chip_envelope(chip.name!),
  ChipKind.received => l.transactions_chip_received(chip.name!),
  ChipKind.paidDebt => l.transactions_chip_paidDebt(chip.name!),
  ChipKind.setAside => l.transactions_chip_setAside(chip.name!),
  ChipKind.savedFor => l.transactions_chip_savedFor(chip.name!),
  ChipKind.split =>
    chip.more > 0
        ? l.transactions_chip_splitMore(chip.name!, '${chip.more}')
        : l.transactions_chip_split(chip.name!),
  ChipKind.movedTo => l.moves_row_movedTo(chip.name!),
  ChipKind.cameFrom => l.moves_row_cameFrom(chip.name!),
};

/// "Today · Thursday, Aug 20", "Yesterday · …", then the date alone.
String dayHeading(BuildContext context, CalendarDate date, CalendarDate today) {
  final l = context.l10n;
  final shown = date.dayHeading(context.localeName);
  if (date == today) return l.transactions_dayHeading(l.transactions_today, shown);
  if (date == today.addDays(-1)) return l.transactions_dayHeading(l.transactions_yesterday, shown);
  return shown;
}

/// One row of the timeline (transactions.md, *Redesign (A)*): the avatar, the payee, one chip,
/// the meta line and the amount. The whole row is one button that opens the detail sheet.
///
/// Money out keeps its sign; money in is signed **and** bold, never colour alone. Large text
/// moves the amount under the payee rather than squeezing the name (rows grow, never clip).
class LedgerRow extends StatelessWidget {
  const LedgerRow({
    required this.item,
    required this.signals,
    required this.showAccount,
    required this.today,
    required this.onTap,
    this.isNew = false,
    super.key,
  });

  final TimelineItem item;
  final RowSignals signals;

  /// New to this member from the bank (#184, rule 33d): a small *New* beside the payee.
  final bool isNew;
  final bool showAccount;
  final CalendarDate today;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final String title;
    final String amount;
    final RowChip? chip;
    final List<String> facts;
    final List<String> tags;
    final bool incoming;
    final String? under;
    final String label;
    switch (item) {
      case TransferItem(:final out, :final into):
        title = l.transactions_movedTo(into.accountName);
        amount = context.money(out.amount.abs());
        chip = null;
        facts = [
          l.transactions_transferPath(out.accountName, into.accountName),
          l.transactions_betweenAccounts,
        ];
        tags = const [];
        incoming = false;
        under = l.transactions_moved;
        label = [title, amount, facts.first].join(', ');
      case RowItem(:final row):
        title = rowTitle(context, row);
        chip = rowChip(row, signals);
        incoming = !row.outgoing && !row.transfer && !row.balanceCorrection;
        amount = incoming ? '+${context.money(row.amount)}' : context.money(row.amount);
        facts = [
          if (row.balanceCorrection)
            l.transactions_balanceCorrectionHint
          else if (row.transfer)
            l.transactions_betweenAccounts
          else if (chip == null)
            ?categoryText(l, row),
          if (showAccount) row.accountName,
          if (row.status == TransactionStatus.pending) l.transactions_status_PENDING,
          if (signals.matched.contains(row.id)) l.transactions_matchedByOwl,
          ?row.note,
        ];
        tags = [for (final tag in row.tags) tag.name];
        under = null;
        final money = context.money(row.amount.abs());
        final said = row.transfer
            ? money
            : row.outgoing
            ? l.transactions_minus(money)
            : l.transactions_plus(money);
        final when = row.date == today
            ? l.transactions_today
            : row.date == today.addDays(-1)
            ? l.transactions_yesterday
            : row.date.dayHeading(context.localeName);
        final rowSaid = chip == null
            ? l.transactions_rowSaidPlain(title, said, when)
            : l.transactions_rowSaid(title, said, chipText(l, chip), when);
        label = isNew ? '$rowSaid, ${l.transactions_newFromBank_said}' : rowSaid;
    }

    final details = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (isNew)
          Wrap(
            spacing: SpaceTokens.s2,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(title, style: text.titleMedium),
              Text(
                l.transactions_newFromBank_chip,
                key: const Key('new-from-bank'),
                style: text.bodySmall?.copyWith(color: c.accentInk, fontWeight: FontWeight.w700),
              ),
            ],
          )
        else
          Text(title, style: text.titleMedium),
        if (chip != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: StatusChip(tone: chip.kind.tone, label: chipText(l, chip), icon: chip.kind.icon),
          ),
        if (facts.isNotEmpty || tags.isNotEmpty)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(facts.join(' · '), style: text.bodySmall?.copyWith(color: c.ink3)),
                for (final tag in tags) _OutlinedTag(tag),
              ],
            ),
          ),
      ],
    );
    final figure = Column(
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        Text(
          amount,
          textDirection: context.amountDirection,
          style: text.titleMedium?.copyWith(
            fontWeight: incoming ? FontWeight.w700 : null,
            fontFeatures: const [FontFeature.tabularFigures()],
          ),
        ),
        if (under != null) Text(under, style: text.bodySmall?.copyWith(color: c.ink3)),
      ],
    );
    final avatar = switch (item) {
      TransferItem(:final into) => PayeeAvatar(name: into.accountName, icon: BoIcons.repeat),
      RowItem(:final row) => PayeeAvatar(
        name: title,
        category: row.categoryName,
        parentCategory: row.categoryParentName,
        icon: row.transfer
            ? BoIcons.repeat
            : row.balanceCorrection
            ? BoIcons.pencil
            : null,
        source: row.transfer || row.balanceCorrection
            ? null
            : row.synced
            ? AvatarSource.bank
            : AvatarSource.hand,
      ),
    };

    return Semantics(
      button: true,
      label: label,
      excludeSemantics: true,
      child: InkWell(
        onTap: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
          child: Padding(
            padding: const EdgeInsetsDirectional.symmetric(
              horizontal: SpaceTokens.s4,
              vertical: SpaceTokens.s3,
            ),
            child: MediaQuery.textScalerOf(context).scale(1) > 1.5
                ? Column(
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
                  )
                : Row(
                    children: [
                      avatar,
                      const SizedBox(width: SpaceTokens.s3),
                      Expanded(child: details),
                      const SizedBox(width: SpaceTokens.s2),
                      figure,
                    ],
                  ),
          ),
        ),
      ),
    );
  }
}

class _OutlinedTag extends StatelessWidget {
  const _OutlinedTag(this.name);

  final String name;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
    decoration: BoxDecoration(
      border: Border.all(color: context.colors.lineStrong),
      borderRadius: BorderRadius.circular(RadiusTokens.pill),
    ),
    // Typed by a person: drawn as text, never interpreted.
    child: Text(name, style: Theme.of(context).textTheme.bodySmall),
  );
}
