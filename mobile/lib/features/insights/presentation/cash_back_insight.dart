import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/cash_back.dart';
import 'package:budget_owl/features/accounts/presentation/card_screen.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Cash back earned this year and last, in total and per card (#148), as the web's Insights shows
/// it. Money in, not less spending, so it sits beside the reports rather than inside them.
/// **Nothing at all** while it loads, when no card has any, or on a server a release behind.
class CashBackInsight extends ConsumerWidget {
  const CashBackInsight({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final report = ref.watch(cashBackReportProvider).data;
    if (report == null || report.cards.isEmpty) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.muted);
    return Gutter(
      child: Card(
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Semantics(
                header: true,
                child: Text(
                  l.insights_cashBack_heading.toUpperCase(),
                  style: text.labelSmall?.copyWith(color: context.colors.muted),
                ),
              ),
              CardNote(l.insights_cashBack_lede),
              for (final total in report.totals) ...[
                FigureLine(
                  label: l.insights_cashBack_earnedIn('${report.year}'),
                  figure: AmountText(total.thisYear),
                  strong: true,
                ),
                FigureLine(
                  label: l.insights_cashBack_earnedIn('${report.year - 1}'),
                  figure: AmountText(total.lastYear),
                ),
              ],
              const SizedBox(height: SpaceTokens.s2),
              for (final card in report.cards)
                InkWell(
                  onTap: () => openCard(context, card.accountId),
                  child: Padding(
                    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(card.name, style: text.titleSmall),
                              Text(
                                l.insights_cashBack_lastYearOf(
                                  context.money(card.lastYear),
                                  '${report.year - 1}',
                                ),
                                style: muted,
                              ),
                            ],
                          ),
                        ),
                        AmountText(card.thisYear),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}
