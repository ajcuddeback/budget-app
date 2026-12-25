import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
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
import 'package:budget_owl/features/assets/data/metal_history_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/assets/domain/sale.dart';
import 'package:budget_owl/features/assets/presentation/account_field.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/sale_sheets.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Says [said] in a snackbar, once the sheet that produced it has closed.
void showSaid(BuildContext context, String said) {
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text(said)));
}

/// `/more/assets/:id/entries` on a server that has #103: a metal **holding** with **Sell**, **Add
/// more** and a **History** of purchases and sales, newest first. It replaces *Bought and sold*;
/// an older server keeps `MetalEntriesScreen` (the route chooses).
///
/// - **Every figure is the server's**: the holding, each entry's price and account, and the gain or
///   loss. The phone adds up nothing.
/// - **Money that moves, moves an account** (CLAUDE.md rule 13). Deleting a purchase or undoing a
///   sale asks first, and the question says which way the money goes. An entry that moved nothing
///   says no money moves. **Set what you paid** says it too.
/// - **A `VIEWER` reads the history and sees no action**; the server enforces it anyway.
/// - **Writes need a connection and are never queued.**
class HoldingScreen extends ConsumerStatefulWidget {
  const HoldingScreen({required this.id, super.key});

  final String id;

  @override
  ConsumerState<HoldingScreen> createState() => _HoldingScreenState();
}

class _HoldingScreenState extends ConsumerState<HoldingScreen> {
  AppError? _error;
  bool _busy = false;

  bool _offline() {
    if (ref.read(reachabilityProvider).canWrite) return false;
    setState(() => _error = const AppError.offline());
    return true;
  }

  Future<void> _open(Widget sheet) async {
    if (_offline()) return;
    setState(() => _error = null);
    final said = await openSheet(context, sheet);
    if (said != null && mounted) showSaid(context, said);
  }

  List<Account> get _accounts => ref.read(accountsProvider).data ?? const [];

  Future<void> _remove(Asset asset, MetalEntry entry) async {
    if (_offline()) return;
    final l = context.l10n;
    final sold = entry.kind == MetalEntryKind.sold;
    final quantity = metalQuantityText(l, asset.unit, entry.quantity);
    final day = context.date(CalendarDate.parse(entry.date));
    final account = accountNamed(_accounts, entry.accountId);
    final accountName = account?.name ?? l.assets_history2_accountUnknown;
    final amount = entry.amount == null
        ? null
        : context.money(Money.fromWire(entry.amount!, asset.currency));
    final message = entry.movedMoney && amount != null
        ? (sold
              ? l.assets_history2_undoInto(quantity, amount, accountName)
              : l.assets_history2_deleteFrom(quantity, amount, accountName))
        : (sold
              ? l.assets_history2_undoAlone(quantity)
              : l.assets_history2_deleteAlone(quantity, day));
    final confirmed = await confirmAction(
      context,
      heading: sold ? l.assets_sell_undoHeading : l.assets_history2_deleteHeading,
      message: message,
      action: sold ? l.assets_history2_undoSale : l.assets_entries_delete_confirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(metalEntriesWriterProvider).remove(widget.id, entry.id);
      // What is held after a delete is the server's sum: read it, then say it.
      await ref.read(assetsProvider.notifier).refresh();
      final now = ref
          .read(assetsProvider)
          .data
          ?.content
          .where((a) => a.id == widget.id)
          .firstOrNull
          ?.quantity;
      if (mounted && now != null) {
        final held = metalQuantityText(l, asset.unit, now);
        showSaid(context, sold ? l.assets_history2_undone(held) : l.assets_entries_removed(held));
      }
    } on AppError catch (error) {
      if (error.status == 409 || error.status == 404) {
        ref.read(dataRevisionProvider.notifier).bump();
      }
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final assets = ref.watch(assetsProvider);
    final entries = ref.watch(metalEntriesProvider(widget.id));
    ref.watch(accountsProvider);
    final asset = assets.data?.content.where((a) => a.id == widget.id).firstOrNull;
    final missing =
        (assets.data != null && (asset == null || asset.kind != 'PRECIOUS_METAL')) ||
        (entries.data == null && entries.error?.status == 404);
    Future<void> refresh() => Future.wait([
      ref.read(assetsProvider.notifier).refresh(),
      ref.read(metalEntriesProvider(widget.id).notifier).refresh(),
    ]);
    return Screen(
      title: l.assets_history2_title,
      leading: IconButton(
        tooltip: l.assets_entries_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/assets'),
      ),
      onRefresh: refresh,
      body: missing
          ? PlanCard(
              title: l.assets_history2_title,
              children: [Sentence(l.assets_entries_notFound)],
            )
          : asset == null || entries.data == null
          ? SnapshotView<Object>(
              snapshot: assets.data == null ? assets : entries,
              onRetry: () => unawaited(refresh()),
              builder: (context, _, _) => const SizedBox.shrink(),
            )
          : _Body(
              asset: asset,
              entries: entries.data!.content,
              stale: assets.isStale || entries.isStale
                  ? StaleBanner(
                      fetchedAt: (entries.isStale ? entries : assets).fetchedAt!,
                      error: (entries.isStale ? entries : assets).error!,
                    )
                  : null,
              canWrite: canWrite,
              error: _error,
              busy: _busy,
              onSell: () => _open(SellSheet(asset: asset)),
              onAddMore: () => _open(AddMoreSheet(asset: asset)),
              onSetPrice: (entry) => _open(OpeningPriceSheet(asset: asset, entry: entry)),
              onRemove: (entry) => _remove(asset, entry),
            ),
    );
  }
}

class _Body extends ConsumerWidget {
  const _Body({
    required this.asset,
    required this.entries,
    required this.stale,
    required this.canWrite,
    required this.error,
    required this.busy,
    required this.onSell,
    required this.onAddMore,
    required this.onSetPrice,
    required this.onRemove,
  });

  final Asset asset;
  final List<MetalEntry> entries;
  final Widget? stale;
  final bool canWrite;
  final AppError? error;
  final bool busy;
  final VoidCallback onSell;
  final VoidCallback onAddMore;
  final ValueChanged<MetalEntry> onSetPrice;
  final ValueChanged<MetalEntry> onRemove;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final held = asset.quantity;
    final failure = error;
    final online = canWriteNow(ref);
    final hasSome = held != null && isTypedQuantity(held);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Lede(asset.name),
        if (stale != null) Gutter(child: stale!),
        PlanCard(
          title: l.assets_entries_holding,
          children: [
            if (held != null)
              Semantics(
                container: true,
                label: '${l.assets_entries_holding} ${metalQuantityText(l, asset.unit, held)}',
                excludeSemantics: true,
                child: Text(
                  metalQuantityText(l, asset.unit, held),
                  style: text.headlineSmall,
                  textDirection: context.amountDirection,
                ),
              ),
            if (asset.metal != null) CardNote(metalLabel(l, asset.metal!)),
            if (asset.sold) CardNote(l.assets_history2_soldNote),
          ],
        ),
        if (failure != null)
          Gutter(
            child: NoticeBanner(
              icon: Icons.error_outline,
              text: writeErrorText(
                context,
                ref.watch(reachabilityProvider),
                failure,
                values: shortfall(
                  failure,
                  (quantity) => metalQuantityText(l, asset.unit, quantity),
                ),
              ),
            ),
          ),
        if (canWrite)
          Gutter(
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                if (hasSome)
                  FilledButton(
                    onPressed: busy || !online ? null : onSell,
                    child: Semantics(
                      label: l.assets_sell_title(asset.name),
                      excludeSemantics: true,
                      child: Text(l.assets_sell_action),
                    ),
                  ),
                OutlinedButton(
                  onPressed: busy || !online ? null : onAddMore,
                  child: Semantics(
                    label: l.assets_buy_title(asset.name),
                    excludeSemantics: true,
                    child: Text(l.assets_buy_action),
                  ),
                ),
              ],
            ),
          ),
        if (canWrite) const Gutter(child: OfflineNote()),
        PlanCard(
          title: l.assets_history2_heading,
          children: [
            if (entries.isEmpty)
              CardNote(l.assets_history2_empty)
            else
              for (final entry in entries)
                _HistoryRow(
                  asset: asset,
                  entry: entry,
                  canWrite: canWrite,
                  busy: busy,
                  onSetPrice: () => onSetPrice(entry),
                  onRemove: () => onRemove(entry),
                ),
          ],
        ),
      ],
    );
  }
}

/// One purchase or sale: what, when, the price and account when there are any, and the gain or loss
/// of a sale. An old entry has no price and no account and shows neither. The opening entry reads
/// *Owned before {date}* and offers **Set what you paid**.
class _HistoryRow extends ConsumerWidget {
  const _HistoryRow({
    required this.asset,
    required this.entry,
    required this.canWrite,
    required this.busy,
    required this.onSetPrice,
    required this.onRemove,
  });

  final Asset asset;
  final MetalEntry entry;
  final bool canWrite;
  final bool busy;
  final VoidCallback onSetPrice;
  final VoidCallback onRemove;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.muted);
    final sold = entry.kind == MetalEntryKind.sold;
    final kind = entryKindLabel(l, entry.kind);
    final quantity = metalQuantityText(l, asset.unit, entry.quantity);
    final day = context.date(CalendarDate.parse(entry.date));
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final account = entry.movedMoney ? accountNamed(accounts, entry.accountId) : null;
    String money(String wire) => context.money(Money.fromWire(wire, asset.currency));
    final gain = entry.gain;
    final lines = [
      if (entry.opening) quantity else day,
      if (entry.amount case final paid?)
        if (sold) l.assets_history2_received(money(paid)) else l.assets_history2_paid(money(paid)),
      if (account != null)
        if (sold) l.assets_history2_into(account.name) else l.assets_history2_from(account.name),
    ];
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: c.divider)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          MergeSemantics(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  entry.opening ? l.assets_history2_opening(day) : '$kind $quantity',
                  style: text.bodyLarge,
                ),
                for (final line in lines) Text(line, style: muted),
                if (sold && gain != null)
                  Text(
                    isLoss(gain)
                        ? l.assets_sell_loss(
                            context.money(Money(parseWireAmount(gain).abs(), asset.currency)),
                          )
                        : l.assets_sell_gain(money(gain)),
                    style: text.bodySmall?.copyWith(color: c.text),
                  ),
              ],
            ),
          ),
          if (canWrite)
            Wrap(
              spacing: SpaceTokens.s2,
              children: [
                if (entry.opening)
                  TextButton(
                    onPressed: busy ? null : onSetPrice,
                    child: Semantics(
                      label: l.assets_phone_setPriceFor(quantity, day),
                      excludeSemantics: true,
                      child: Text(l.assets_history2_setPaid),
                    ),
                  ),
                TextButton(
                  onPressed: busy ? null : onRemove,
                  child: Semantics(
                    label: sold
                        ? l.assets_phone_undoEntryFor(kind, quantity, day)
                        : l.assets_entries_deleteFor(kind, quantity, day),
                    excludeSemantics: true,
                    child: Text(sold ? l.assets_history2_undoSale : l.common_delete),
                  ),
                ),
              ],
            ),
        ],
      ),
    );
  }
}
