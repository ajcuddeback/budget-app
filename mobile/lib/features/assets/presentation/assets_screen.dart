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
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/sale.dart' show soldOf;
import 'package:budget_owl/features/assets/presentation/account_field.dart';
import 'package:budget_owl/features/assets/presentation/asset_sheet.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/holding_screen.dart' show showSaid;
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/features/assets/presentation/sale_sheets.dart';
import 'package:budget_owl/features/assets/presentation/vehicle_card.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Things you own — what the household owns that is not an account (assets.md, #180). A card for
/// each thing, in four groups; each says its value, where the value came from in words, and a
/// secured asset's debt. Every figure is the server's. A `VIEWER` sees every figure and no control.
class AssetsScreen extends ConsumerStatefulWidget {
  const AssetsScreen({this.tab, super.key});

  /// The old `tab` query parameter, still passed by the router. The screen has no tabs now (#180);
  /// an old link opens the whole list.
  final String? tab;

  @override
  ConsumerState<AssetsScreen> createState() => _AssetsScreenState();
}

class _AssetsScreenState extends ConsumerState<AssetsScreen> {
  String? _notice;
  AppError? _actionError;

  /// The groups the person folded or unfolded; any other starts by its size ([foldOver]).
  final Map<String, bool> _folds = {};
  final Map<String, GlobalKey> _groupKeys = {};

  bool _isOpen(AssetGroup group, int count) => _folds[group.id] ?? count <= foldOver;

  /// A type chip: unfold its group, then scroll it into view.
  void _jump(AssetGroup group) {
    setState(() => _folds[group.id] = true);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final target = _groupKeys[group.id]?.currentContext;
      if (target != null && target.mounted) {
        Scrollable.ensureVisible(target);
      }
    });
  }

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
    // What it is all worth, the server's figure; the header goes without it if it fails.
    final worth = ref.watch(netWorthProvider).data;
    final now = ref.watch(clockProvider)();
    final error = _actionError;
    // A home's card offers house prices once the index is on and downloaded (#173): asked only
    // where a writer has a home to offer it on.
    final homes = canWrite && (assets.data?.content.any((a) => a.kind == 'PROPERTY') ?? false);
    final houseIndex = homes ? ref.watch(housePriceIndexProvider).data : null;
    final indexReady = houseIndex != null && houseIndex.enabled && houseIndex.isLoaded;
    return Screen(
      title: l.assets_title,
      onRefresh: () {
        unawaited(ref.read(netWorthProvider.notifier).refresh());
        return ref.read(assetsProvider.notifier).refresh();
      },
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (worth != null)
            Lede(l.assets_worth(context.money(Money.fromWire(worth.assets, worth.currency)))),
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
              final held = [
                for (final group in assetGroups)
                  if (all.any((a) => a.kind == group.kind)) group,
              ];
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (everything.isEmpty)
                    Gutter(
                      child: MascotNote(
                        tone: MascotNoteTone.brand,
                        title: l.assets_empty_heading,
                        text: l.assets_empty_body,
                        actions: [
                          if (canWrite)
                            FilledButton(
                              onPressed: () => _open(all: everything),
                              child: Text(l.assets_addSomething),
                            ),
                        ],
                      ),
                    )
                  else ...[
                    if (canWrite)
                      Gutter(
                        child: Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: FilledButton(
                            onPressed: () => _open(all: everything),
                            child: Text(l.assets_addSomething),
                          ),
                        ),
                      ),
                    // Charts first (0.9.1): what it was all worth, each type's share, the metals.
                    if (held.length > 1) _JumpChips(groups: held, onJump: _jump),
                    _Overview(worth: worth, held: held, all: all),
                    if (all.any((a) => a.kind == 'PRECIOUS_METAL')) const MetalHistoryCard(),
                    for (final group in held) ...[
                      _GroupHeader(
                        key: _groupKeys.putIfAbsent(group.id, GlobalKey.new),
                        group: group,
                        count: all.where((a) => a.kind == group.kind).length,
                        subtotal: _subtotal(worth, group.kind),
                        currency: worth?.currency ?? base,
                        open: _isOpen(group, all.where((a) => a.kind == group.kind).length),
                        onToggle: () => setState(
                          () => _folds[group.id] = !_isOpen(
                            group,
                            all.where((a) => a.kind == group.kind).length,
                          ),
                        ),
                      ),
                      if (_isOpen(group, all.where((a) => a.kind == group.kind).length))
                        for (final asset in all)
                          if (asset.kind == group.kind)
                            _AssetCard(
                              asset: asset,
                              now: now,
                              otherCurrency: asset.currency != base,
                              canWrite: canWrite,
                              canSell: canSell,
                              canEstimate: asset.kind == 'VEHICLE' && asset.vehicle != null,
                              canFollow:
                                  asset.kind == 'PROPERTY' && !asset.followsIndex && indexReady,
                              onEdit: () => _open(asset: asset, all: everything),
                              onDelete: () => _delete(asset),
                              onSell: () => _sell(asset),
                              onEstimate: () => _carDetails(asset, estimate: true),
                              onFollow: () =>
                                  _open(asset: asset, all: everything, startFollowing: true),
                            ),
                    ],
                    // What has been sold, newest sale first (#103). Each keeps its history.
                    if (soldAll.isNotEmpty)
                      _SoldCard(
                        sold: soldOf(soldAll, null),
                        canWrite: canWrite,
                        hasValues: true,
                        accounts: ref.watch(accountsProvider).data ?? const [],
                        onUndo: _undoSale,
                      ),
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

/// One group per kind, in this order; only those with something in them are drawn (0.9.1). One
/// kind a group, so its subtotal is the server's own `assetsByKind` figure: nothing is added here.
typedef AssetGroup = ({String id, String kind, String Function(AppLocalizations l) heading});

final List<AssetGroup> assetGroups = [
  (id: 'homes', kind: 'PROPERTY', heading: (l) => l.assets_group_homes),
  (id: 'vehicles', kind: 'VEHICLE', heading: (l) => l.assets_group_vehicles),
  (id: 'metals', kind: 'PRECIOUS_METAL', heading: (l) => l.assets_group_metals),
  (id: 'investments', kind: 'INVESTMENT', heading: (l) => l.assets_group_investments),
  (id: 'other', kind: 'OTHER', heading: (l) => l.assets_group_other),
];

/// A group with more things than this starts folded, so a long run of metals is one line.
const int foldOver = 4;

/// The server's total for [kind], in the base currency; null until net worth is read.
String? _subtotal(NetWorth? worth, String kind) {
  if (worth == null) return null;
  for (final k in worth.byKind) {
    if (k.kind == kind) return k.total;
  }
  return null;
}

String _countText(AppLocalizations l, int count) =>
    count == 1 ? l.assets_group_countOne('$count') : l.assets_group_countOther('$count');

/// The type chips (0.9.1): one per group held, each unfolding its group and going there.
class _JumpChips extends StatelessWidget {
  const _JumpChips({required this.groups, required this.onJump});

  final List<AssetGroup> groups;
  final ValueChanged<AssetGroup> onJump;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    return Semantics(
      container: true,
      label: l.assets_jump_label,
      child: Padding(
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s4,
          SpaceTokens.s2,
          SpaceTokens.s4,
          SpaceTokens.s1,
        ),
        child: Wrap(
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          children: [
            for (final group in groups)
              ActionChip(
                key: ValueKey('jump-${group.id}'),
                avatar: BoIcon(kindIcon(group.kind), size: TypeScaleTokens.body, color: c.brand),
                label: Text(group.heading(l)),
                onPressed: () => onJump(group),
              ),
          ],
        ),
      ),
    );
  }
}

/// Value over time and By type (0.9.1): the server's month-end `trend` as a line (two points or
/// more), then each group's count and the server's subtotal.
class _Overview extends StatelessWidget {
  const _Overview({required this.worth, required this.held, required this.all});

  final NetWorth? worth;
  final List<AssetGroup> held;
  final List<Asset> all;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final locale = context.localeName;
    final w = worth;
    final trend = w?.trend ?? const <TrendPoint>[];
    String m(String wire) => context.money(Money.fromWire(wire, w?.currency ?? ''));
    return Column(
      key: const ValueKey('assets-overview'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (w != null && trend.length >= 2)
          PlanCard(
            title: l.assets_overTime_heading,
            children: [
              CardNote(l.assets_overTime_note),
              const SizedBox(height: SpaceTokens.s3),
              MonthsLineChart(
                key: const ValueKey('assets-over-time'),
                label: l.assets_overTime_heading,
                series: [
                  ChartSeries(
                    id: 'assets-over-time',
                    name: l.assets_overTime_line,
                    said: l.assets_overTime_said(
                      m(trend.first.assets),
                      monthText(trend.first.month, locale),
                      m(trend.last.assets),
                      monthText(trend.last.month, locale),
                    ),
                    points: [for (final p in trend) ChartPoint(p.month, p.assets)],
                    compared: false,
                    color: c.chart1,
                  ),
                ],
                scale: ChartScale.fit,
                showKey: false,
                yFormat: m,
              ),
            ],
          ),
        PlanCard(
          key: const ValueKey('assets-by-type'),
          title: l.assets_byType_heading,
          children: [
            for (final group in held)
              Container(
                padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                decoration: BoxDecoration(
                  border: group == held.last ? null : Border(bottom: BorderSide(color: c.line)),
                ),
                child: Row(
                  children: [
                    BoIcon(kindIcon(group.kind), size: TypeScaleTokens.heading, color: c.brand),
                    const SizedBox(width: SpaceTokens.s3),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(group.heading(l), style: text.titleSmall),
                          Text(
                            _countText(l, all.where((a) => a.kind == group.kind).length),
                            style: text.bodySmall?.copyWith(color: c.ink2),
                          ),
                        ],
                      ),
                    ),
                    if (_subtotal(w, group.kind) case final total?)
                      AmountText(Money.fromWire(total, w!.currency)),
                  ],
                ),
              ),
          ],
        ),
      ],
    );
  }
}

/// A group's heading, which is its fold: its name, how many, and the server's subtotal.
class _GroupHeader extends StatelessWidget {
  const _GroupHeader({
    required this.group,
    required this.count,
    required this.subtotal,
    required this.currency,
    required this.open,
    required this.onToggle,
    super.key,
  });

  final AssetGroup group;
  final String currency;
  final int count;
  final String? subtotal;
  final bool open;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s1,
      ),
      child: Semantics(
        header: true,
        button: true,
        expanded: open,
        child: InkWell(
          key: ValueKey('group-${group.id}'),
          borderRadius: BorderRadius.circular(RadiusTokens.md),
          onTap: onToggle,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: SizeTokens.touch),
            child: Padding(
              padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
              child: Row(
                children: [
                  Icon(open ? Icons.expand_more : Icons.chevron_right, color: c.ink2),
                  const SizedBox(width: SpaceTokens.s2),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(group.heading(l), style: text.titleLarge),
                        Text(_countText(l, count), style: text.bodySmall?.copyWith(color: c.ink2)),
                      ],
                    ),
                  ),
                  if (subtotal case final total?)
                    AmountText(Money.fromWire(total, currency), style: text.titleMedium),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Each kind's icon, from `design/icons/`, as on the web.
BoIcons kindIcon(String kind) => switch (kind) {
  'PROPERTY' => BoIcons.house,
  'VEHICLE' => BoIcons.car,
  'PRECIOUS_METAL' => BoIcons.coins,
  'INVESTMENT' => BoIcons.chart,
  _ => BoIcons.gem,
};

/// An asset's own page: a metal's Buy and sell, an investment's Holdings, anything else's values.
String assetPage(Asset asset) {
  final id = Uri.encodeComponent(asset.id);
  if (asset.metal != null) return '/more/assets/$id/entries';
  if (asset.isInvestment) return '/more/assets/$id/holdings';
  return '/more/assets/$id/values';
}

/// One thing owned (#180): its icon, its name (the way to its own page), what it is, where the
/// value came from in words, the server's value, and a secured asset's debt lines. A writer's
/// actions under them; a `VIEWER` reads all of it and has none.
class _AssetCard extends StatelessWidget {
  const _AssetCard({
    required this.asset,
    required this.now,
    required this.otherCurrency,
    required this.canWrite,
    required this.canSell,
    required this.canEstimate,
    required this.canFollow,
    required this.onEdit,
    required this.onDelete,
    required this.onSell,
    required this.onEstimate,
    required this.onFollow,
  });

  final Asset asset;
  final DateTime now;
  final bool otherCurrency;
  final bool canWrite;

  /// The server has Sell (#103): a metal is sold from its holding, any other asset here.
  final bool canSell;
  final bool canEstimate;
  final bool canFollow;
  final VoidCallback onEdit;
  final VoidCallback onDelete;
  final VoidCallback onSell;
  final VoidCallback onEstimate;
  final VoidCallback onFollow;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final small = text.bodySmall?.copyWith(color: c.ink2);
    final source = sourceLine(context, asset, now);
    final debt = debtLines(l, asset);
    final value = asset.value;
    Widget action(String label, VoidCallback onPressed, {bool primary = false}) {
      final child = Semantics(
        label: '$label, ${asset.name}',
        excludeSemantics: true,
        child: Text(label),
      );
      return primary
          ? OutlinedButton(onPressed: onPressed, child: child)
          : TextButton(onPressed: onPressed, child: child);
    }

    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Card(
        key: ValueKey('asset-${asset.id}'),
        margin: EdgeInsetsDirectional.zero,
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s1,
            children: [
              Row(
                children: [
                  Container(
                    width: SizeTokens.avatarMd,
                    height: SizeTokens.avatarMd,
                    decoration: BoxDecoration(
                      color: c.brandSoft,
                      borderRadius: BorderRadius.circular(RadiusTokens.sm),
                    ),
                    alignment: Alignment.center,
                    child: BoIcon(
                      kindIcon(asset.kind),
                      size: TypeScaleTokens.heading,
                      color: c.brand,
                    ),
                  ),
                  const SizedBox(width: SpaceTokens.s3),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Semantics(
                          header: true,
                          link: true,
                          child: InkWell(
                            key: ValueKey('open-${asset.kind}-${asset.id}'),
                            onTap: () => context.go(assetPage(asset)),
                            child: ConstrainedBox(
                              constraints: const BoxConstraints(minHeight: SizeTokens.touch),
                              child: Align(
                                alignment: AlignmentDirectional.centerStart,
                                widthFactor: 1,
                                child: Text(
                                  asset.name,
                                  style: text.titleMedium?.copyWith(
                                    decoration: TextDecoration.underline,
                                    decorationColor: c.line,
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                        Text(metaLine(l, asset), style: small),
                      ],
                    ),
                  ),
                ],
              ),
              Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s1,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  if (source.estimate)
                    StatusChip(tone: ChipTone.warning, label: l.assets_chip_estimate),
                  Text(source.text, key: const ValueKey('source'), style: small),
                ],
              ),
              for (final note in sourceNotes(context, asset)) Text(note, style: small),
              if (value == null)
                Text(l.assets_noValueShort, style: text.bodyMedium?.copyWith(color: c.ink2))
              else
                AmountText(Money.fromWire(value, asset.currency), style: text.headlineMedium),
              if (otherCurrency) Text(l.assets_notInTotal(asset.currency), style: small),
              if (debt != null) ...[
                Container(
                  decoration: BoxDecoration(
                    border: Border(top: BorderSide(color: c.line)),
                  ),
                  child: FigureLine(
                    label: debt.owedLabel,
                    figure: debt.owed == null ? const SizedBox.shrink() : AmountText(debt.owed!),
                  ),
                ),
                if (debt.outright case final yours?)
                  FigureLine(
                    label: l.assets_debt_outright,
                    figure: AmountText(yours),
                    strong: true,
                  ),
                if (debt.why case final why?) Text(why, style: small),
              ],
              if (canWrite)
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  children: [
                    action(l.assets_action_update, onEdit, primary: true),
                    if (canEstimate) action(l.assets_action_estimate, onEstimate),
                    if (canFollow) action(l.assets_action_follow, onFollow),
                    // A metal is sold from its holding's page; anything else is sold whole here.
                    if (asset.metal != null)
                      action(l.assets_action_sold, () => context.go(assetPage(asset)))
                    else if (canSell)
                      action(l.assets_action_sold, onSell),
                    action(l.common_delete, onDelete),
                  ],
                ),
            ],
          ),
        ),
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
              border: Border(bottom: BorderSide(color: context.colors.line)),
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
