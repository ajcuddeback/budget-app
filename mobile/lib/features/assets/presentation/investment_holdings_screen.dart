import 'dart:async';

import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/data/investment_repository.dart';
import 'package:nightjar/features/assets/data/moves_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart';
import 'package:nightjar/features/assets/domain/investment.dart';
import 'package:nightjar/features/assets/domain/metal_history.dart';
import 'package:nightjar/features/assets/presentation/asset_text.dart';
import 'package:nightjar/features/assets/presentation/money_moved_section.dart';
import 'package:nightjar/features/assets/presentation/value_history_card.dart';
import 'package:nightjar/features/bank/presentation/bank_check_text.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// `/more/assets/:id/holdings` — what an investment holds (#99, assets.md "Investments"): its value
/// and where it came from, the allocation by type, each holding with its value and change over the
/// range, and the cash line. The route takes the **id**, never a name.
///
/// - **Every figure is the server's.** After a change the screen reads it all again.
/// - **No money moves here**: an entry records shares, and a bank's value is a valuation. The
///   screen says so beside every form and beside the bank's figure (CLAUDE.md #13).
/// - **A `VIEWER` reads everything and sees no control that writes**; the server enforces it.
/// - Writes are never queued: offline, the controls are off with the usual note.
class InvestmentHoldingsScreen extends ConsumerStatefulWidget {
  const InvestmentHoldingsScreen({required this.id, super.key});

  final String id;

  @override
  ConsumerState<InvestmentHoldingsScreen> createState() => _InvestmentHoldingsScreenState();
}

class _InvestmentHoldingsScreenState extends ConsumerState<InvestmentHoldingsScreen> {
  MetalRange _range = MetalRange.month;
  String? _notice;

  HoldingsKey get _key => (assetId: widget.id, range: _range.wire);

  Future<void> _refresh() => Future.wait([
    ref.read(assetsProvider.notifier).refresh(),
    ref.read(holdingsProvider(_key).notifier).refresh(),
    ref.read(movesProvider(_key).notifier).refresh(),
  ]);

  /// A move was recorded or undone (#161): the value, the holdings and the moves are read again.
  void _moved(String said) {
    setState(() => _notice = said);
    unawaited(_refresh());
  }

  Future<void> _open(Asset asset, Holdings holdings, Position position) async {
    final said = await openSheet(
      context,
      _HoldingSheet(assetId: asset.id, currency: holdings.currency, position: position),
    );
    if (!mounted) return;
    setState(() => _notice = said);
    unawaited(_refresh());
  }

  Future<void> _add(Asset asset, Holdings holdings) async {
    final said = await openSheet(
      context,
      _AddHoldingSheet(
        assetId: asset.id,
        currency: holdings.currency,
        cashTaken: holdings.cash != null,
      ),
    );
    if (!mounted || said == null) return;
    setState(() => _notice = said);
    unawaited(_refresh());
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final assets = ref.watch(assetsProvider);
    final holdings = ref.watch(holdingsProvider(_key));
    final feed = ref.watch(securityPricesProvider);
    final asset = assets.data?.content.where((a) => a.id == widget.id).firstOrNull;
    final missing =
        (assets.data != null && (asset == null || !asset.isInvestment)) ||
        (holdings.data == null && holdings.error?.status == 404);
    return Screen(
      title: l.assets_invest_title,
      leading: IconButton(
        tooltip: l.assets_entries_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/assets?tab=investments'),
      ),
      onRefresh: _refresh,
      body: missing
          ? PlanCard(title: l.assets_invest_title, children: [Sentence(l.assets_invest_notFound)])
          : asset == null || holdings.data == null
          ? SnapshotView<Object>(
              snapshot: assets.data == null ? assets : holdings,
              onRetry: () => unawaited(_refresh()),
              builder: (context, _, _) => const SizedBox.shrink(),
            )
          : _Body(
              asset: asset,
              holdings: holdings.data!,
              feed: feed.data,
              range: _range,
              stale: assets.isStale || holdings.isStale
                  ? StaleBanner(
                      fetchedAt: (holdings.isStale ? holdings : assets).fetchedAt!,
                      error: (holdings.isStale ? holdings : assets).error!,
                    )
                  : null,
              canWrite: canWrite,
              notice: _notice,
              onRange: (range) => setState(() => _range = range),
              onOpen: (position) => _open(asset, holdings.data!, position),
              onAdd: () => _add(asset, holdings.data!),
              onMoved: _moved,
            ),
    );
  }
}

String typeLabel(AppLocalizations l, String type) => switch (type) {
  'STOCK' => l.assets_invest_type_STOCK,
  'BOND' => l.assets_invest_type_BOND,
  'FUND' => l.assets_invest_type_FUND,
  'CASH' => l.assets_invest_type_CASH,
  _ => l.assets_invest_type_OTHER,
};

String _priceSource(AppLocalizations l, String source) => switch (source) {
  'BANK' => l.assets_invest_price_BANK,
  'FEED' => l.assets_invest_price_FEED,
  _ => l.assets_invest_price_MANUAL,
};

/// Where an investment's value came from, in the household's words, one fact a line: a bank's
/// figure says its day and, apart, when the bank was last reached (#174).
List<String> investmentSource(BuildContext context, Asset asset, DateTime now) {
  final l = context.l10n;
  if (asset.valueSource == 'BANK' && asset.valueAsOf != null) {
    return bankLines(
      context,
      figureDay: CalendarDate.parse(asset.valueAsOf!),
      check: asset.bankCheck,
      now: now,
    );
  }
  if (asset.fromHoldings) {
    final unpriced = asset.unpricedPositions ?? 0;
    if (unpriced == 1) return [l.assets_invest_unpricedOne];
    if (unpriced > 1) return [l.assets_invest_unpriced('$unpriced')];
    if (asset.value == null) return [l.assets_invest_noneYet];
    return [l.assets_invest_fromHoldings];
  }
  return [if (asset.valueAsOf == null) l.assets_noValue];
}

String _title(AppLocalizations l, Position position) =>
    position.isCash ? l.assets_invest_cash : (position.symbol ?? '');

/// `0.6234` → `62%` in the reader's locale: the share rounded in [Decimal], drawn by intl.
String shareText(String share, String locale) {
  final whole = (Decimal.parse(share) * Decimal.fromInt(100)).round().toBigInt().toInt();
  return NumberFormat.percentPattern(locale).format(whole / 100);
}

String _changeText(BuildContext context, String change, String currency) {
  final l = context.l10n;
  final amount = Decimal.parse(change);
  if (amount == Decimal.zero) return l.assets_invest_changeNone;
  final text = context.money(Money(amount.abs(), currency));
  return amount < Decimal.zero ? l.assets_invest_changeDown(text) : l.assets_invest_changeUp(text);
}

class _Body extends ConsumerWidget {
  const _Body({
    required this.asset,
    required this.holdings,
    required this.feed,
    required this.range,
    required this.stale,
    required this.canWrite,
    required this.notice,
    required this.onRange,
    required this.onOpen,
    required this.onAdd,
    required this.onMoved,
  });

  final Asset asset;
  final Holdings holdings;
  final SecurityPrices? feed;
  final MetalRange range;
  final Widget? stale;
  final bool canWrite;
  final String? notice;
  final ValueChanged<MetalRange> onRange;
  final ValueChanged<Position> onOpen;
  final VoidCallback onAdd;
  final ValueChanged<String> onMoved;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final source = investmentSource(context, asset, ref.watch(clockProvider)());
    final prices = feed;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Lede(asset.name),
        if (stale != null) Gutter(child: stale!),
        PlanCard(
          title: l.assets_invest_valueHeading,
          children: [
            if (asset.value != null)
              AmountText(Money.fromWire(asset.value!, asset.currency), style: text.headlineSmall)
            else
              Sentence(l.assets_noValueShort),
            for (final line in source) CardNote(line),
            if (holdings.bankLinked)
              CardNote(l.assets_invest_bankNote)
            else if (asset.valuation == 'MANUAL')
              CardNote(l.assets_invest_manualNote),
            if (prices != null && asset.fromHoldings)
              CardNote(
                prices.enabled && asset.currency == 'USD'
                    ? l.assets_invest_feedOn(prices.source)
                    : l.assets_invest_feedOff,
              ),
            // #161: money in and out, and what it grew by; and one button to move money.
            MoneyMovedSection(asset: asset, range: range.wire, canWrite: canWrite, onSaid: onMoved),
          ],
        ),
        if (notice != null) Gutter(child: NoticeBanner(text: notice!, success: true)),
        if (holdings.allocation.isNotEmpty)
          PlanCard(
            title: l.assets_invest_allocation,
            children: [
              for (final part in holdings.allocation)
                FigureLine(
                  label:
                      '${typeLabel(l, part.type)} · ${shareText(part.share, context.localeName)}',
                  figure: AmountText(Money.fromWire(part.value, holdings.currency)),
                ),
              if (holdings.unpriced > 0)
                CardNote(l.assets_invest_allocationUnpriced('${holdings.unpriced}')),
            ],
          ),
        PlanCard(
          title: l.assets_invest_holdings,
          children: [
            Text(l.assets_invest_changeOver, style: text.bodySmall),
            const SizedBox(height: SpaceTokens.s1),
            ValueRangeChips(range: range, onChanged: onRange),
            const SizedBox(height: SpaceTokens.s2),
            if (holdings.all.isEmpty)
              CardNote(l.assets_invest_none)
            else
              for (final position in holdings.all)
                _HoldingRow(
                  position: position,
                  currency: holdings.currency,
                  onTap: () => onOpen(position),
                ),
          ],
        ),
        if (canWrite)
          Gutter(
            child: FilledButton(
              onPressed: online ? onAdd : null,
              child: Text(l.assets_invest_addHeading),
            ),
          ),
        if (canWrite) const Gutter(child: OfflineNote()),
      ],
    );
  }
}

class _HoldingRow extends StatelessWidget {
  const _HoldingRow({required this.position, required this.currency, required this.onTap});

  final Position position;
  final String currency;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final title = _title(l, position);
    final price = position.price;
    final lines = <String>[
      [
        if (position.name != null) position.name!,
        // The cash line is titled Cash already.
        if (!position.isCash) typeLabel(l, position.type),
        if (position.source == 'BANK') l.assets_invest_fromYourBank,
      ].join(' · '),
      if (!position.isCash) l.assets_invest_shares(trimDecimal(position.quantity)),
      if (!position.isCash && price == null) l.assets_invest_noPrice,
      if (!position.isCash && price != null)
        l.assets_invest_priceLine(
          context.money(Money.fromWire(price.price, price.currency)),
          _priceSource(l, price.source),
          context.date(CalendarDate.parse(price.date)),
        ),
    ];
    final value = position.value;
    final change = position.change;
    return InkWell(
      onTap: onTap,
      child: Container(
        constraints: const BoxConstraints(minHeight: 48),
        padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: context.colors.line)),
        ),
        child: Semantics(
          button: true,
          label: l.assets_invest_detailsFor(title),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(title, style: text.bodyLarge),
                    for (final line in lines)
                      if (line.isNotEmpty)
                        Text(line, style: text.bodySmall?.copyWith(color: context.colors.ink2)),
                  ],
                ),
              ),
              const SizedBox(width: SpaceTokens.s2),
              Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  if (value == null)
                    Text(l.assets_invest_noValue, style: text.bodyLarge)
                  else
                    AmountText(Money.fromWire(value, currency)),
                  if (change != null)
                    Text(
                      _changeText(context, change, currency),
                      style: text.bodySmall?.copyWith(color: context.colors.ink2),
                    ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// One holding: its Bought and Sold entries, and, for a writer, an entry to add, a price to type,
/// its type, and Delete. Pops with the sentence to show, or null when nothing changed.
class _HoldingSheet extends ConsumerStatefulWidget {
  const _HoldingSheet({required this.assetId, required this.currency, required this.position});

  final String assetId;
  final String currency;
  final Position position;

  @override
  ConsumerState<_HoldingSheet> createState() => _HoldingSheetState();
}

class _HoldingSheetState extends ConsumerState<_HoldingSheet> {
  final _form = GlobalKey<FormState>();
  final _quantity = TextEditingController();
  final _price = TextEditingController();
  String _kind = 'BOUGHT';
  CalendarDate? _date;
  late String _type = widget.position.type;
  AppError? _error;
  String? _problem;
  String? _said;
  bool _busy = false;

  PositionKey get _key => (assetId: widget.assetId, positionId: widget.position.id);

  @override
  void dispose() {
    _quantity.dispose();
    _price.dispose();
    super.dispose();
  }

  CalendarDate _today() => CalendarDate.of(ref.read(clockProvider)());

  CalendarDate _latest() {
    final today = _today();
    final next = DateTime.utc(today.year, today.month, today.day + 1);
    return CalendarDate(next.year, next.month, next.day);
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: (_date ?? _today()).forPicker,
      firstDate: DateTime(1900),
      lastDate: _latest().forPicker,
    );
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
  }

  Future<void> _run(Future<void> Function() action, String said) async {
    if (_busy) return;
    if (!ref.read(reachabilityProvider).canWrite) {
      setState(() => _error = const AppError.offline());
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
      _problem = null;
    });
    try {
      await action();
      if (!mounted) return;
      _said = said;
      await ref.read(investmentEntriesProvider(_key).notifier).refresh();
      if (mounted) setState(() {});
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _addEntry() async {
    final l = context.l10n;
    if (!validShares(_quantity.text, cash: widget.position.isCash)) {
      setState(
        () => _problem = widget.position.isCash
            ? l.assets_invest_amountProblem
            : l.assets_invest_quantityProblem,
      );
      return;
    }
    final body = {
      'kind': _kind,
      'date': (_date ?? _today()).iso,
      'quantity': _quantity.text.trim(),
    };
    await _run(
      () => ref.read(investmentWriterProvider).addEntry(widget.assetId, widget.position.id, body),
      l.assets_invest_entryAdded,
    );
    if (_error == null) _quantity.clear();
  }

  Future<void> _setPrice() async {
    final l = context.l10n;
    if (!validPrice(_price.text)) {
      setState(() => _problem = l.assets_invest_priceProblem);
      return;
    }
    final title = _title(l, widget.position);
    await _run(
      () => ref
          .read(investmentWriterProvider)
          .setPrice(widget.assetId, widget.position.id, (_date ?? _today()).iso, _price.text),
      l.assets_invest_priceSet(title),
    );
    if (_error == null) _price.clear();
  }

  Future<void> _saveType() async {
    final l = context.l10n;
    if (_type == widget.position.type) return;
    await _run(
      () => ref.read(investmentWriterProvider).changeType(widget.assetId, widget.position, _type),
      l.assets_invest_typeSaved(_title(l, widget.position)),
    );
  }

  Future<void> _deleteEntry(InvestmentEntry entry) => _run(
    () => ref
        .read(investmentWriterProvider)
        .deleteEntry(widget.assetId, widget.position.id, entry.id),
    context.l10n.assets_invest_entryDeleted,
  );

  Future<void> _delete() async {
    final l = context.l10n;
    final title = _title(l, widget.position);
    final confirmed = await confirmAction(
      context,
      heading: l.assets_invest_deleteHeading,
      message: l.assets_invest_deleteBody(title),
      action: l.common_delete,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _run(
      () => ref.read(investmentWriterProvider).deletePosition(widget.assetId, widget.position.id),
      l.assets_invest_deleted(title),
    );
    if (mounted && _error == null) Navigator.of(context).pop(_said);
  }

  /// A quantity of this holding as a bare figure: "42.5", or an amount for cash.
  String _amount(String quantity) => widget.position.isCash
      ? context.money(Money.fromWire(trimDecimal(quantity), widget.currency))
      : trimDecimal(quantity);

  /// A quantity of this holding: "42.5 shares", or an amount for cash.
  String _held(AppLocalizations l, String quantity) =>
      widget.position.isCash ? _amount(quantity) : l.assets_invest_shares(_amount(quantity));

  /// The line under an entry's title. The opening entry's title has its date; this says what was held.
  String _entrySub(AppLocalizations l, InvestmentEntry entry) {
    if (entry.opening) {
      // The title has the date; the line says what was held, and that the bank said so.
      final held = _held(l, entry.quantity);
      return entry.source == 'BANK' ? l.assets_invest_entry_heldFromBank(held) : held;
    }
    final day = context.date(CalendarDate.parse(entry.date));
    return entry.source == 'BANK' ? l.assets_invest_entry_fromBank(day) : day;
  }

  String _entryTitle(AppLocalizations l, InvestmentEntry entry) {
    if (entry.opening) {
      return l.assets_history2_opening(context.date(CalendarDate.parse(entry.date)));
    }
    final cash = widget.position.isCash;
    final quantity = _amount(entry.quantity);
    return switch ((entry.kind, cash)) {
      ('BOUGHT', true) => l.assets_invest_entry_added(quantity),
      ('BOUGHT', false) => l.assets_invest_entry_bought(quantity),
      (_, true) => l.assets_invest_entry_takenOut(quantity),
      _ => l.assets_invest_entry_sold(quantity),
    };
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final entries = ref.watch(investmentEntriesProvider(_key));
    final online = canWriteNow(ref);
    final cash = widget.position.isCash;
    final date = _date ?? _today();
    return PopScope(
      canPop: !_busy,
      onPopInvokedWithResult: (didPop, _) {},
      child: SheetFrame(
        title: _title(l, widget.position),
        busy: _busy,
        formKey: _form,
        error: _error,
        errorValues: shortfall(_error, (quantity) => _held(l, quantity)),
        children: [
          if (_said != null) ...[NoticeBanner(text: _said!, success: true), fieldGap],
          if (_problem != null) ...[
            NoticeBanner(text: _problem!, icon: Icons.error_outline),
            fieldGap,
          ],
          Text(l.assets_invest_entries, style: text.titleMedium),
          SnapshotView<InvestmentEntryPage>(
            snapshot: entries,
            onRetry: () => unawaited(ref.read(investmentEntriesProvider(_key).notifier).refresh()),
            builder: (context, page, _) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (final entry in page.content)
                  Container(
                    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                    decoration: BoxDecoration(
                      border: Border(bottom: BorderSide(color: context.colors.line)),
                    ),
                    child: Row(
                      children: [
                        Expanded(
                          child: MergeSemantics(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(_entryTitle(l, entry), style: text.bodyLarge),
                                Text(
                                  _entrySub(l, entry),
                                  style: text.bodySmall?.copyWith(color: context.colors.ink2),
                                ),
                              ],
                            ),
                          ),
                        ),
                        if (canWrite)
                          TextButton(
                            onPressed: _busy || !online ? null : () => _deleteEntry(entry),
                            child: Semantics(
                              label: l.assets_invest_deleteEntryFor(_entryTitle(l, entry)),
                              excludeSemantics: true,
                              child: Text(l.common_delete),
                            ),
                          ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
          if (canWrite) ...[
            fieldGap,
            Semantics(
              label: l.assets_invest_entryKind,
              container: true,
              child: SegmentedButton<String>(
                segments: [
                  ButtonSegment(
                    value: 'BOUGHT',
                    label: Text(cash ? l.assets_invest_kind_added : l.assets_invest_kind_bought),
                  ),
                  ButtonSegment(
                    value: 'SOLD',
                    label: Text(cash ? l.assets_invest_kind_takenOut : l.assets_invest_kind_sold),
                  ),
                ],
                selected: {_kind},
                showSelectedIcon: false,
                onSelectionChanged: (chosen) => setState(() => _kind = chosen.first),
              ),
            ),
            fieldGap,
            InkWell(
              onTap: _pickDate,
              child: Semantics(
                button: true,
                label: '${l.assets_invest_date} ${context.date(date)}',
                excludeSemantics: true,
                child: InputDecorator(
                  decoration: InputDecoration(
                    labelText: l.assets_invest_date,
                    suffixIcon: const Icon(Icons.calendar_today_outlined),
                  ),
                  child: Text(context.date(date)),
                ),
              ),
            ),
            fieldGap,
            TextFormField(
              controller: _quantity,
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
              autocorrect: false,
              enableSuggestions: false,
              decoration: InputDecoration(
                labelText: cash ? l.assets_invest_amount : l.assets_invest_quantity,
              ),
            ),
            fieldGap,
            FilledButton(
              onPressed: _busy || !online ? null : _addEntry,
              child: Text(_busy ? l.common_saving : l.assets_invest_addEntry),
            ),
            CardNote(l.assets_invest_noMoney),
            if (!cash) ...[
              fieldGap,
              TextFormField(
                controller: _price,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                autocorrect: false,
                enableSuggestions: false,
                decoration: InputDecoration(labelText: l.assets_invest_pricePer(widget.currency)),
              ),
              fieldGap,
              OutlinedButton(
                onPressed: _busy || !online ? null : _setPrice,
                child: Text(l.assets_invest_setPrice),
              ),
              fieldGap,
              DropdownButtonFormField<String>(
                initialValue: _type,
                isExpanded: true,
                decoration: InputDecoration(labelText: l.assets_invest_typeLabel),
                items: [
                  for (final type in tickerTypes)
                    DropdownMenuItem(value: type, child: Text(typeLabel(l, type))),
                ],
                onChanged: (type) => setState(() => _type = type ?? _type),
              ),
              fieldGap,
              OutlinedButton(
                onPressed: _busy || !online ? null : _saveType,
                child: Text(l.assets_invest_saveType),
              ),
            ],
            fieldGap,
            TextButton(
              onPressed: _busy || !online ? null : _delete,
              child: Text(l.assets_invest_delete),
            ),
            const OfflineNote(),
          ],
        ],
      ),
    );
  }
}

/// A new holding with its first Bought entry. Pops with the sentence to show.
class _AddHoldingSheet extends ConsumerStatefulWidget {
  const _AddHoldingSheet({required this.assetId, required this.currency, required this.cashTaken});

  final String assetId;
  final String currency;
  final bool cashTaken;

  @override
  ConsumerState<_AddHoldingSheet> createState() => _AddHoldingSheetState();
}

class _AddHoldingSheetState extends ConsumerState<_AddHoldingSheet> {
  final _form = GlobalKey<FormState>();
  final _symbol = TextEditingController();
  final _name = TextEditingController();
  final _quantity = TextEditingController();
  final _price = TextEditingController();
  String _type = 'FUND';
  CalendarDate? _date;
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _symbol.dispose();
    _name.dispose();
    _quantity.dispose();
    _price.dispose();
    super.dispose();
  }

  CalendarDate _today() => CalendarDate.of(ref.read(clockProvider)());

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: (_date ?? _today()).forPicker,
      firstDate: DateTime(1900),
      lastDate: _today().forPicker,
    );
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
  }

  Future<void> _save() async {
    if (_busy || !(_form.currentState?.validate() ?? false)) return;
    if (!ref.read(reachabilityProvider).canWrite) {
      setState(() => _error = const AppError.offline());
      return;
    }
    final l = context.l10n;
    final cash = _type == 'CASH';
    final body = <String, Object?>{
      'type': _type,
      'quantity': _quantity.text.trim(),
      'date': (_date ?? _today()).iso,
      if (!cash) 'symbol': _symbol.text.trim().toUpperCase(),
      if (_name.text.trim().isNotEmpty) 'name': _name.text.trim(),
      if (!cash && _price.text.trim().isNotEmpty) 'price': _price.text.trim(),
    };
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(investmentWriterProvider).addPosition(widget.assetId, body);
      if (!mounted) return;
      Navigator.of(
        context,
      ).pop(l.assets_invest_added(cash ? l.assets_invest_cash : _symbol.text.trim().toUpperCase()));
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final cash = _type == 'CASH';
    final date = _date ?? _today();
    return SheetFrame(
      title: l.assets_invest_addHeading,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        DropdownButtonFormField<String>(
          initialValue: _type,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.assets_invest_typeLabel),
          items: [
            for (final type in tickerTypes)
              DropdownMenuItem(value: type, child: Text(typeLabel(l, type))),
            if (!widget.cashTaken)
              DropdownMenuItem(value: 'CASH', child: Text(typeLabel(l, 'CASH'))),
          ],
          onChanged: (type) => setState(() => _type = type ?? _type),
        ),
        if (!cash) ...[
          fieldGap,
          TextFormField(
            controller: _symbol,
            autocorrect: false,
            enableSuggestions: false,
            textCapitalization: TextCapitalization.characters,
            decoration: InputDecoration(
              labelText: l.assets_invest_ticker,
              helperText: l.assets_invest_tickerHint,
              helperMaxLines: 2,
            ),
            validator: (value) => validTicker(value ?? '') ? null : l.assets_invest_tickerProblem,
          ),
          fieldGap,
          TextFormField(
            controller: _name,
            maxLength: 100,
            buildCounter: nearLimitCounter,
            decoration: InputDecoration(labelText: l.assets_invest_name),
          ),
        ],
        fieldGap,
        TextFormField(
          controller: _quantity,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: cash ? l.assets_invest_amount : l.assets_invest_quantity,
          ),
          validator: (value) => validShares(value ?? '', cash: cash)
              ? null
              : (cash ? l.assets_invest_amountProblem : l.assets_invest_quantityProblem),
        ),
        fieldGap,
        InkWell(
          onTap: _pickDate,
          child: Semantics(
            button: true,
            label: '${l.assets_invest_heldSince} ${context.date(date)}',
            excludeSemantics: true,
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.assets_invest_heldSince,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
              ),
              child: Text(context.date(date)),
            ),
          ),
        ),
        if (!cash) ...[
          fieldGap,
          TextFormField(
            controller: _price,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.assets_invest_priceOptional(widget.currency),
              helperText: l.assets_invest_priceHint,
              helperMaxLines: 2,
            ),
            validator: (value) => (value ?? '').trim().isEmpty || validPrice(value!)
                ? null
                : l.assets_invest_priceProblem,
          ),
        ],
        fieldGap,
        CardNote(l.assets_invest_noMoney),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.assets_invest_add),
        ),
        const OfflineNote(),
      ],
    );
  }
}
