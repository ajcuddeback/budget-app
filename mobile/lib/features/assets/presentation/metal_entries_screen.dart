import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/metal_history_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// `/more/assets/:id/entries` — a metal holding's dated Bought and Sold entries (assets.md,
/// *Bought and Sold entries*). The route takes the **id**, never a name.
///
/// - **The holding is the server's sum of its entries.** After a change the screen says what it now
///   is, from the server's own answer; the phone adds nothing up.
/// - **An entry is never edited**: a wrong one is deleted and entered again.
/// - **The server refuses an entry that would take the holding below zero on any date**, and the
///   refusal names the date. The weight is kept as the text typed and sent as a string.
/// - **A `VIEWER` reads the entries and sees no form and no Delete**; the server enforces it anyway.
class MetalEntriesScreen extends ConsumerStatefulWidget {
  const MetalEntriesScreen({required this.id, super.key});

  final String id;

  @override
  ConsumerState<MetalEntriesScreen> createState() => _MetalEntriesScreenState();
}

class _MetalEntriesScreenState extends ConsumerState<MetalEntriesScreen> {
  final _form = GlobalKey<FormState>();
  final _quantity = TextEditingController();
  MetalEntryKind _kind = MetalEntryKind.bought;
  CalendarDate? _date;
  String? _notice;
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _quantity.dispose();
    super.dispose();
  }

  CalendarDate _today() => CalendarDate.of(ref.read(clockProvider)());

  /// The server's own date rule: not after tomorrow, a day of slack for a household east of it.
  CalendarDate _latest() {
    final today = _today();
    final next = DateTime.utc(today.year, today.month, today.day + 1);
    return CalendarDate(next.year, next.month, next.day);
  }

  Future<void> _pickDate() async {
    final current = _date ?? _today();
    final picked = await showDatePicker(
      context: context,
      initialDate: current.forPicker,
      firstDate: DateTime(1900),
      lastDate: _latest().forPicker,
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

  Future<void> _add(Asset asset) async {
    if (_busy || !(_form.currentState?.validate() ?? false) || _offline()) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
    });
    try {
      final holding = await ref
          .read(metalEntriesWriterProvider)
          .add(
            widget.id,
            metalEntryBody(kind: _kind, date: _date ?? _today(), quantity: _quantity.text),
          );
      if (!mounted) return;
      _quantity.clear();
      setState(() => _notice = l.assets_entries_added(metalQuantityText(l, asset.unit, holding)));
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _delete(Asset asset, MetalEntry entry) async {
    if (_offline()) return;
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.assets_entries_delete_heading,
      message: l.assets_entries_delete_message(
        entryKindLabel(l, entry.kind),
        metalQuantityText(l, asset.unit, entry.quantity),
        context.date(CalendarDate.parse(entry.date)),
      ),
      action: l.assets_entries_delete_confirm,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _busy = true;
      _error = null;
      _notice = null;
    });
    try {
      await ref.read(metalEntriesWriterProvider).remove(widget.id, entry.id);
      // The quantity after a delete is the server's sum: read it, then say it.
      await ref.read(assetsProvider.notifier).refresh();
      final now = ref
          .read(assetsProvider)
          .data
          ?.content
          .where((a) => a.id == widget.id)
          .firstOrNull
          ?.quantity;
      if (mounted && now != null) {
        setState(() => _notice = l.assets_entries_removed(metalQuantityText(l, asset.unit, now)));
      }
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
    final entries = ref.watch(metalEntriesProvider(widget.id));
    final asset = assets.data?.content.where((a) => a.id == widget.id).firstOrNull;
    // Not here, or not a metal: the holding was deleted, or the link is stale.
    final missing =
        (assets.data != null && (asset == null || asset.kind != 'PRECIOUS_METAL')) ||
        (entries.data == null && entries.error?.status == 404);
    Future<void> refresh() => Future.wait([
      ref.read(assetsProvider.notifier).refresh(),
      ref.read(metalEntriesProvider(widget.id).notifier).refresh(),
    ]);
    return Screen(
      title: l.assets_entries_title,
      leading: IconButton(
        tooltip: l.assets_entries_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/assets'),
      ),
      onRefresh: refresh,
      body: missing
          ? PlanCard(title: l.assets_entries_title, children: [Sentence(l.assets_entries_notFound)])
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
              quantity: _quantity,
              kind: _kind,
              date: _date ?? _today(),
              onKind: (kind) => setState(() => _kind = kind),
              onDate: _pickDate,
              onAdd: () => _add(asset),
              onDelete: (entry) => _delete(asset, entry),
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
    required this.quantity,
    required this.kind,
    required this.date,
    required this.onKind,
    required this.onDate,
    required this.onAdd,
    required this.onDelete,
  });

  final Asset asset;
  final List<MetalEntry> entries;
  final Widget? stale;
  final bool canWrite;
  final String? notice;
  final AppError? error;
  final bool busy;
  final GlobalKey<FormState> form;
  final TextEditingController quantity;
  final MetalEntryKind kind;
  final CalendarDate date;
  final ValueChanged<MetalEntryKind> onKind;
  final VoidCallback onDate;
  final VoidCallback onAdd;
  final ValueChanged<MetalEntry> onDelete;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final held = asset.quantity;
    final failure = error;
    final limit = failure?.status == 409 && failure?.code == 'asset-limit-reached';
    final online = canWriteNow(ref);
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
          ],
        ),
        if (notice != null) Gutter(child: NoticeBanner(text: notice!, success: true)),
        if (failure != null)
          Gutter(
            child: NoticeBanner(
              icon: Icons.error_outline,
              text: limit
                  ? l.assets_entries_limit
                  : writeErrorText(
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
          PlanCard(
            title: l.assets_entries_add,
            children: [
              Form(
                key: form,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Semantics(
                      label: l.assets_entries_kind,
                      container: true,
                      child: SegmentedButton<MetalEntryKind>(
                        segments: [
                          for (final k in MetalEntryKind.values)
                            ButtonSegment(value: k, label: Text(entryKindLabel(l, k))),
                        ],
                        selected: {kind},
                        showSelectedIcon: false,
                        onSelectionChanged: (chosen) => onKind(chosen.first),
                      ),
                    ),
                    fieldGap,
                    InkWell(
                      onTap: onDate,
                      child: Semantics(
                        button: true,
                        label: '${l.assets_entries_date} ${context.date(date)}',
                        excludeSemantics: true,
                        child: InputDecorator(
                          decoration: InputDecoration(
                            labelText: l.assets_entries_date,
                            suffixIcon: const Icon(Icons.calendar_today_outlined),
                          ),
                          child: Text(context.date(date)),
                        ),
                      ),
                    ),
                    fieldGap,
                    TextFormField(
                      controller: quantity,
                      keyboardType: const TextInputType.numberWithOptions(decimal: true),
                      autocorrect: false,
                      enableSuggestions: false,
                      decoration: InputDecoration(
                        labelText:
                            '${l.assets_entries_quantity} (${unitLabel(l, asset.unit ?? 'TROY_OUNCE')})',
                      ),
                      validator: (value) => (value ?? '').trim().isEmpty
                          ? l.validation_required
                          : (isTypedQuantity(value!) ? null : l.assets_entries_quantityProblem),
                    ),
                    fieldGap,
                    FilledButton(
                      onPressed: busy || !online ? null : onAdd,
                      child: Text(busy ? l.common_saving : l.assets_entries_save),
                    ),
                    const OfflineNote(),
                  ],
                ),
              ),
            ],
          ),
        PlanCard(
          title: l.assets_entries_list,
          children: [
            if (entries.isEmpty)
              CardNote(l.assets_entries_empty)
            else
              for (final entry in entries)
                _EntryRow(
                  asset: asset,
                  entry: entry,
                  canWrite: canWrite,
                  busy: busy,
                  onDelete: () => onDelete(entry),
                ),
          ],
        ),
      ],
    );
  }
}

class _EntryRow extends StatelessWidget {
  const _EntryRow({
    required this.asset,
    required this.entry,
    required this.canWrite,
    required this.busy,
    required this.onDelete,
  });

  final Asset asset;
  final MetalEntry entry;
  final bool canWrite;
  final bool busy;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final kind = entryKindLabel(l, entry.kind);
    final quantity = metalQuantityText(l, asset.unit, entry.quantity);
    final day = context.date(CalendarDate.parse(entry.date));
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
                  Text('$kind $quantity', style: text.bodyLarge),
                  Text(day, style: text.bodySmall?.copyWith(color: context.colors.muted)),
                ],
              ),
            ),
          ),
          if (canWrite)
            TextButton(
              onPressed: busy ? null : onDelete,
              child: Semantics(
                label: l.assets_entries_deleteFor(kind, quantity, day),
                excludeSemantics: true,
                child: Text(l.common_delete),
              ),
            ),
        ],
      ),
    );
  }
}
