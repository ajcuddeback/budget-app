import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/assets/data/asset_values_repository.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/metal_fold.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart' show MetalRange;
import 'package:budget_owl/features/assets/domain/sale.dart' show soldOf;
import 'package:budget_owl/features/assets/presentation/account_field.dart';
import 'package:budget_owl/features/assets/presentation/asset_sheet.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/holding_screen.dart' show showSaid;
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/features/assets/presentation/metal_swatch.dart';
import 'package:budget_owl/features/assets/presentation/sale_sheets.dart';
import 'package:budget_owl/features/assets/presentation/value_history_card.dart';
import 'package:budget_owl/features/assets/presentation/vehicle_card.dart';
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
  const AssetsScreen({this.tab, super.key});

  /// The `tab` query parameter as written: possibly absent, possibly nonsense.
  final String? tab;

  @override
  ConsumerState<AssetsScreen> createState() => _AssetsScreenState();
}

class _AssetsScreenState extends ConsumerState<AssetsScreen> {
  String? _notice;
  AppError? _actionError;

  Future<void> _open({required List<Asset> all, Asset? asset, bool startFollowing = false}) async {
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
        // What you paid, and From which account, only where the server has them (#103).
        paidFields: ref.read(serverHasSaleProvider),
        startFollowing: startFollowing,
        onCarDetails: asset != null && asset.vehicle != null && !asset.sold
            ? () => unawaited(_carDetails(asset))
            : null,
      ),
    );
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// A car's details sheet (#173): from its row's way in, with the estimate ticked, or from Edit.
  Future<void> _carDetails(Asset asset, {bool estimate = false}) async {
    if (!canWriteNowFrom(ref)) {
      setState(() => _actionError = const AppError.offline());
      return;
    }
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(context, VehicleSheet(asset: asset, startEstimating: estimate));
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// **Sell** a home, vehicle or other asset whole (#103). A metal is sold from its holding.
  Future<void> _sell(Asset asset) async {
    if (!canWriteNowFrom(ref)) {
      setState(() => _actionError = const AppError.offline());
      return;
    }
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(context, SellSheet(asset: asset));
    if (said != null && mounted) showSaid(context, said);
  }

  /// **Undo** a whole sale: the asset comes back and, if the sale put money in an account, only that
  /// money leaves it. Asks first and says which; the server refuses a deposit the bank has matched.
  Future<void> _undoSale(Asset asset) async {
    if (!canWriteNowFrom(ref)) {
      setState(() => _actionError = const AppError.offline());
      return;
    }
    final l = context.l10n;
    final account = accountNamed(ref.read(accountsProvider).data ?? const [], asset.soldAccountId);
    final amount = asset.soldAmount;
    final moved = asset.soldTransactionId != null && amount != null;
    final confirmed = await confirmAction(
      context,
      heading: l.assets_sell_undoHeading,
      message: moved
          ? l.assets_sell_undoInto(
              asset.name,
              context.money(Money.fromWire(amount, asset.currency)),
              account?.name ?? l.assets_history2_accountUnknown,
            )
          : l.assets_sell_undoAlone(asset.name),
      action: l.assets_sell_undo,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    try {
      await ref.read(assetsWriterProvider).undoSale(asset.id);
      if (mounted) showSaid(context, l.assets_sell_undone(asset.name));
    } on AppError catch (error) {
      if (error.status == 409 || error.status == 404) {
        ref.read(dataRevisionProvider.notifier).bump();
      }
      if (mounted) setState(() => _actionError = error);
    }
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
    // The accounts name a sale's account; the release notes say whether the server can sell (#103).
    final canSell = ref.watch(serverHasSaleProvider);
    ref
      ..watch(debtsProvider)
      ..watch(livePricesProvider)
      ..watch(accountsProvider);
    final now = ref.watch(clockProvider)();
    final error = _actionError;
    // A home's row offers house prices once the index is on and downloaded (#173): asked only
    // where a writer has a home to offer it on.
    final homes = canWrite && (assets.data?.content.any((a) => a.kind == 'PROPERTY') ?? false);
    final houseIndex = homes ? ref.watch(housePriceIndexProvider).data : null;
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
              final everything = page.content;
              // A sold asset has left the active list: it is under Sold, and worth nothing (#103).
              final all = [
                for (final a in everything)
                  if (!a.sold) a,
              ];
              final soldAll = [
                for (final a in everything)
                  if (a.sold) a,
              ];
              final kinds = heldKinds(everything);
              // The URL first, then the tab last chosen, else the first kind held; a kind not held
              // (a stale link) is the first too.
              final wanted = assetTabKindNamed(widget.tab) ?? ref.watch(assetsTabProvider);
              final selected = kinds.contains(wanted) ? wanted! : (kinds.firstOrNull ?? '');
              // A server a release behind has no value routes: no link to a page that is not there.
              final valuesGone =
                  selected.isEmpty ||
                  selected == 'PRECIOUS_METAL' ||
                  valuesUnsupported(
                    ref.watch(kindValueHistoryProvider((kind: selected, range: MetalRange.month))),
                  );
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (everything.isEmpty)
                    PlanCard(
                      title: l.assets_empty_heading,
                      children: [
                        Sentence(l.assets_empty_body),
                        const SizedBox(height: SpaceTokens.s3),
                        if (canWrite)
                          Align(
                            alignment: AlignmentDirectional.centerStart,
                            child: FilledButton(
                              onPressed: () => _open(all: everything),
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
                            onPressed: () => _open(all: everything),
                            child: Text(l.assets_add),
                          ),
                        ),
                      ),
                    if (kinds.length > 1)
                      _AssetsTabBar(
                        kinds: kinds,
                        selected: selected,
                        onSelect: (kind) {
                          ref.read(assetsTabProvider.notifier).kind = kind;
                          context.go('/more/assets?tab=${assetTabName(kind)}');
                        },
                      ),
                    for (final kind in kinds)
                      if (kind == selected) ...[
                        if (all.any((a) => a.kind == kind)) ...[
                          _KindTotal(
                            kind: kind,
                            total: _baseTotal([
                              for (final a in all)
                                if (a.kind == kind) a,
                            ], base),
                          ),
                          // The chart comes before the holdings, so it is not a scroll past every
                          // one of them away (#100, #101).
                          if (kind == 'PRECIOUS_METAL')
                            const MetalHistoryCard()
                          else
                            ValueHistoryCard(kind: kind),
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
                                                    .where(
                                                      (a) => a.kind == kind && a.metal == metal,
                                                    )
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
                                      canSell: canSell,
                                      hasValues: asset.kind != 'PRECIOUS_METAL' && !valuesGone,
                                      onEdit: () => _open(asset: asset, all: everything),
                                      onDelete: () => _delete(asset),
                                      onSell: () => _sell(asset),
                                      prompt: canWrite
                                          ? estimatePrompt(context, asset, houseIndex)
                                          : null,
                                      onPrompt: () => asset.kind == 'VEHICLE'
                                          ? _carDetails(asset, estimate: true)
                                          : _open(
                                              asset: asset,
                                              all: everything,
                                              startFollowing: true,
                                            ),
                                    ),
                              ],
                            ],
                          ),
                        ],
                        // What has been sold, newest sale first (#103). Each keeps its history.
                        if (soldAll.any((a) => a.kind == kind))
                          _SoldCard(
                            sold: soldOf(soldAll, kind),
                            canWrite: canWrite,
                            hasValues: !valuesGone,
                            accounts: ref.watch(accountsProvider).data ?? const [],
                            onUndo: _undoSale,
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
    required this.canSell,
    required this.hasValues,
    required this.onEdit,
    required this.onDelete,
    required this.onSell,
    this.prompt,
    this.onPrompt,
  });

  final Asset asset;
  final DateTime now;
  final bool otherCurrency;
  final bool canWrite;

  /// The server has Sell (#103): a metal links to its holding, any other asset offers Sell.
  final bool canSell;

  /// Whether to link this asset's Value history: not a metal, and the server has the routes.
  final bool hasValues;
  final VoidCallback onEdit;
  final VoidCallback onDelete;
  final VoidCallback onSell;

  /// A way in to an estimate that is available and off (#173); null for none.
  final String? prompt;
  final VoidCallback? onPrompt;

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
          for (final line in sourceLines(context, asset, now)) CardNote(line),
          if (homeIndexText(context, asset) case final index?) CardNote(index),
          if (prompt case final said?)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: onPrompt,
                child: Semantics(
                  label: '$said, ${asset.name}',
                  excludeSemantics: true,
                  child: Text(said),
                ),
              ),
            ),
          if (equity != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(equity),
            ),
          if (otherCurrency) CardNote(l.assets_notInTotal(asset.currency)),
          if (canWrite || asset.metal != null || hasValues || asset.isInvestment)
            Wrap(
              spacing: SpaceTokens.s2,
              children: [
                // An investment's holdings (#99), readable by a VIEWER too.
                if (asset.isInvestment)
                  TextButton(
                    onPressed: () =>
                        context.go('/more/assets/${Uri.encodeComponent(asset.id)}/holdings'),
                    child: Semantics(
                      label: l.assets_phone_holdingsFor(asset.name),
                      excludeSemantics: true,
                      child: Text(l.assets_invest_link),
                    ),
                  ),
                // A metal's holding: Sell, Add more and History (Bought and sold on an older server),
                // readable by a VIEWER too.
                if (asset.metal != null)
                  TextButton(
                    onPressed: () =>
                        context.go('/more/assets/${Uri.encodeComponent(asset.id)}/entries'),
                    child: Semantics(
                      label: canSell
                          ? l.assets_phone_holdingFor(asset.name)
                          : l.assets_entries_linkFor(asset.name),
                      excludeSemantics: true,
                      child: Text(canSell ? l.assets_history2_link : l.assets_entries_link),
                    ),
                  ),
                // Any other asset is sold whole.
                if (canWrite && canSell && asset.metal == null)
                  TextButton(
                    onPressed: onSell,
                    child: Semantics(
                      label: l.assets_sell_title(asset.name),
                      excludeSemantics: true,
                      child: Text(l.assets_sell_action),
                    ),
                  ),
                // A home's, vehicle's or other asset's dated values, readable by a VIEWER too.
                if (hasValues)
                  TextButton(
                    onPressed: () =>
                        context.go('/more/assets/${Uri.encodeComponent(asset.id)}/values'),
                    child: Semantics(
                      label: l.assets_values_linkFor(asset.name),
                      excludeSemantics: true,
                      child: Text(l.assets_values_link),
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

/// The **Sold** section of a kind's tab (#103): what was sold, when, for how much and into which
/// account, with **Undo** for a non-metal. A metal holding sold to nothing is here too (its sales,
/// and their Undo, are entries on its page). The amount is the server's.
///
/// The asset's **name** is the way to its history (#105): a metal's *Buy and sell* page, or a home's
/// Value history. A row with a button for each had two similar actions; now it has one, Undo.
class _SoldCard extends StatelessWidget {
  const _SoldCard({
    required this.sold,
    required this.canWrite,
    required this.hasValues,
    required this.accounts,
    required this.onUndo,
  });

  final List<Asset> sold;
  final bool canWrite;

  /// The server has the value routes, so a non-metal's name can open its Value history.
  final bool hasValues;
  final List<Account> accounts;
  final ValueChanged<Asset> onUndo;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return PlanCard(
      title: l.assets_sell_listHeading,
      children: [
        for (final asset in sold)
          Container(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
            decoration: BoxDecoration(
              border: Border(bottom: BorderSide(color: context.colors.divider)),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _SoldName(asset: asset, linked: asset.metal != null || hasValues),
                CardNote(_soldLine(context, asset)),
                if (asset.soldAmount != null)
                  CardNote(
                    asset.soldTransactionId == null
                        ? l.assets_history2_noAccount
                        : l.assets_history2_into(
                            accountNamed(accounts, asset.soldAccountId)?.name ??
                                l.assets_history2_accountUnknown,
                          ),
                  ),
                if (asset.metal == null && canWrite)
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: TextButton(
                      onPressed: () => onUndo(asset),
                      child: Semantics(
                        label: l.assets_phone_undoSaleFor(asset.name),
                        excludeSemantics: true,
                        child: Text(l.assets_sell_undo),
                      ),
                    ),
                  ),
              ],
            ),
          ),
      ],
    );
  }

  /// *Sold 5 Dec 2026 for $410,000.00*, *Sold 5 Dec 2026*, or *Sold out* (a holding that ran to
  /// nothing before sales were recorded has no day).
  String _soldLine(BuildContext context, Asset asset) {
    final l = context.l10n;
    final on = asset.soldOn;
    if (on == null) return l.assets_sell_soldNoDate;
    final day = context.date(CalendarDate.parse(on));
    final amount = asset.soldAmount;
    return amount == null
        ? l.assets_sell_soldOnly(day)
        : l.assets_sell_soldOn(day, context.money(Money.fromWire(amount, asset.currency)));
  }
}

/// A sold asset's name, as a link to its history (#105): *Buy and sell* for a metal, *Value history*
/// for anything else. A button with an accessible name that says where it goes, and a target as tall
/// as any other.
class _SoldName extends StatelessWidget {
  const _SoldName({required this.asset, required this.linked});

  final Asset asset;
  final bool linked;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final style = Theme.of(context).textTheme.titleSmall;
    if (!linked) return Text(asset.name, style: style);
    final metal = asset.metal != null;
    final id = Uri.encodeComponent(asset.id);
    return Align(
      alignment: AlignmentDirectional.centerStart,
      child: TextButton(
        onPressed: () => context.go('/more/assets/$id/${metal ? 'entries' : 'values'}'),
        style: TextButton.styleFrom(
          padding: EdgeInsets.zero,
          alignment: AlignmentDirectional.centerStart,
        ),
        child: Semantics(
          label: metal
              ? l.assets_phone_holdingFor(asset.name)
              : l.assets_values_linkFor(asset.name),
          excludeSemantics: true,
          child: Text(asset.name, style: style?.copyWith(decoration: TextDecoration.underline)),
        ),
      ),
    );
  }
}

/// The kind's total in the household's currency, above its chart and its assets. Only values in that
/// currency are added (an asset in another is noted on its own row and never converted, ADR-0022).
class _KindTotal extends StatelessWidget {
  const _KindTotal({required this.kind, required this.total});

  final String kind;
  final Money? total;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final amount = total;
    return PlanCard(
      title: l.assets_tabs_total,
      children: [
        if (amount == null)
          Text(l.assets_noValueShort, style: text.headlineSmall)
        else
          Semantics(
            container: true,
            label: l.assets_tabs_totalSaid(kindLabel(l, kind), context.money(amount)),
            excludeSemantics: true,
            // Starts where the label does, in either direction; the figure reads left to right.
            child: Align(
              alignment: AlignmentDirectional.centerStart,
              child: Text(
                context.money(amount),
                style: text.headlineSmall,
                textDirection: context.amountDirection,
              ),
            ),
          ),
      ],
    );
  }
}

/// A Material tab bar with no `TabBarView`: the panel is the page's own scroll, as on the debt page.
/// Scrollable, so a long label or a large text scale never squeezes one off screen; the indicator
/// underlines the selected tab, so it is not marked by colour alone. Each tab is 48 dp tall.
class _AssetsTabBar extends StatefulWidget {
  const _AssetsTabBar({required this.kinds, required this.selected, required this.onSelect});

  final List<String> kinds;
  final String selected;
  final ValueChanged<String> onSelect;

  @override
  State<_AssetsTabBar> createState() => _AssetsTabBarState();
}

class _AssetsTabBarState extends State<_AssetsTabBar> with SingleTickerProviderStateMixin {
  late TabController _controller = _make();

  TabController _make() => TabController(
    length: widget.kinds.length,
    vsync: this,
    initialIndex: widget.kinds.indexOf(widget.selected).clamp(0, widget.kinds.length - 1),
  );

  @override
  void didUpdateWidget(_AssetsTabBar old) {
    super.didUpdateWidget(old);
    if (old.kinds.length != widget.kinds.length) {
      _controller.dispose();
      _controller = _make();
    } else {
      final at = widget.kinds.indexOf(widget.selected);
      if (at != -1 && at != _controller.index) _controller.index = at;
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final l = context.l10n;
    return Semantics(
      container: true,
      label: l.assets_tabs_label,
      child: DecoratedBox(
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: c.divider)),
        ),
        child: TabBar(
          controller: _controller,
          isScrollable: true,
          tabAlignment: TabAlignment.start,
          labelColor: c.text,
          unselectedLabelColor: c.muted,
          indicatorColor: c.accentText,
          indicatorWeight: 3,
          dividerColor: c.divider,
          labelStyle: Theme.of(context).textTheme.titleSmall,
          unselectedLabelStyle: Theme.of(context).textTheme.titleSmall,
          onTap: (index) => widget.onSelect(widget.kinds[index]),
          tabs: [
            for (final kind in widget.kinds)
              // The tab's own semantics carry its label, selected state and place (2 of 4).
              Tab(height: 48, text: tabLabel(l, kind)),
          ],
        ),
      ),
    );
  }
}
