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
import 'package:budget_owl/features/accounts/presentation/accounts_screen.dart'
    show subjectAndMessage;
import 'package:budget_owl/features/bills/data/bills_repository.dart'
    show BillsQuery, billsProvider, periodSummaryProvider;
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/data/fix_left.dart';
import 'package:budget_owl/features/envelopes/domain/budget.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/envelopes/presentation/budget_cards.dart';
import 'package:budget_owl/features/envelopes/presentation/entry_sheet.dart';
import 'package:budget_owl/features/envelopes/presentation/envelope_log_sheet.dart';
import 'package:budget_owl/features/envelopes/presentation/envelope_sheet.dart';
import 'package:budget_owl/features/insights/data/reports_repository.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart';
import 'package:budget_owl/shared/widgets/month_picker.dart';
import 'package:budget_owl/shared/widgets/owl_note.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/spending_by_category.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// **Budget, This month** (envelopes.md, *Redesign (A)*): what is still free, the month's envelopes
/// as jars, where the money went and the bills still to pay. The web's `EnvelopesPage`.
///
/// - **Each card reads on its own**, so one failed read stays in its card: *Couldn't load this* and
///   Try again. Loading shows shapes in the sunk surface. Every figure is the server's.
/// - **`remaining` is the headline on every envelope**, and an overspent one says *Over by*.
/// - **The owl offers one fix**: the envelope furthest over, raised to what was spent, this month
///   only. It moves no money and says so (CLAUDE.md rule 13), and it can be undone. *Leave it* hides
///   it on this phone.
/// - **Tapping an envelope opens its log** in a sheet, with its actions and every entry's source.
/// - **A fresh month** offers last month's envelopes in one go, stopping at the first refusal and
///   saying which were repeated.
/// - **A `VIEWER` sees no write control.** The API refuses one regardless.
class EnvelopesScreen extends ConsumerStatefulWidget {
  const EnvelopesScreen({this.period, super.key});

  /// The month asked for, `YYYY-MM` (Bills & income's Envelopes line); else the opening rule.
  final String? period;

  @override
  ConsumerState<EnvelopesScreen> createState() => _EnvelopesScreenState();
}

enum _ArchivedAction { unarchive, delete }

enum _EntryAction { edit, delete }

/// The owl's raise, shown until it is undone or the month changes.
typedef _Raised = ({Envelope envelope, String previousAmount});

class _EnvelopesScreenState extends ConsumerState<EnvelopesScreen> {
  /// The month shown. Chosen once, when the periods arrive (or fail to); moved by the switcher.
  String? _period;
  bool _showArchived = false;
  String? _notice;
  String? _actionError;
  String? _actionSubject;

  /// The repeat-all outcome, said beside the fresh month.
  String? _repeatNotice;
  bool _repeatingAll = false;
  bool _busy = false;
  _Raised? _raised;

  void _clear() {
    _notice = null;
    _actionError = null;
    _actionSubject = null;
    _repeatNotice = null;
  }

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _clear();
        _notice = notice;
      });
    }
  }

  void _offline() => setState(() {
    _clear();
    _actionError = writesOffNow(context, ref);
  });

  void _goTo(String period) => setState(() {
    _clear();
    _period = period;
    _raised = null;
  });

  void _failed(String subject, AppError error) {
    if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
    if (mounted) {
      setState(() {
        _actionError = writeFailureText(context, ref, error);
        _actionSubject = subject;
      });
    }
  }

  Future<void> _run(String subject, Future<void> Function() action, String notice) async {
    setState(_clear);
    try {
      await action();
      _said(notice);
    } on AppError catch (error) {
      _failed(subject, error);
    }
  }

  String get _thisMonth => currentPeriod(ref.read(clockProvider)());

  Future<void> _add(String period, String currency) async {
    setState(_clear);
    final saved = await showEnvelopeSheet(
      context,
      period: period,
      currency: currency,
      categories: ref.read(categoriesProvider).data ?? const [],
    );
    if (saved == null || !mounted) return;
    // A new envelope may be for another month: follow it there, rather than leave the person
    // looking at a list it is not in.
    setState(() => _period = saved.period);
    _said(saved.notice);
  }

  /// "Add envelope to this month": always the current month, whichever one is on screen.
  Future<void> _addToThisMonth(String currency) async {
    setState(_clear);
    final saved = await showEnvelopeSheet(
      context,
      period: _thisMonth,
      currency: currency,
      categories: ref.read(categoriesProvider).data ?? const [],
      quick: true,
    );
    if (saved == null || !mounted) return;
    setState(() => _period = saved.period);
    _said(saved.notice);
  }

  Future<void> _logSpend(Envelope envelope, {EnvelopeEntry? editing}) async {
    setState(_clear);
    _said(await showEntrySheet(context, envelope: envelope, editing: editing));
  }

  Future<void> _edit(Envelope envelope) async {
    setState(_clear);
    final saved = await showEnvelopeSheet(
      context,
      period: envelope.period,
      currency: envelope.currency,
      categories: ref.read(categoriesProvider).data ?? const [],
      editing: envelope,
    );
    _said(saved?.notice);
  }

  Future<void> _stop(Envelope envelope) async {
    final from = await _stopFrom(envelope);
    if (from == null || !mounted) return;
    await _run(
      envelope.name,
      () => ref.read(envelopesWriterProvider).stopRepeating(envelope, from),
      context.l10n.envelopes_stopped,
    );
  }

  Future<void> _archive(Envelope envelope) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.envelopes_archiveHeading(envelope.name),
      message: l.envelopes_archiveMessage,
      action: l.envelopes_archive,
    );
    if (!confirmed || !mounted) return;
    await _run(
      envelope.name,
      () => ref.read(envelopesWriterProvider).archive(envelope),
      l.envelopes_archived,
    );
  }

  Future<void> _delete(Envelope envelope) async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.envelopes_deleteHeading(envelope.name),
      // Says what goes and what stays: the transactions are what somebody is afraid of.
      message: l.envelopes_deleteMessage('${envelope.entryCount}'),
      action: l.common_delete,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    await _run(
      envelope.name,
      () => ref.read(envelopesWriterProvider).delete(envelope),
      l.envelopes_deleted,
    );
  }

  /// An archived envelope's row: Restore, or Delete.
  Future<void> _archivedActions(Envelope envelope) async {
    final l = context.l10n;
    final choice = await showRowActions<_ArchivedAction>(
      context,
      title: l.transactions_actionsFor(envelope.name),
      online: ref.read(reachabilityProvider).canWrite,
      actions: [
        RowAction(_ArchivedAction.unarchive, Icons.unarchive_outlined, l.envelopes_unarchive),
        RowAction(_ArchivedAction.delete, Icons.delete_outline, l.common_delete, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _ArchivedAction.unarchive:
        await _run(
          envelope.name,
          () => ref.read(envelopesWriterProvider).unarchive(envelope),
          l.envelopes_unarchived,
        );
      case _ArchivedAction.delete:
        await _delete(envelope);
    }
  }

  /// Whether this month of a repeat is followed by more: only then is there something to stop.
  bool _repeatsOn(Envelope envelope) {
    final until = envelope.repeatsUntil;
    return envelope.repeats && (until == null || until.compareTo(_thisMonth) >= 0);
  }

  String? _repeatsLabel(Envelope envelope) {
    if (!envelope.repeats) return null;
    final l = context.l10n;
    final until = envelope.repeatsUntil;
    return until == null
        ? l.envelopes_repeats
        : l.envelopes_repeatsUntil(periodName(until, context.localeName));
  }

  /// "Stop repeating": the first month without it, from this month on — never a past one.
  Future<String?> _stopFrom(Envelope envelope) {
    final l = context.l10n;
    final thisMonth = _thisMonth;
    final next = shiftPeriod(envelope.period, 1);
    var from = next.compareTo(thisMonth) < 0 ? thisMonth : next;
    return showDialog<String>(
      context: context,
      builder: (dialog) => StatefulBuilder(
        builder: (dialog, setInner) => AlertDialog(
          title: Text(l.envelopes_stopTitle(envelope.name)),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(l.envelopes_stopFrom, style: Theme.of(dialog).textTheme.labelLarge),
              Row(
                children: [
                  IconButton(
                    tooltip: l.envelopes_previousMonth,
                    icon: const Icon(Icons.chevron_left),
                    onPressed: from.compareTo(thisMonth) > 0
                        ? () => setInner(() => from = shiftPeriod(from, -1))
                        : null,
                  ),
                  Expanded(
                    child: Text(periodName(from, dialog.localeName), textAlign: TextAlign.center),
                  ),
                  IconButton(
                    tooltip: l.envelopes_nextMonth,
                    icon: const Icon(Icons.chevron_right),
                    onPressed: () => setInner(() => from = shiftPeriod(from, 1)),
                  ),
                ],
              ),
              Text(l.envelopes_stopHint, style: Theme.of(dialog).textTheme.bodySmall),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.of(dialog).pop(), child: Text(l.common_cancel)),
            FilledButton(
              onPressed: () => Navigator.of(dialog).pop(from),
              child: Text(l.envelopes_stopRepeating),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _entryActions(Envelope envelope, EnvelopeEntry entry) async {
    final l = context.l10n;
    final choice = await showRowActions<_EntryAction>(
      context,
      title: l.envelopes_editEntryTitle,
      online: ref.read(reachabilityProvider).canWrite,
      actions: [
        RowAction(_EntryAction.edit, Icons.edit_outlined, l.common_edit),
        RowAction(_EntryAction.delete, Icons.delete_outline, l.common_delete, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _EntryAction.edit:
        await _logSpend(envelope, editing: entry);
      case _EntryAction.delete:
        final account = entry.paidFromAccountName;
        final confirmed = await confirmAction(
          context,
          heading: l.envelopes_deleteEntryHeading,
          // Says that the transaction goes too, before a balance moves.
          message: entry.recordedTransaction && account != null
              ? l.envelopes_deleteRecordedEntryMessage(envelope.name, account)
              : l.envelopes_deleteEntryMessage(envelope.name),
          action: l.common_delete,
          destructive: true,
        );
        if (confirmed) {
          await _run(
            envelope.name,
            () => ref.read(envelopesWriterProvider).deleteEntry(envelope, entry),
            l.envelopes_entryDeleted,
          );
        }
    }
  }

  Future<void> _openLog(Envelope envelope, {required bool canWrite}) {
    setState(_clear);
    return showEnvelopeLog(
      context,
      envelope: envelope,
      canWrite: canWrite,
      actions: EnvelopeLogActions(
        logSpend: (e) => unawaited(_logSpend(e)),
        edit: (e) => unawaited(_edit(e)),
        stopRepeating: (e) => unawaited(_stop(e)),
        archive: (e) => unawaited(_archive(e)),
        delete: (e) => unawaited(_delete(e)),
        entry: (e, entry) => unawaited(_entryActions(e, entry)),
        offline: _offline,
        repeatsOn: _repeatsOn,
        repeatsLabel: _repeatsLabel,
      ),
    );
  }

  // ------------------------------------------------------------------------ the owl's one fix

  /// *Raise to {spent}*: this month's amount becomes what was spent. A planning figure only.
  Future<void> _raise(Envelope envelope) async {
    if (!ref.read(reachabilityProvider).canWrite) return _offline();
    setState(() {
      _clear();
      _busy = true;
    });
    try {
      final after = await ref
          .read(envelopesWriterProvider)
          .setThisMonth(envelope, wireOf(envelope.spent));
      if (mounted) setState(() => _raised = (envelope: after, previousAmount: envelope.amountWire));
    } on AppError catch (error) {
      _failed(envelope.name, error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Undo: the amount it had, this month only, against the version the raise left.
  Future<void> _undoRaise(_Raised raised) async {
    if (!ref.read(reachabilityProvider).canWrite) return _offline();
    final l = context.l10n;
    setState(() {
      _clear();
      _busy = true;
    });
    final e = raised.envelope;
    try {
      await ref.read(envelopesWriterProvider).setThisMonth(e, raised.previousAmount);
      if (!mounted) return;
      setState(() => _raised = null);
      _said(
        l.budget_fix_undone(
          e.name,
          context.money(Money.fromWire(raised.previousAmount, e.currency)),
        ),
      );
    } on AppError catch (error) {
      _failed(e.name, error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  // ------------------------------------------------------------------------ a fresh month

  /// *Repeat August's 4 envelopes*: one after another, stopping at the first refusal and saying
  /// which were repeated, so nobody is left guessing which of a burst of requests landed.
  Future<void> _repeatOffered(List<Envelope> offered) async {
    if (!ref.read(reachabilityProvider).canWrite) return _offline();
    final l = context.l10n;
    setState(() {
      _clear();
      _repeatingAll = true;
    });
    final writer = ref.read(envelopesWriterProvider);
    final result = await repeatAll(offered, writer.repeat);
    if (!mounted) return;
    setState(() => _repeatingAll = false);
    final failedOn = result.failedOn;
    if (failedOn == null) {
      _said(l.budget_fresh_repeated);
      return;
    }
    final error = result.error;
    setState(() {
      _repeatNotice = result.repeated.isEmpty
          ? l.budget_fresh_stoppedFirst(failedOn)
          : l.budget_fresh_stoppedAt(failedOn, result.repeated.join(', '));
      if (error is AppError) {
        if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
        _actionError = writeFailureText(context, ref, error);
        _actionSubject = failedOn;
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final membership = ref.watch(signedInProvider)?.membership;
    final canWrite = membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final periods = ref.watch(envelopePeriodsProvider);
    final asked = widget.period;
    if (_period == null && asked != null && RegExp(r'^\d{4}-(0[1-9]|1[0-2])$').hasMatch(asked)) {
      _period = asked;
    } else if (_period == null && (periods.hasValue || periods.hasError)) {
      // Decided once, before anything is read for a month — offline, the current one.
      _period = openingPeriod(periods.value ?? const [], currentPeriod(ref.read(clockProvider)()));
    }
    final period = _period;
    final currency = membership?.baseCurrency ?? '';

    return Screen(
      title: l.budget_title,
      onRefresh: period == null ? null : () => _refresh(YearMonth.parse(period)),
      actions: [
        if (canWrite && period != null)
          TextButton.icon(
            onPressed: online ? () => _add(period, currency) : _offline,
            style: online ? null : TextButton.styleFrom(foregroundColor: c.muted),
            icon: const Icon(Icons.add),
            label: Text(l.budget_newEnvelope),
          ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.budget_lede),
          if (period == null)
            const Gutter(child: LoadingShape())
          else
            ..._month(context, period, canWrite: canWrite, online: online, currency: currency),
        ],
      ),
    );
  }

  Future<void> _refresh(YearMonth month) => Future.wait([
    ref.read(periodSummaryProvider(month).notifier).refresh(),
    ref.read(envelopesProvider(month.wire).notifier).refresh(),
    ref.read(spendingByCategoryProvider((month: month.wire, tagId: null)).notifier).refresh(),
    ref.read(billsProvider(BillsQuery(month)).notifier).refresh(),
  ]);

  List<Widget> _month(
    BuildContext context,
    String period, {
    required bool canWrite,
    required bool online,
    required String currency,
  }) {
    final l = context.l10n;
    final month = YearMonth.parse(period);
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final summary = ref.watch(periodSummaryProvider(month));
    final envelopes = ref.watch(envelopesProvider(period));
    final spending = ref.watch(spendingByCategoryProvider((month: period, tagId: null)));
    final bills = ref.watch(billsProvider(BillsQuery(month)));
    final stale = _staleOf([summary, envelopes, spending, bills]);
    final error = _actionError;
    final wide = MediaQuery.sizeOf(context).width >= CardGrid.twoColumns;

    final spendingCard = BudgetCard(
      title: l.budget_spending_heading,
      trailing: TextButton(
        onPressed: () => context.go('/more/insights'),
        child: Text(l.nav_insights),
      ),
      child: CardRead(
        snapshot: spending,
        onRetry: () => unawaited(
          ref.read(spendingByCategoryProvider((month: period, tagId: null)).notifier).refresh(),
        ),
        builder: (context, report) => SpendingByCategoryView(report: report, period: month),
      ),
    );
    final billsCard = BudgetCard(
      title: l.budget_bills_heading,
      child: CardRead(
        snapshot: bills,
        onRetry: () => unawaited(ref.read(billsProvider(BillsQuery(month)).notifier).refresh()),
        builder: (context, page) => BillsMonthCard(page: page, onAll: () => context.go('/bills')),
      ),
    );

    return [
      Gutter(
        child: Wrap(
          spacing: SpaceTokens.s2,
          runSpacing: SpaceTokens.s2,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            MonthSwitcher(month: month, onChanged: (next) => _goTo(next.wire)),
            if (period != _thisMonth)
              OutlinedButton(
                onPressed: () => _goTo(_thisMonth),
                child: Text(l.envelopes_thisMonth),
              ),
          ],
        ),
      ),
      if (canWrite)
        Gutter(
          child: Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton.icon(
              onPressed: online ? () => _addToThisMonth(currency) : _offline,
              icon: const Icon(Icons.add),
              label: Text(l.envelopes_addToThisMonth),
            ),
          ),
        ),
      if (stale != null)
        Gutter(
          child: StaleBanner(fetchedAt: stale.fetchedAt!, error: stale.error!),
        ),
      if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
      if (error != null)
        Gutter(child: NoticeBanner(text: subjectAndMessage(_actionSubject, error))),

      // Still free: the summary's left, never re-derived.
      BudgetCard(
        label: l.budget_free_label,
        child: CardRead(
          snapshot: summary,
          shapeHeight: SpaceTokens.s14 * 3,
          onRetry: () => unawaited(ref.read(periodSummaryProvider(month).notifier).refresh()),
          builder: (context, s) => StillFreeCard(summary: s, today: today),
        ),
      ),

      Overline(l.budget_envelopes_heading),
      ..._envelopes(
        context,
        envelopes,
        period,
        canWrite: canWrite,
        online: online,
        currency: currency,
      ),

      if (wide)
        Padding(
          padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(child: spendingCard),
              Expanded(child: billsCard),
            ],
          ),
        )
      else ...[
        spendingCard,
        billsCard,
      ],

      ..._archived(context, envelopes.data, canWrite: canWrite),
    ];
  }

  List<Widget> _envelopes(
    BuildContext context,
    Snapshot<EnvelopePage> snapshot,
    String period, {
    required bool canWrite,
    required bool online,
    required String currency,
  }) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final page = snapshot.data;
    final note = text.bodySmall?.copyWith(color: c.ink2);
    final active = [
      for (final e in page?.envelopes ?? const <Envelope>[])
        if (!e.archived) e,
    ];
    final offered = page?.couldRepeat ?? const <Envelope>[];
    final repeatNotice = _repeatNotice;

    final heading = <Widget>[
      if (page != null && active.isNotEmpty)
        Gutter(
          child: Text(
            l.budget_envelopes_leftOf(
              context.money(page.totalRemaining),
              context.money(page.totalAllocated),
            ),
            style: text.titleMedium,
          ),
        ),
      Lede(l.budget_envelopes_lede),
      if (repeatNotice != null)
        Gutter(
          child: Semantics(liveRegion: true, child: Text(repeatNotice, style: text.bodyMedium)),
        ),
    ];

    if (page == null) {
      return [
        ...heading,
        Gutter(
          child: CardRead<EnvelopePage>(
            snapshot: snapshot,
            onRetry: () => unawaited(ref.read(envelopesProvider(period).notifier).refresh()),
            builder: (_, _) => const SizedBox.shrink(),
          ),
        ),
      ];
    }

    if (active.isEmpty) {
      return [
        ...heading,
        FreshMonthCard(
          period: period,
          offered: offered,
          canWrite: canWrite,
          busy: _repeatingAll,
          onRepeatAll: () => unawaited(_repeatOffered(offered)),
          onAdd: online ? () => unawaited(_add(period, currency)) : _offline,
        ),
      ];
    }

    final raised = _raised;
    final left = ref.watch(fixLeftProvider);
    final worst = furthestOver(active);
    final fix = raised == null && worst != null && !left.contains(worst.id) ? worst : null;

    return [
      ...heading,
      if (raised != null)
        Gutter(
          child: Semantics(
            liveRegion: true,
            child: OwlNote(
              tone: OwlNoteTone.brand,
              mood: OwlMood.happy,
              title: l.budget_fix_raised(
                raised.envelope.name,
                context.money(raised.envelope.amount),
              ),
              actions: [
                if (canWrite)
                  OutlinedButton(
                    onPressed: _busy ? null : () => unawaited(_undoRaise(raised)),
                    child: Text(l.budget_fix_undo),
                  ),
              ],
            ),
          ),
        )
      else if (fix != null)
        Gutter(
          child: OwlNote(
            title: l.budget_fix_over(
              fix.name,
              context.money(Money(fix.remaining.amount.abs(), fix.currency)),
            ),
            text: l.budget_fix_noMoneyMoves,
            actions: [
              if (canWrite) ...[
                FilledButton(
                  onPressed: _busy ? null : () => unawaited(_raise(fix)),
                  child: Text(l.budget_fix_raise(context.money(fix.spent))),
                ),
                OutlinedButton(
                  onPressed: () => unawaited(ref.read(fixLeftProvider.notifier).leave(fix.id)),
                  child: Text(l.budget_fix_leave),
                ),
              ],
            ],
          ),
        ),
      if (canWrite && offered.isNotEmpty) ...[
        // Last month's single envelopes that this month has none like (ADR-0051).
        Overline(l.envelopes_offerHeading),
        Lede(l.envelopes_offerBody(periodName(period, context.localeName))),
        for (final envelope in offered)
          Gutter(
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text('${envelope.name} · ${context.money(envelope.amount)}'),
                OutlinedButton(
                  onPressed: online
                      ? () => unawaited(
                          _run(
                            envelope.name,
                            () => ref.read(envelopesWriterProvider).repeat(envelope),
                            l.envelopes_repeated,
                          ),
                        )
                      : _offline,
                  child: Text(l.envelopes_offerAction(envelope.name)),
                ),
              ],
            ),
          ),
      ],
      CardGrid(
        children: [
          for (final envelope in active)
            EnvelopeCard(
              envelope: envelope,
              onTap: () => unawaited(_openLog(envelope, canWrite: canWrite)),
            ),
          if (canWrite)
            AddEnvelopeCard(onTap: online ? () => unawaited(_add(period, currency)) : _offline),
        ],
      ),
      Gutter(child: Text(l.budget_envelopes_jarNote, style: note)),
    ];
  }

  /// Archived envelopes, at the bottom and folded.
  List<Widget> _archived(BuildContext context, EnvelopePage? page, {required bool canWrite}) {
    final l = context.l10n;
    final archived = [
      for (final e in page?.envelopes ?? const <Envelope>[])
        if (e.archived) e,
    ];
    if (archived.isEmpty) return const [];
    return [
      Overline(l.envelopes_archivedHeading),
      Gutter(
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: OutlinedButton(
            onPressed: () => setState(() => _showArchived = !_showArchived),
            child: Text(
              _showArchived
                  ? l.envelopes_hideArchived('${archived.length}')
                  : l.envelopes_showArchived('${archived.length}'),
            ),
          ),
        ),
      ),
      if (_showArchived) ...[
        Lede(l.envelopes_archivedNote),
        for (var i = 0; i < archived.length; i++)
          _ArchivedRow(
            envelope: archived[i],
            first: i == 0,
            last: i == archived.length - 1,
            onTap: canWrite ? () => unawaited(_archivedActions(archived[i])) : null,
          ),
      ],
    ];
  }
}

/// The oldest copy shown that a refresh failed to replace, if any: one label for the screen, not
/// one per card.
Snapshot<Object?>? _staleOf(List<Snapshot<Object?>> parts) {
  Snapshot<Object?>? oldest;
  for (final part in parts) {
    if (!part.isStale) continue;
    if (oldest == null || part.fetchedAt!.isBefore(oldest.fetchedAt!)) oldest = part;
  }
  return oldest;
}

class _ArchivedRow extends StatelessWidget {
  const _ArchivedRow({
    required this.envelope,
    required this.first,
    required this.last,
    required this.onTap,
  });

  final Envelope envelope;
  final bool first;
  final bool last;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final figures = '${context.money(envelope.spent)} / ${context.money(envelope.amount)}';
    return GroupedRow(
      title: envelope.name,
      semanticLabel: '${envelope.name}, $figures',
      muted: true,
      first: first,
      last: last,
      onTap: onTap,
      lines: [RowLine(figures)],
    );
  }
}
