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
import 'package:budget_owl/shared/widgets/owl_note.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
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
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (everything.isEmpty)
                    Gutter(
                      child: OwlNote(
                        tone: OwlNoteTone.brand,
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
                    for (final group in assetGroups)
                      if (all.any((a) => group.kinds.contains(a.kind))) ...[
                        _GroupTitle(group.heading(l)),
                        for (final asset in all)
                          if (group.kinds.contains(asset.kind))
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
                        if (group.kinds.contains('PRECIOUS_METAL')) const MetalHistoryCard(),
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

/// The four groups, in this order; only those with something in them are drawn (#180).
typedef AssetGroup = ({String Function(AppLocalizations l) heading, List<String> kinds});

final List<AssetGroup> assetGroups = [
  (heading: (l) => l.assets_group_homeAndVehicles, kinds: const ['PROPERTY', 'VEHICLE']),
  (heading: (l) => l.assets_group_metals, kinds: const ['PRECIOUS_METAL']),
  (heading: (l) => l.assets_group_investments, kinds: const ['INVESTMENT']),
  (heading: (l) => l.assets_group_other, kinds: const ['OTHER']),
];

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

class _GroupTitle extends StatelessWidget {
  const _GroupTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s5,
      SpaceTokens.s4,
      SpaceTokens.s1,
    ),
    child: Semantics(
      header: true,
      child: Text(text, style: Theme.of(context).textTheme.titleLarge),
    ),
  );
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
