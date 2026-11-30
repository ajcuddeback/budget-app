import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Net worth (assets.md): the figure, its three parts, the assets by kind, what another currency
/// leaves out, and what the assets were worth at each month end — as rows, the figures the web's
/// chart draws. Every figure is the server's; nothing here adds anything up.
class NetWorthScreen extends ConsumerWidget {
  const NetWorthScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final worth = ref.watch(netWorthProvider);
    return Screen(
      title: l.netWorth_title,
      onRefresh: () => ref.read(netWorthProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.netWorth_lede),
          Gutter(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: OutlinedButton(
                onPressed: () => context.go('/more/assets'),
                child: Text(l.netWorth_seeAssets),
              ),
            ),
          ),
          SnapshotView<NetWorth>(
            snapshot: worth,
            onRetry: () => unawaited(ref.read(netWorthProvider.notifier).refresh()),
            builder: (context, w, stale) {
              Money m(String wire, [String? currency]) =>
                  Money.fromWire(wire, currency ?? w.currency);
              final headline = Theme.of(context).textTheme.headlineMedium;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  PlanCard(
                    title: l.netWorth_headlineLabel,
                    children: [
                      AmountText(m(w.netWorth), style: headline, negativeIsBad: true),
                      const SizedBox(height: SpaceTokens.s2),
                      FigureLine(label: l.netWorth_assets, figure: AmountText(m(w.assets))),
                      FigureLine(label: l.netWorth_accounts, figure: AmountText(m(w.accounts))),
                      FigureLine(label: l.netWorth_debts, figure: AmountText(m(w.debts))),
                      CardNote(l.netWorth_countedOnce),
                    ],
                  ),
                  if (w.byKind.isNotEmpty)
                    PlanCard(
                      title: l.netWorth_byKind,
                      children: [
                        for (final k in w.byKind)
                          FigureLine(
                            label: kindLabel(l, k.kind),
                            strong: true,
                            figure: AmountText(m(k.total)),
                          ),
                      ],
                    ),
                  if (w.notInTotal.isNotEmpty)
                    PlanCard(
                      title: l.netWorth_notInTotal,
                      children: [
                        CardNote(l.netWorth_notInTotalBody(w.currency)),
                        for (final n in w.notInTotal)
                          FigureLine(
                            label: n.name,
                            strong: true,
                            figure: AmountText(m(n.amount, n.currency)),
                          ),
                      ],
                    ),
                  PlanCard(
                    title: l.netWorth_trend_heading,
                    children: [
                      CardNote(l.netWorth_trend_body),
                      if (w.trend.length < 2)
                        CardNote(l.netWorth_trend_notYet)
                      else
                        for (final p in w.trend)
                          Container(
                            decoration: BoxDecoration(
                              border: Border(bottom: BorderSide(color: context.colors.divider)),
                            ),
                            child: FigureLine(
                              label: monthText(p.month, context.localeName),
                              figure: AmountText(m(p.assets)),
                            ),
                          ),
                    ],
                  ),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}
