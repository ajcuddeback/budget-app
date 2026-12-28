import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/correct_balance_sheet.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// What an account kept by hand offers: a statement to import for the accounts a bank sends one
/// for (checking, cards), the balance to set for the rest (savings, cash, others).
enum HandAction { import, update }

HandAction handAction(Account account) => switch (account.type) {
  'CHECKING' || 'CREDIT_CARD' => HandAction.import,
  _ => HandAction.update,
};

BoIcons _iconOf(Account account) => switch (account.type) {
  'CHECKING' => BoIcons.bank,
  'SAVINGS' => BoIcons.piggy,
  'CREDIT_CARD' => BoIcons.card,
  'INVESTMENT' => BoIcons.chart,
  _ => BoIcons.wallet,
};

/// **Kept by hand** on Banks: the household's open accounts no bank is linked to, from the same
/// `GET /api/accounts` the Accounts screen reads, each with the day of its newest row. Bank links
/// are optional; these work without one. A viewer sees the list and no action.
class KeptByHandSection extends ConsumerWidget {
  const KeptByHandSection({required this.canWrite, required this.onSaid, super.key});

  /// An owner or member, online: Import and Update are offered.
  final bool canWrite;

  /// The notice a saved correction leaves, for the screen to show.
  final ValueChanged<String> onSaid;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final accounts = ref.watch(accountsProvider).data;
    final rows = [
      for (final account in accounts ?? const <Account>[])
        if (!account.archived && account.bank == null) account,
    ];
    if (rows.isEmpty) return const SizedBox.shrink();
    final text = Theme.of(context).textTheme;
    return PlanCard(
      title: l.bank_byHand_heading,
      children: [
        Sentence(l.bank_byHand_lede, style: text.bodySmall?.copyWith(color: context.colors.muted)),
        for (final account in rows)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            // The name and its action wrap: at large text the action moves under the name.
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                PayeeAvatar(name: account.name, icon: _iconOf(account), size: AvatarSize.sm),
                const SizedBox(width: SpaceTokens.s3),
                Expanded(
                  child: Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: SpaceTokens.s2,
                    runSpacing: SpaceTokens.s1,
                    children: [
                      Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(account.name, style: text.bodyLarge),
                          // The newest row kept on it: how current the account is.
                          if (account.lastActivityOn case final day?)
                            Text(
                              l.bank_byHand_updated(context.date(day)),
                              style: text.bodySmall?.copyWith(color: context.colors.muted),
                            ),
                        ],
                      ),
                      if (canWrite)
                        switch (handAction(account)) {
                          HandAction.import => OutlinedButton(
                            onPressed: () => context.go(Routes.importStatement),
                            child: Semantics(
                              label: '${l.bank_byHand_import} ${account.name}',
                              excludeSemantics: true,
                              child: Text(l.bank_byHand_import),
                            ),
                          ),
                          HandAction.update => OutlinedButton(
                            onPressed: () async {
                              final said = await showCorrectBalanceSheet(context, account);
                              if (said != null) onSaid(said);
                            },
                            child: Semantics(
                              label: '${l.bank_byHand_update} ${account.name}',
                              excludeSemantics: true,
                              child: Text(l.bank_byHand_update),
                            ),
                          ),
                        },
                    ],
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}
