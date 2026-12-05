import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/metal_fold.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/presentation/asset_sheet.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/features/assets/presentation/metal_swatch.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Assets — what the household owns that is not an account (assets.md). Grouped by kind; each
/// row states its value, where the value came from, and a secured asset's equity. Every figure is
/// the server's. A `VIEWER` sees every figure and no control.
class AssetsScreen extends ConsumerStatefulWidget {
  const AssetsScreen({super.key});

  @override
  ConsumerState<AssetsScreen> createState() => _AssetsScreenState();
}

class _AssetsScreenState extends ConsumerState<AssetsScreen> {
  String? _notice;
  AppError? _actionError;

  Future<void> _open({required List<Asset> all, Asset? asset}) async {
    if (!canWriteNowFrom(ref)) {
      setState(() => _actionError = const AppError.offline());
      return;
    }
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(
      context,
      AssetSheet(
        asset: asset,
        debts: ref.read(debtsProvider).data?.debts ?? const [],
        takenDebtIds: {
          for (final a in all)
            if (a.debtId != null && a.id != asset?.id) a.debtId!,
        },
        baseCurrency: ref.read(signedInProvider)?.membership?.baseCurrency ?? '',
        livePrices: ref.read(livePricesProvider).data ?? false,
      ),
    );
    if (said != null && mounted) setState(() => _notice = said);
  }

  Future<void> _delete(Asset asset) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.assets_delete_heading,
      message: l.assets_delete_message(asset.name),
      action: l.assets_delete_confirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    try {
      await ref.read(assetsWriterProvider).delete(asset);
      if (mounted) setState(() => _notice = l.assets_deleted(asset.name));
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final base = ref.watch(signedInProvider)?.membership?.baseCurrency ?? '';
    final assets = ref.watch(assetsProvider);
    ref
      ..watch(debtsProvider)
      ..watch(livePricesProvider);
    final now = ref.watch(clockProvider)();
    final error = _actionError;
    return Screen(
      title: l.assets_title,
      onRefresh: () => ref.read(assetsProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.assets_lede),
          Gutter(
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: OutlinedButton(
                onPressed: () => context.go('/more/net-worth'),
                child: Text(l.assets_seeNetWorth),
              ),
            ),
          ),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: writeErrorText(context, ref.watch(reachabilityProvider), error),
              ),
            ),
          SnapshotView<AssetPage>(
            snapshot: assets,
            onRetry: () => unawaited(ref.read(assetsProvider.notifier).refresh()),
            builder: (context, page, stale) {
              final all = page.content;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (all.isEmpty)
                    PlanCard(
                      title: l.assets_empty_heading,
                      children: [
                        Sentence(l.assets_empty_body),
                        const SizedBox(height: SpaceTokens.s3),
                        if (canWrite)
                          Align(
                            alignment: AlignmentDirectional.centerStart,
                            child: FilledButton(
                              onPressed: () => _open(all: all),
                              child: Text(l.assets_add),
                            ),
                          ),
                      ],
                    )
                  else ...[
                    if (canWrite)
                      Gutter(
                        child: Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: FilledButton(
                            onPressed: () => _open(all: all),
                            child: Text(l.assets_add),
                          ),
                        ),
                      ),
                    for (final kind in assetKinds)
                      if (all.any((a) => a.kind == kind)) ...[
                        // Metals over time leads the Precious metals part, so it is not a scroll
                        // past every holding away (#100).
                        if (kind == 'PRECIOUS_METAL') const MetalHistoryCard(),
                        PlanCard(
                          title: kindLabel(l, kind),
                          children: [
                            // Precious metals are split per metal, only the metals held.
                            for (final group
                                in kind == 'PRECIOUS_METAL'
                                    ? [
                                        for (final metal in metals)
                                          if (all.any((a) => a.kind == kind && a.metal == metal))
                                            (
                                              metal: metal,
                                              assets: all
                                                  .where((a) => a.kind == kind && a.metal == metal)
                                                  .toList(),
                                            ),
                                      ]
                                    : [
                                        (
                                          metal: null,
                                          assets: all.where((a) => a.kind == kind).toList(),
                                        ),
                                      ]) ...[
                              if (group.metal != null)
                                _MetalHeading(
                                  metal: group.metal!,
                                  count: group.assets.length,
                                  total: _baseTotal(group.assets, base),
                                  open: ref.watch(metalFoldProvider).contains(group.metal),
                                  onToggle: () => unawaited(
                                    ref.read(metalFoldProvider.notifier).toggle(group.metal!),
                                  ),
                                ),
                              if (group.metal == null ||
                                  ref.watch(metalFoldProvider).contains(group.metal))
                                for (final asset in group.assets)
                                  _AssetRow(
                                    asset: asset,
                                    now: now,
                                    otherCurrency: asset.currency != base,
                                    canWrite: canWrite,
                                    onEdit: () => _open(asset: asset, all: all),
                                    onDelete: () => _delete(asset),
                                  ),
                            ],
                          ],
                        ),
                      ],
                    Gutter(child: CardNote(l.assets_notSpendable)),
                  ],
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

/// The sum of the values held in the household's currency; null when there is none to add.
Money? _baseTotal(List<Asset> assets, String base) {
  final values = [
    for (final a in assets)
      if (a.currency == base && a.value != null) parseWireAmount(a.value!),
  ];
  if (values.isEmpty) return null;
  return Money(values.fold(Decimal.zero, (sum, v) => sum + v), base);
}

/// A metal's disclosure row above its holdings: swatch, name, how many holdings, and what they are
/// worth together. The whole row is the control (at least 48 dp), and it says whether it is open.
class _MetalHeading extends StatelessWidget {
  const _MetalHeading({
    required this.metal,
    required this.count,
    required this.total,
    required this.open,
    required this.onToggle,
  });

  final String metal;
  final int count;
  final Money? total;
  final bool open;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final name = metalLabel(l, metal);
    final holdings = count == 1 ? l.assets_metals_holdingOne : l.assets_metals_holdings('$count');
    final said = [
      if (open) l.assets_metals_hide(name) else l.assets_metals_show(name),
      holdings,
      if (total != null) context.money(total!),
    ].join(', ');
    return Semantics(
      button: true,
      expanded: open,
      label: said,
      onTap: onToggle,
      excludeSemantics: true,
      child: InkWell(
        onTap: onToggle,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
            child: Row(
              children: [
                MetalSwatch(metal: metal),
                const SizedBox(width: SpaceTokens.s2),
                Expanded(
                  child: Wrap(
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: SpaceTokens.s2,
                    children: [
                      Text(name, style: text.titleSmall),
                      Text(holdings, style: text.bodyMedium?.copyWith(color: c.muted)),
                    ],
                  ),
                ),
                if (total != null) ...[const SizedBox(width: SpaceTokens.s2), AmountText(total!)],
                const SizedBox(width: SpaceTokens.s1),
                Icon(open ? Icons.expand_less : Icons.expand_more, color: c.muted),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _AssetRow extends StatelessWidget {
  const _AssetRow({
    required this.asset,
    required this.now,
    required this.otherCurrency,
    required this.canWrite,
    required this.onEdit,
    required this.onDelete,
  });

  final Asset asset;
  final DateTime now;
  final bool otherCurrency;
  final bool canWrite;
  final VoidCallback onEdit;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final holding = holdingText(context, asset);
    final equity = equityText(context, asset);
    final value = asset.value;
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          FigureLine(
            label: asset.name,
            strong: true,
            figure: value == null
                ? Text(l.assets_noValueShort, style: text.bodyMedium)
                : AmountText(Money.fromWire(value, asset.currency)),
          ),
          if (holding != null) CardNote(holding),
          CardNote(valueSource(context, asset, now)),
          if (equity != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(equity),
            ),
          if (otherCurrency) CardNote(l.assets_notInTotal(asset.currency)),
          if (canWrite || asset.metal != null)
            Wrap(
              spacing: SpaceTokens.s2,
              children: [
                // A metal's Bought and Sold entries, readable by a VIEWER too.
                if (asset.metal != null)
                  TextButton(
                    onPressed: () =>
                        context.go('/more/assets/${Uri.encodeComponent(asset.id)}/entries'),
                    child: Semantics(
                      label: l.assets_entries_linkFor(asset.name),
                      excludeSemantics: true,
                      child: Text(l.assets_entries_link),
                    ),
                  ),
                if (canWrite) ...[
                  TextButton(
                    onPressed: onEdit,
                    child: Semantics(
                      label: '${l.common_edit} ${asset.name}',
                      excludeSemantics: true,
                      child: Text(l.common_edit),
                    ),
                  ),
                  TextButton(
                    onPressed: onDelete,
                    child: Semantics(
                      label: '${l.common_delete} ${asset.name}',
                      excludeSemantics: true,
                      child: Text(l.common_delete),
                    ),
                  ),
                ],
              ],
            ),
        ],
      ),
    );
  }
}
