import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/asset_values_repository.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart' show MetalRange;
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/value_history_card.dart';
import 'package:budget_owl/features/assets/presentation/vehicle_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// `/more/assets/:id/values` — a home, vehicle or other asset's dated values (assets.md, *Value
/// history (#102)*). The route takes the **id**, never a name.
///
/// - **The value now is the server's** (the asset's latest entry); after a change the screen asks
///   again and says what it now is. The phone adds nothing up.
/// - **An entry is never edited**: a wrong one is deleted and entered again.
/// - **The last entry cannot be deleted**: its Delete is off, with the reason written beside it,
///   and the server's `asset-value-last` is worded too, should another device have got there first.
/// - **A `VIEWER` reads and sees no form and no Delete**; the server enforces it anyway.
/// - **A server a release behind** has no such route (404): the page reads as not there.
class AssetValuesScreen extends ConsumerStatefulWidget {
  const AssetValuesScreen({required this.id, super.key});

  final String id;

  @override
  ConsumerState<AssetValuesScreen> createState() => _AssetValuesScreenState();
}

class _AssetValuesScreenState extends ConsumerState<AssetValuesScreen> {
  final _form = GlobalKey<FormState>();
  final _value = TextEditingController();
  CalendarDate? _date;
  MetalRange _range = MetalRange.month;
  String? _notice;
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _value.dispose();
    super.dispose();
  }

  CalendarDate _today() => CalendarDate.of(ref.read(clockProvider)());

  Future<void> _pickDate() async {
    final current = _date ?? _today();
    final picked = await showDatePicker(
      context: context,
      initialDate: current.forPicker,
      firstDate: DateTime(1900),
      // The server refuses a day nobody has reached; so does the picker.
      lastDate: _today().forPicker,
    );
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
  }

  bool _offline() {
    if (ref.read(reachabilityProvider).canWrite) return false;
    setState(() {
      _error = const AppError.offline();
      _notice = null;
    });
    return true;
  }

  Future<void> _after() => ref.read(assetsProvider.notifier).refresh();

  Future<void> _add() async {
    if (_busy || !(_form.currentState?.validate() ?? false) || _offline()) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
    });
    try {
      await ref
          .read(valueEntriesWriterProvider)
          .add(widget.id, valueEntryBody(date: _date ?? _today(), value: _value.text));
      await _after();
      if (!mounted) return;
      _value.clear();
      setState(() => _notice = l.assets_values_added);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _delete(ValueEntry entry) async {
    if (_offline()) return;
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.assets_values_delete_heading,
      message: l.assets_values_delete_message(
        context.money(Money.fromWire(entry.value, entry.currency)),
        context.date(CalendarDate.parse(entry.date)),
      ),
      action: l.assets_values_delete_confirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
    });
    try {
      await ref.read(valueEntriesWriterProvider).remove(widget.id, entry.id);
      await _after();
      if (mounted) setState(() => _notice = l.assets_values_removed);
    } on AppError catch (error) {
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
    final entries = ref.watch(valueEntriesProvider(widget.id));
    final asset = assets.data?.content.where((a) => a.id == widget.id).firstOrNull;
    // Not here, or a metal (which has Bought and sold), or a server with no such route.
    final missing =
        (assets.data != null && (asset == null || asset.kind == 'PRECIOUS_METAL')) ||
        valuesUnsupported(entries);
    Future<void> refresh() => Future.wait([
      ref.read(assetsProvider.notifier).refresh(),
      ref.read(valueEntriesProvider(widget.id).notifier).refresh(),
    ]);
    return Screen(
      title: l.assets_values_title,
      leading: IconButton(
        tooltip: l.assets_values_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/assets'),
      ),
      onRefresh: refresh,
      body: missing
          ? PlanCard(title: l.assets_values_title, children: [Sentence(l.assets_values_notFound)])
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
              notice: _notice,
              error: _error,
              busy: _busy,
              form: _form,
              value: _value,
              date: _date ?? _today(),
              range: _range,
              onRange: (range) => setState(() => _range = range),
              onDate: _pickDate,
              onAdd: _add,
              onDelete: _delete,
              onVehicleSaved: (said) => setState(() {
                _notice = said;
                _error = null;
              }),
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
    required this.notice,
    required this.error,
    required this.busy,
    required this.form,
    required this.value,
    required this.date,
    required this.range,
    required this.onRange,
    required this.onDate,
    required this.onAdd,
    required this.onDelete,
    required this.onVehicleSaved,
  });

  final Asset asset;
  final List<ValueEntry> entries;
  final Widget? stale;
  final bool canWrite;
  final String? notice;
  final AppError? error;
  final bool busy;
  final GlobalKey<FormState> form;
  final TextEditingController value;
  final CalendarDate date;
  final MetalRange range;
  final ValueChanged<MetalRange> onRange;
  final VoidCallback onDate;
  final VoidCallback onAdd;
  final ValueChanged<ValueEntry> onDelete;
  final ValueChanged<String> onVehicleSaved;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final now = asset.value;
    final failure = error;
    final online = canWriteNow(ref);
    final onlyOne = entries.length == 1;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Lede(asset.name),
        if (stale != null) Gutter(child: stale!),
        PlanCard(
          title: l.assets_values_now,
          children: [
            if (now == null)
              Text(l.assets_noValueShort, style: text.headlineSmall)
            else
              Semantics(
                container: true,
                label:
                    '${l.assets_values_now} ${context.money(Money.fromWire(now, asset.currency))}',
                excludeSemantics: true,
                child: Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: Text(
                    context.money(Money.fromWire(now, asset.currency)),
                    style: text.headlineSmall,
                    textDirection: context.amountDirection,
                  ),
                ),
              ),
            CardNote(kindLabel(l, asset.kind)),
          ],
        ),
        // A car's details, from a server that sends them (#151).
        if (asset.kind == 'VEHICLE' && asset.vehicle != null)
          VehicleCard(asset: asset, canWrite: canWrite, onSaved: onVehicleSaved),
        _Chart(assetId: asset.id, currency: asset.currency, range: range, onRange: onRange),
        if (notice != null) Gutter(child: NoticeBanner(text: notice!, success: true)),
        if (failure != null)
          Gutter(
            child: NoticeBanner(
              icon: Icons.error_outline,
              text: writeErrorText(context, ref.watch(reachabilityProvider), failure),
            ),
          ),
        if (canWrite)
          PlanCard(
            title: l.assets_values_add,
            children: [
              Form(
                key: form,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    InkWell(
                      onTap: onDate,
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: 48),
                        child: Semantics(
                          button: true,
                          label: '${l.assets_values_date} ${context.date(date)}',
                          excludeSemantics: true,
                          child: InputDecorator(
                            decoration: InputDecoration(
                              labelText: l.assets_values_date,
                              suffixIcon: const Icon(Icons.calendar_today_outlined),
                            ),
                            child: Text(context.date(date)),
                          ),
                        ),
                      ),
                    ),
                    fieldGap,
                    TextFormField(
                      controller: value,
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                      autocorrect: false,
                      enableSuggestions: false,
                      decoration: InputDecoration(
                        labelText: '${l.assets_values_value} (${asset.currency})',
                      ),
                      validator: (typed) => amountProblem(context, typed),
                    ),
                    fieldGap,
                    FilledButton(
                      onPressed: busy || !online ? null : onAdd,
                      child: Text(busy ? l.common_saving : l.assets_values_save),
                    ),
                    const OfflineNote(),
                  ],
                ),
              ),
            ],
          ),
        PlanCard(
          title: l.assets_values_list,
          children: [
            if (entries.isEmpty)
              CardNote(l.assets_values_emptyList)
            else
              for (final entry in entries)
                _EntryRow(
                  entry: entry,
                  // A curve point comes straight back while the estimate is on, so it has no
                  // Delete then (#151).
                  canWrite:
                      canWrite && !(entry.source == 'ESTIMATE' && asset.estimate == 'DEPRECIATION'),
                  // The last value is the asset's value: it cannot go.
                  canDelete: !busy && !onlyOne,
                  onDelete: () => onDelete(entry),
                ),
            if (canWrite && onlyOne) CardNote(l.assets_values_lastHint),
          ],
        ),
      ],
    );
  }
}

/// The step chart for one asset, with the range switch. Absent on a server with no such route.
class _Chart extends ConsumerWidget {
  const _Chart({
    required this.assetId,
    required this.currency,
    required this.range,
    required this.onRange,
  });

  final String assetId;
  final String currency;
  final MetalRange range;
  final ValueChanged<MetalRange> onRange;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final args = (id: assetId, range: range);
    final snapshot = ref.watch(assetValueHistoryProvider(args));
    if (valuesUnsupported(snapshot)) return const SizedBox.shrink();
    return PlanCard(
      title: l.assets_values_heading,
      children: [
        ValueRangeChips(range: range, onChanged: onRange),
        SnapshotView<AssetValueSeries>(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(assetValueHistoryProvider(args).notifier).refresh()),
          builder: (context, history, stale) {
            final drawn = stepPoints(history.points).length >= 2;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null)
                  Padding(
                    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
                    child: stale,
                  ),
                if (history.points.isEmpty)
                  CardNote(l.assets_values_empty)
                else if (!drawn)
                  CardNote(l.assets_values_onePoint)
                else ...[
                  const SizedBox(height: SpaceTokens.s3),
                  MonthsLineChart(
                    label: l.assets_values_chartLabel(history.name),
                    series: [valueLine(context, history, index: 0, currency: history.currency)],
                    scale: ChartScale.fit,
                    showKey: false,
                    yFormat: (wire) => context.money(Money.fromWire(wire, history.currency)),
                    unavailable: l.assets_values_empty,
                  ),
                  CardNote(
                    '${l.assets_values_steps} ${l.assets_history_currency(history.currency)}',
                  ),
                ],
              ],
            );
          },
        ),
      ],
    );
  }
}

class _EntryRow extends StatelessWidget {
  const _EntryRow({
    required this.entry,
    required this.canWrite,
    required this.canDelete,
    required this.onDelete,
  });

  final ValueEntry entry;
  final bool canWrite;
  final bool canDelete;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final amount = context.money(Money.fromWire(entry.value, entry.currency));
    final day = context.date(CalendarDate.parse(entry.date));
    final source = switch (entry.source) {
      'MANUAL' => l.assets_values_source_MANUAL,
      'INDEX' => l.assets_values_source_INDEX,
      'ESTIMATE' => l.assets_values_source_ESTIMATE,
      _ => l.assets_values_source_other,
    };
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: Row(
        children: [
          Expanded(
            child: MergeSemantics(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(amount, style: text.bodyLarge, textDirection: context.amountDirection),
                  Text(
                    '$day · $source',
                    style: text.bodySmall?.copyWith(color: context.colors.muted),
                  ),
                ],
              ),
            ),
          ),
          if (canWrite)
            TextButton(
              onPressed: canDelete ? onDelete : null,
              child: Semantics(
                label: l.assets_values_deleteFor(amount, day),
                excludeSemantics: true,
                child: Text(l.common_delete),
              ),
            ),
        ],
      ),
    );
  }
}
