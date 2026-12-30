import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/help_toggle.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/domain/card_payment.dart';
import 'package:nightjar/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/follow_card.dart';
import 'package:nightjar/features/debt/domain/history.dart';
import 'package:nightjar/features/debt/domain/history_view.dart';
import 'package:nightjar/features/debt/domain/plan_view.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/domain/planned_extra_view.dart';
import 'package:nightjar/features/debt/domain/requests.dart';
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/features/debt/presentation/debt_sheet.dart';
import 'package:nightjar/features/debt/presentation/log_payment_sheet.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_actions.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_sheet.dart';
import 'package:nightjar/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/said.dart';
import 'package:nightjar/shared/snapshots.dart';
import 'package:nightjar/shared/widgets/grouped_row.dart' show RowAction, showRowActions;
import 'package:nightjar/shared/widgets/hero_card.dart';
import 'package:nightjar/shared/widgets/months_line_chart.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';
import 'package:nightjar/shared/year_month.dart';

/// Debt plan — in what order do I attack these, and when am I free? (debt-plan.md, `/debt-plan`)
///
/// The phone shows the plan's order as **the ladder** (the mobile artboard), and the rest as the
/// web does: the monthly commitment, the order of attack, the chart, **both** strategies side by
/// side with the what-if, and the counted-once footer. The rules that would otherwise render as a
/// lie: both strategies always drawn; a negative extra in words; a rate that is not derivable never
/// 0%; a stale balance asks for a statement; the empty state shows no chart, no $0 and no debt-free
/// date; and a `VIEWER` gets no control at all.
class DebtPlanScreen extends ConsumerStatefulWidget {
  const DebtPlanScreen({super.key});

  @override
  ConsumerState<DebtPlanScreen> createState() => _DebtPlanScreenState();
}

typedef _Page = ({Plan plan, DebtList debts});

enum _More { follow, remove }

class _DebtPlanScreenState extends ConsumerState<DebtPlanScreen> {
  /// Show N archived is open.
  bool _showArchived = false;

  /// **More** on a row: Follow the linked card where a card may be followed (it opens on the
  /// debt's page, where both balances are shown), and Remove from plan on every debt.
  Future<void> _more(Debt debt) async {
    final l = context.l10n;
    final every = ref.read(allDebtsProvider).data?.debts ?? const <Debt>[];
    final accounts = ref.read(accountsProvider).data ?? const <Account>[];
    final choice = await showRowActions<_More>(
      context,
      title: l.transactions_actionsFor(debt.name),
      online: canWriteNowFrom(ref),
      actions: [
        if (followCandidates(debt, accounts, every).isNotEmpty)
          RowAction(_More.follow, Icons.credit_card_outlined, l.debt_follow_action),
        RowAction(_More.remove, Icons.archive_outlined, l.debt_archive_remove),
      ],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _More.follow:
        context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}?follow=ask');
      case _More.remove:
        if (_offline()) return;
        final sure = await confirmAction(
          context,
          heading: l.debt_archive_confirmTitle(debt.name),
          message: l.debt_archive_confirmBody,
          action: l.debt_archive_remove,
        );
        if (sure && mounted) {
          await _archiveWrite(
            () => ref.read(debtWriterProvider).archive(debt),
            l.debt_archive_removed,
          );
        }
    }
  }

  /// Put back: it returns to the plan. Losing nothing, it does not ask first.
  Future<void> _putBack(Debt debt) async {
    if (_offline()) return;
    final l = context.l10n;
    await _archiveWrite(
      () => ref.read(debtWriterProvider).unarchive(debt),
      l.debt_archive_putBackDone,
    );
  }

  Future<void> _archiveWrite(Future<void> Function() request, String done) async {
    setState(() {
      _actionError = null;
      _notice = null;
    });
    try {
      await request();
      if (mounted) setState(() => _notice = done);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  final _amountForm = GlobalKey<FormState>();
  final _amount = TextEditingController();
  bool _editingAmount = false;
  bool _saving = false;
  String? _notice;
  AppError? _actionError;

  /// What was just moved and where it landed, for the live region.
  String _announcement = '';

  /// The Actual line's range, and whether every passed month is listed (#73).
  PlanHistoryRange _range = PlanHistoryRange.all;
  bool _paidAll = false;

  /// The history last read, kept while another range loads so the chart does not jump back to its
  /// old shape for a moment. Dropped for good on a 404 or a failed read: the chart is then exactly
  /// what it was before the history existed.
  PlanHistory? _history;

  @override
  void dispose() {
    _amount.dispose();
    super.dispose();
  }

  bool _offline() {
    if (canWriteNowFrom(ref)) return false;
    setState(() {
      _actionError = const AppError.offline();
      _notice = null;
    });
    return true;
  }

  /// One plan write: a strategy, the order or the amount. A `409` is said and the page re-reads,
  /// so two members arranging one ladder collide rather than one silently winning.
  Future<bool> _savePlan(Map<String, Object?> body, {String? notice, String? announce}) async {
    if (_offline()) return false;
    setState(() {
      _saving = true;
      _actionError = null;
      _notice = null;
      _announcement = '';
    });
    try {
      await ref.read(debtWriterProvider).updatePlan(body);
      if (mounted) {
        setState(() {
          _notice = notice;
          _announcement = announce ?? '';
        });
      }
      return true;
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _actionError = error);
      return false;
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _choose(Plan plan, DebtList debts, Strategy strategy) async {
    if (plan.strategy == strategy.wire || _saving) return;
    final l = context.l10n;
    // Your own order starts from the order on screen; otherwise every debt arrives unplaced and the
    // first move is made against an order nobody saw.
    final body = strategy == Strategy.custom
        ? customOrderBody(plan.version, rankedOrder(plan, debts, formatsOf(context)))
        : strategyBody(plan.version, strategy);
    await _savePlan(body, notice: l.debt_strategySaved);
  }

  Future<void> _move(Plan plan, DebtList debts, String currency, LadderRow row, int by) async {
    final f = formatsOf(context);
    final order = movedOrder(plan, debts, currency, row.debt.id, by, f);
    if (order == null || _saving) return;
    final l = context.l10n;
    final rung = order.indexOf(row.debt.id) + 1;
    final of = ladderOf(plan.currencies.firstWhere((g) => g.currency == currency), debts, f).length;
    await _savePlan(
      customOrderBody(plan.version, order),
      announce: l.debt_movedTo(row.debt.name, f.count(rung), f.count(of)),
    );
  }

  Future<void> _saveAmount(Plan plan) async {
    if (!(_amountForm.currentState?.validate() ?? false)) return;
    final typed = _amount.text.trim();
    if (sameAmount(typed, plan.extraAmount)) {
      setState(() => _editingAmount = false);
      return;
    }
    final l = context.l10n;
    final saved = await _savePlan(
      extraAmountBody(plan.version, typed),
      notice: l.debt_extraAmountSaved,
    );
    if (saved && mounted) setState(() => _editingAmount = false);
  }

  Future<void> _openSheet({required String currency, Debt? debt}) async {
    if (_offline()) return;
    final bills = ref.read(billsProvider(_activeBills(ref))).data?.content ?? const <Bill>[];
    final accounts = ref.read(accountsProvider).data ?? const <Account>[];
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(
      context,
      DebtSheet(debt: debt, accounts: accounts, bills: bills, currency: currency),
    );
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// *Pay extra on {name}* from the plan: the debt page's own form, opened here rather than a screen
  /// away (#68). For a card the plan reads from its account it is *Pay a card* for that card, its
  /// planned extra counted (#172). The server refuses a `VIEWER`; the row offers it nothing.
  /// [extraId] is the planned extra a row's *I've paid it* names (#186): the payment counts toward
  /// that row, not the month's first.
  Future<void> _payExtra(Debt debt, [String? extraId]) async {
    if (_offline()) return;
    final accounts = ref.read(accountsProvider).data ?? const <Account>[];
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final card = debt.balanceFromAccount ? debt.accountId : null;
    final said = card != null
        ? await showPayACardSheet(context, cardId: card, countExtra: true, pickedExtraId: extraId)
        : await openSheet(
            context,
            LogPaymentSheet(debt: debt, accounts: accounts, payExtra: true, pickedExtraId: extraId),
          );
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// *Pay a card*: the same sheet Transactions opens, no card chosen (#66).
  Future<void> _payCards() async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await showPayACardSheet(context);
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// *Plan one*: the planned-extra sheet the debt page and the Budget open, this month, the debt
  /// choosable with *Let the plan decide* first. The same request as ever (#68).
  Future<void> _planOne(String currency) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(
      context,
      PlannedExtraSheet(
        month: currentPeriod(ref.read(clockProvider)()).wire,
        pickDebt: true,
        currency: currency,
      ),
    );
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// *Change* on a planned extra (#124): the debt page's sheet, the debt choosable.
  Future<void> _editExtra(PlannedExtra row) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await editPlannedExtraSheet(context, ref, row);
    if (said != null && mounted) setState(() => _notice = said);
  }

  /// *Delete* on an upcoming planned extra: asks first; the server's refusal is said as on the
  /// debt page. The plan re-reads on success.
  Future<void> _deleteExtra(PlannedExtra row) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final outcome = await confirmDeletePlannedExtra(context, ref, row);
    if (!mounted) return;
    setState(() {
      if (outcome.said != null) _notice = outcome.said;
      if (outcome.error != null) _actionError = outcome.error;
    });
  }

  /// What the history read has to show. **Failure-tolerant**: a server a release behind (404) and a
  /// read that fails both leave the chart as it was, with no range switch and no error.
  PlanHistory? _historyOf(Snapshot<PlanHistory> snapshot) {
    if (snapshot.error?.status == 404) return _history = null;
    final data = snapshot.data;
    if (data != null) return _history = data;
    // Still on its way: keep what was shown. An error with nothing to show is the old chart.
    return snapshot.error == null ? _history : (_history = null);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final planSnapshot = ref.watch(debtPlanProvider);
    final debtsSnapshot = ref.watch(debtsProvider);
    // The two lists the add and edit sheet offers as links, read with the page so the sheet opens
    // with them. A failure here costs a link, never the plan.
    ref
      ..watch(billsProvider(_activeBills(ref)))
      ..watch(accountsProvider);
    // Removed from the plan, for Show archived; never a reason to hold the plan up.
    final archived = [...?ref.watch(allDebtsProvider).data?.debts.where((debt) => debt.archived)];
    final page = combineSnapshots<_Page>([
      planSnapshot,
      debtsSnapshot,
    ], () => (plan: planSnapshot.data!, debts: debtsSnapshot.data!));
    final plan = planSnapshot.data;
    final whatIf = plan == null ? null : whatIfAmount(plan);
    // Its own read, failure-tolerant: a sentence must never hold the plan up.
    final alternative = whatIf == null ? null : ref.watch(whatIfProvider(whatIf)).data;
    final error = _actionError;
    final history = _historyOf(ref.watch(planHistoryProvider(_range)));
    final now = ref.watch(clockProvider)();

    return Screen(
      title: l.debt_title,
      onRefresh: () => Future.wait([
        ref.read(debtPlanProvider.notifier).refresh(),
        ref.read(debtsProvider.notifier).refresh(),
        ref.read(planHistoryProvider(_range).notifier).refresh(),
      ]),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.debt_lede),
          // Always in the tree: a live region must exist before its text changes.
          Semantics(liveRegion: true, label: _announcement, child: const SizedBox.shrink()),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: writeErrorText(context, ref.watch(reachabilityProvider), error),
              ),
            ),
          SnapshotView<_Page>(
            snapshot: page,
            onRetry: () => unawaited(
              Future.wait([
                ref.read(debtPlanProvider.notifier).refresh(),
                ref.read(debtsProvider.notifier).refresh(),
              ]),
            ),
            builder: (context, data, stale) => _PlanBody(
              plan: data.plan,
              debts: data.debts,
              alternative: alternative,
              history: history,
              now: now,
              range: _range,
              paidAll: _paidAll,
              onRange: (range) => setState(() => _range = range),
              onPaidAll: (all) => setState(() => _paidAll = all),
              stale: stale,
              canWrite: canWrite,
              hasOpenCard: (ref.watch(accountsProvider).data ?? const <Account>[]).any(isOpenCard),
              saving: _saving,
              editingAmount: _editingAmount,
              amountForm: _amountForm,
              amount: _amount,
              onEditAmount: () => setState(() {
                _amount.text = trimAmount(data.plan.extraAmount);
                _notice = null;
                _actionError = null;
                _editingAmount = true;
              }),
              onCancelAmount: () => setState(() => _editingAmount = false),
              onSaveAmount: () => _saveAmount(data.plan),
              onChoose: (s) => _choose(data.plan, data.debts, s),
              onMove: (currency, row, by) => _move(data.plan, data.debts, currency, row, by),
              onAdd: () => _openSheet(currency: data.debts.currency),
              onPayCards: _payCards,
              onPlanOne: () => _planOne(data.debts.currency),
              onEdit: (debt) => _openSheet(debt: debt, currency: debt.currency),
              onPayExtra: _payExtra,
              onEditExtra: _editExtra,
              onDeleteExtra: _deleteExtra,
              archived: archived,
              showArchived: _showArchived,
              onToggleArchived: () => setState(() => _showArchived = !_showArchived),
              onMore: _more,
              onPutBack: _putBack,
            ),
          ),
        ],
      ),
    );
  }
}

/// This month's bills, active only — what the debt sheet offers as the bill that pays a minimum.
BillsQuery _activeBills(WidgetRef ref) =>
    BillsQuery(currentPeriod(ref.read(clockProvider)()), includeInactive: false);

class _PlanBody extends StatelessWidget {
  const _PlanBody({
    required this.plan,
    required this.debts,
    required this.alternative,
    required this.history,
    required this.now,
    required this.range,
    required this.paidAll,
    required this.onRange,
    required this.onPaidAll,
    required this.stale,
    required this.canWrite,
    required this.hasOpenCard,
    required this.saving,
    required this.editingAmount,
    required this.amountForm,
    required this.amount,
    required this.onEditAmount,
    required this.onCancelAmount,
    required this.onSaveAmount,
    required this.onChoose,
    required this.onMove,
    required this.onAdd,
    required this.onPayCards,
    required this.onEdit,
    required this.onPayExtra,
    required this.onPlanOne,
    required this.onEditExtra,
    required this.onDeleteExtra,
    required this.archived,
    required this.showArchived,
    required this.onToggleArchived,
    required this.onMore,
    required this.onPutBack,
  });

  /// The debts removed from the plan, behind Show N archived.
  final List<Debt> archived;
  final bool showArchived;
  final VoidCallback onToggleArchived;
  final void Function(Debt debt) onMore;
  final void Function(Debt debt) onPutBack;

  final Plan plan;
  final DebtList debts;
  final Plan? alternative;
  final PlanHistory? history;
  final DateTime now;
  final PlanHistoryRange range;
  final bool paidAll;
  final void Function(PlanHistoryRange range) onRange;
  final void Function(bool all) onPaidAll;
  final Widget? stale;
  final bool canWrite;

  /// The household has an open card, so *Pay a card* has something to pay.
  final bool hasOpenCard;
  final bool saving;
  final bool editingAmount;
  final GlobalKey<FormState> amountForm;
  final TextEditingController amount;
  final VoidCallback onEditAmount;
  final VoidCallback onCancelAmount;
  final VoidCallback onSaveAmount;
  final void Function(Strategy strategy) onChoose;
  final void Function(String currency, LadderRow row, int by) onMove;
  final VoidCallback onAdd;
  final VoidCallback onPayCards;
  final void Function(Debt debt) onEdit;
  final void Function(Debt debt, [String? extraId]) onPayExtra;
  final VoidCallback onPlanOne;
  final void Function(PlannedExtra row) onEditExtra;
  final void Function(PlannedExtra row) onDeleteExtra;

  Widget _archivedSection() => _ArchivedSection(
    archived: archived,
    shown: showArchived,
    canWrite: canWrite,
    onToggle: onToggleArchived,
    onPutBack: onPutBack,
  );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final f = formatsOf(context);
    final custom = plan.strategy == Strategy.custom.wire;
    final arranging = canWrite && custom;
    final unranked = unrankedOf(debts, f);
    final actions = canWrite
        ? Gutter(
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                if (hasOpenCard && debts.debts.isNotEmpty)
                  OutlinedButton(onPressed: onPayCards, child: Text(l.cardPay_action)),
                FilledButton(onPressed: onAdd, child: Text(l.debt_add)),
              ],
            ),
          )
        : null;

    // The empty state: no $0, no chart of nothing, and no debt-free date of today — a household
    // with no debt told it is debt-free this month reads as a bug.
    if (debts.debts.isEmpty) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (stale != null) Gutter(child: stale!),
          PlanCard(
            title: l.debt_empty_heading,
            children: [
              Sentence(l.debt_empty_body),
              CardNote(l.debt_empty_counted),
              const SizedBox(height: SpaceTokens.s3),
              if (canWrite)
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: FilledButton(onPressed: onAdd, child: Text(l.debt_add)),
                )
              else
                CardNote(l.debt_emptyReadOnly),
            ],
          ),
          _archivedSection(),
        ],
      );
    }

    final strategyName = context.message(strategyKey(plan.strategy));
    final card = planCardOf(plan, f);
    final interest = interestOf(plan, f);
    final thisMonth =
        '${now.year.toString().padLeft(4, '0')}-${now.month.toString().padLeft(2, '0')}';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null) Gutter(child: stale!),
        ?actions,
        if (card != null)
          Gutter(
            child: _PlanHero(
              card: card,
              currency: plan.currency,
              freed: freedLineOf(plan, f),
              canWrite: canWrite,
              onChangePlan: onEditAmount,
            ),
          ),
        for (final g in plan.currencies) ...[
          _ChartCard(
            plan: plan,
            group: g,
            f: f,
            // The plan's own currency only: the server reports the base currency's history.
            history: history != null && history!.currency == g.currency ? history : null,
            now: now,
            range: range,
            onRange: onRange,
          ),
          // Your debts, in order: the order control, then one row per debt. Choosing an order is a
          // write, so a VIEWER is told the order and offered nothing.
          PlanCard(
            title: l.debt_order_heading,
            children: [
              if (canWrite && g.planCurrency)
                Semantics(
                  label: l.debt_strategyHeading,
                  container: true,
                  child: SegmentedButton<Strategy>(
                    segments: [
                      for (final s in Strategy.values)
                        ButtonSegment(value: s, label: Text(context.message(s.messageKey))),
                    ],
                    selected: {
                      Strategy.values.firstWhere(
                        (s) => s.wire == plan.strategy,
                        orElse: () => Strategy.avalanche,
                      ),
                    },
                    showSelectedIcon: false,
                    onSelectionChanged: saving ? null : (chosen) => onChoose(chosen.first),
                  ),
                )
              else if (g.planCurrency)
                Sentence(l.debt_strategyIs(strategyName)),
              if (g.planCurrency) ...[
                if (comparisonOf(g, f) case final said?) CardNote(context.said(said)),
                if (custom)
                  if (selectedSaid(plan, g, f) case final said?) CardNote(context.said(said)),
                if (arranging) CardNote(l.debt_arrangeHint),
              ],
              for (final row in ladderOf(g, debts, f))
                _RungCard(
                  row: row,
                  canWrite: canWrite,
                  arranging: arranging,
                  saving: saving,
                  onEdit: () => onEdit(row.debt),
                  onPayExtra: () => onPayExtra(row.debt),
                  onMove: (by) => onMove(g.currency, row, by),
                  onMore: canWrite ? () => onMore(row.debt) : null,
                ),
              // The counted-once rule, in the household's own language.
              if (g.planCurrency) ...[
                const SizedBox(height: SpaceTokens.s3),
                CardNote(
                  l.debt_footer(context.money(Money.fromWire(debts.debtMinimums, debts.currency))),
                ),
              ],
            ],
          ),
        ],
        if (unranked.isNotEmpty)
          PlanCard(
            title: l.debt_settledHeading,
            children: [
              for (final row in unranked)
                _RungCard(
                  row: row,
                  canWrite: false,
                  arranging: false,
                  saving: saving,
                  onEdit: () {},
                  onPayExtra: () {},
                  onMove: (_) {},
                  onMore: canWrite ? () => onMore(row.debt) : null,
                ),
            ],
          ),
        _archivedSection(),
        _ExtrasCard(
          plan: plan,
          debts: debts,
          f: f,
          thisMonth: thisMonth,
          canWrite: canWrite,
          saving: saving,
          editingAmount: editingAmount,
          amountForm: amountForm,
          amount: amount,
          onEditAmount: onEditAmount,
          onCancelAmount: onCancelAmount,
          onSaveAmount: onSaveAmount,
          onPayExtra: onPayExtra,
          onPlanOne: onPlanOne,
          onEditExtra: onEditExtra,
          onDeleteExtra: onDeleteExtra,
        ),
        if (interest != null) _InterestCard(interest: interest),
        _MoreCard(
          plan: plan,
          alternative: alternative,
          history: history,
          f: f,
          paidAll: paidAll,
          onPaidAll: onPaidAll,
          offerAvalanche: canWrite && plan.strategy != Strategy.avalanche.wire,
          saving: saving,
          onUseAvalanche: () => onChoose(Strategy.avalanche),
        ),
      ],
    );
  }
}

/// Show N archived, and the debts it lists, each with Put back (ADR-0092).
class _ArchivedSection extends StatelessWidget {
  const _ArchivedSection({
    required this.archived,
    required this.shown,
    required this.canWrite,
    required this.onToggle,
    required this.onPutBack,
  });

  final List<Debt> archived;
  final bool shown;
  final bool canWrite;
  final VoidCallback onToggle;
  final void Function(Debt debt) onPutBack;

  @override
  Widget build(BuildContext context) {
    if (archived.isEmpty) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Gutter(
          child: Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: onToggle,
              child: Text(
                shown ? l.debt_archive_hide : l.debt_archive_show(archived.length.toString()),
              ),
            ),
          ),
        ),
        if (shown)
          PlanCard(
            title: l.debt_archive_heading,
            children: [
              CardNote(l.debt_archive_note),
              for (final debt in archived)
                Padding(
                  padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
                  child: Row(
                    spacing: SpaceTokens.s3,
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            TextButton(
                              style: TextButton.styleFrom(padding: EdgeInsets.zero),
                              onPressed: () =>
                                  context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}'),
                              child: Text(debt.name, style: text.titleMedium),
                            ),
                            AmountText(debt.money(debt.balance), style: text.bodyMedium),
                          ],
                        ),
                      ),
                      if (canWrite)
                        Semantics(
                          button: true,
                          label: '${l.debt_archive_putBack} ${debt.name}',
                          excludeSemantics: true,
                          child: OutlinedButton(
                            onPressed: () => onPutBack(debt),
                            child: Text(l.debt_archive_putBack),
                          ),
                        ),
                    ],
                  ),
                ),
            ],
          ),
      ],
    );
  }
}

/// The plan card: when the plan clears every debt, what is left and how much sooner than
/// minimums only, then the four figures. Interest saved always carries its *Estimate* chip.
class _PlanHero extends StatelessWidget {
  const _PlanHero({
    required this.card,
    required this.currency,
    required this.freed,
    required this.canWrite,
    required this.onChangePlan,
  });

  final PlanCardView card;
  final String currency;
  final Said? freed;
  final bool canWrite;
  final VoidCallback onChangePlan;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final debtFree = card.debtFree;
    return HeroCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(l.debt_plan_onThisPlan, style: muted),
          const SizedBox(height: SpaceTokens.s1),
          Semantics(
            header: true,
            child: Text(
              debtFree == null ? l.debt_plan_belowMinimums : context.said(debtFree),
              style: text.headlineSmall,
            ),
          ),
          if (debtFree == null && canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(onPressed: onChangePlan, child: Text(l.debt_plan_changePlan)),
            ),
          const SizedBox(height: SpaceTokens.s2),
          Text(
            [
              context.said(card.toGo),
              if (card.sooner case final said?) context.said(said),
            ].join(' '),
            style: text.bodyLarge?.copyWith(color: c.ink2),
          ),
          if (freed case final said?) CardNote(context.said(said)),
          const SizedBox(height: SpaceTokens.s3),
          Wrap(
            spacing: SpaceTokens.s5,
            runSpacing: SpaceTokens.s3,
            children: [
              for (final figure in card.figures)
                Column(
                  key: ValueKey('plan-figure-${figure.label}'),
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(context.message(figure.label), style: muted),
                    Wrap(
                      spacing: SpaceTokens.s2,
                      runSpacing: SpaceTokens.s1,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        AmountText(
                          Money.fromWire(figure.amount, currency),
                          style: text.titleMedium,
                        ),
                        if (figure.estimate) ...[
                          StatusChip(tone: ChipTone.warning, label: l.debt_chip_estimate),
                        ],
                      ],
                    ),
                  ],
                ),
            ],
          ),
          if (card.figures.any((figure) => figure.estimate))
            HelpToggle(text: l.debt_plan_help, label: l.common_helpToggle),
          if (card.otherCurrencies case final said?) CardNote(context.said(said)),
        ],
      ),
    );
  }
}

/// Planned extras: each one-off extra with *I've paid it*, *Change* and *Delete*, the plan's own
/// monthly extra with its *Change*, and *Plan one*. A VIEWER reads them and is offered nothing.
class _ExtrasCard extends StatelessWidget {
  const _ExtrasCard({
    required this.plan,
    required this.debts,
    required this.f,
    required this.thisMonth,
    required this.canWrite,
    required this.saving,
    required this.editingAmount,
    required this.amountForm,
    required this.amount,
    required this.onEditAmount,
    required this.onCancelAmount,
    required this.onSaveAmount,
    required this.onPayExtra,
    required this.onPlanOne,
    required this.onEditExtra,
    required this.onDeleteExtra,
  });

  final Plan plan;
  final DebtList debts;
  final Formats f;
  final String thisMonth;
  final bool canWrite;
  final bool saving;
  final bool editingAmount;
  final GlobalKey<FormState> amountForm;
  final TextEditingController amount;
  final VoidCallback onEditAmount;
  final VoidCallback onCancelAmount;
  final VoidCallback onSaveAmount;
  final void Function(Debt debt, [String? extraId]) onPayExtra;
  final VoidCallback onPlanOne;
  final void Function(PlannedExtra row) onEditExtra;
  final void Function(PlannedExtra row) onDeleteExtra;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    Debt? debtOf(String? id) {
      for (final debt in debts.debts) {
        if (debt.id == id) return debt;
      }
      return null;
    }

    return PlanCard(
      title: l.debt_extras_heading,
      action: canWrite
          ? Semantics(
              label: l.debt_extras_planOneLabel,
              button: true,
              excludeSemantics: true,
              child: TextButton(onPressed: onPlanOne, child: Text(l.debt_extras_planOne)),
            )
          : null,
      children: [
        for (final extra in plan.plannedExtras)
          _extraRow(context, extra, extraWordsOf(extra, thisMonth: thisMonth, f: f), debtOf),
        // The plan's own extra, every month: its own row, changed where it always was.
        Container(
          margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
          decoration: BoxDecoration(
            color: c.surfaceSunk,
            borderRadius: BorderRadius.circular(RadiusTokens.md),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(context.said(monthlyExtraOf(plan, f)), style: text.titleSmall),
              Text(l.debt_extras_monthlyNote, style: muted),
              if (canWrite && plan.knowsExtra && !editingAmount)
                Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: Semantics(
                    label: l.debt_changeExtraAmount,
                    button: true,
                    excludeSemantics: true,
                    child: TextButton(onPressed: onEditAmount, child: Text(l.debt_extras_change)),
                  ),
                ),
              if (canWrite && plan.knowsExtra && editingAmount) _amountForm(context),
            ],
          ),
        ),
      ],
    );
  }

  Widget _extraRow(
    BuildContext context,
    PlannedExtra extra,
    ExtraWords words,
    Debt? Function(String? id) debtOf,
  ) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final month = monthText(extra.month, context.localeName);
    final payTo = debtOf(words.payDebtId);
    final past = isPastMonth(extra.month, thisMonth);
    return Container(
      key: ValueKey('planned-extra-${extra.id}'),
      margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.brandSofter,
        borderRadius: BorderRadius.circular(RadiusTokens.md),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(context.said(words.title), style: text.titleSmall),
          Text(context.said(words.status), style: muted),
          if (extra.debtId == null)
            Text(
              context.said(upcomingNameOf(extra, thisMonth: thisMonth, f: f)),
              style: muted,
            ),
          if (rollsOnOf(extra) case final said?) Text(context.said(said), style: muted),
          if (extra.notNeeded) ...[
            const SizedBox(height: SpaceTokens.s1),
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: StatusChip(tone: ChipTone.info, label: l.plannedExtra_notNeeded),
            ),
            Text(l.plannedExtra_notNeededNote, style: muted),
          ],
          if (extra.note != null && extra.note!.isNotEmpty) Text(extra.note!, style: muted),
          if (words.asks case final said?) ...[
            const SizedBox(height: SpaceTokens.s1),
            Text(context.said(said), style: muted),
          ],
          if (canWrite)
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                if (payTo != null)
                  Semantics(
                    label: l.debt_extras_paidItNamed(
                      context.money(Money.fromWire(extra.amount, extra.currency)),
                      words.goesTo,
                    ),
                    button: true,
                    excludeSemantics: true,
                    child: FilledButton(
                      onPressed: () => onPayExtra(payTo, extra.id),
                      child: Text(l.debt_extras_paidIt),
                    ),
                  ),
                if (!past)
                  Semantics(
                    label: l.debt_extras_changeNamed(month),
                    button: true,
                    excludeSemantics: true,
                    child: TextButton(
                      onPressed: () => onEditExtra(extra),
                      child: Text(l.debt_extras_change),
                    ),
                  ),
                Semantics(
                  label: l.plannedExtra_deleteLabel(month),
                  button: true,
                  excludeSemantics: true,
                  child: TextButton(
                    onPressed: () => onDeleteExtra(extra),
                    child: Text(l.common_delete),
                  ),
                ),
              ],
            ),
        ],
      ),
    );
  }

  Widget _amountForm(BuildContext context) {
    final l = context.l10n;
    return Form(
      key: amountForm,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          const SizedBox(height: SpaceTokens.s2),
          TextFormField(
            controller: amount,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.debt_extraAmount,
              helperText: l.debt_extraAmountHint,
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value),
          ),
          const SizedBox(height: SpaceTokens.s2),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              FilledButton(
                onPressed: saving ? null : onSaveAmount,
                child: Text(saving ? l.common_saving : l.common_save),
              ),
              OutlinedButton(
                onPressed: saving ? null : onCancelAmount,
                child: Text(l.common_cancel),
              ),
            ],
          ),
          const OfflineNote(),
        ],
      ),
    );
  }
}

/// Interest: minimums only, the plan, and what it saves — each with its *Estimate* chip — or the
/// reason there is no saving to show.
class _InterestCard extends StatelessWidget {
  const _InterestCard({required this.interest});

  final InterestView interest;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return PlanCard(
      title: l.debt_interest_heading,
      children: [
        for (final (index, row) in interest.rows.indexed)
          Padding(
            key: ValueKey('interest-${row.label}'),
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                Text(
                  context.message(row.label),
                  style: index == interest.rows.length - 1 ? text.titleSmall : text.bodyMedium,
                ),
                Wrap(
                  spacing: SpaceTokens.s2,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    StatusChip(tone: ChipTone.warning, label: l.debt_chip_estimate),
                    AmountText(
                      Money.fromWire(row.amount, interest.currency),
                      style: index == interest.rows.length - 1 ? text.titleSmall : text.bodyMedium,
                    ),
                  ],
                ),
              ],
            ),
          ),
        for (final said in interest.reasons) CardNote(context.said(said)),
        const SizedBox(height: SpaceTokens.s2),
        HelpToggle(text: l.debt_plan_help, label: l.common_helpToggle),
      ],
    );
  }
}

/// *More about this plan*: what moved here from the old page, closed until asked for — the
/// commitment in figures, by type, both named orders side by side with the what-if, the interest
/// before and after, and what was paid each month.
class _MoreCard extends StatelessWidget {
  const _MoreCard({
    required this.plan,
    required this.alternative,
    required this.history,
    required this.f,
    required this.paidAll,
    required this.onPaidAll,
    required this.offerAvalanche,
    required this.saving,
    required this.onUseAvalanche,
  });

  final Plan plan;
  final Plan? alternative;
  final PlanHistory? history;
  final Formats f;
  final bool paidAll;
  final void Function(bool all) onPaidAll;
  final bool offerAvalanche;
  final bool saving;
  final VoidCallback onUseAvalanche;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final group = plan.planGroup;
    final live = history;
    final past = live == null ? null : historyViewOf(live, paidAll: paidAll, f: f);
    return Gutter(
      child: Card(
        margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s4),
        clipBehavior: Clip.antiAlias,
        child: ExpansionTile(
          title: Text(l.debt_more_heading, style: text.titleMedium),
          childrenPadding: const EdgeInsetsDirectional.fromSTEB(
            SpaceTokens.s4,
            0,
            SpaceTokens.s4,
            SpaceTokens.s4,
          ),
          expandedCrossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (plan.mixedCurrency) CardNote(l.debt_mixedCurrency),
            if (group != null) Sentence(context.said(headerOf(plan, group, f))),
            if (plan.groups.isNotEmpty) ...[
              const SizedBox(height: SpaceTokens.s3),
              Semantics(header: true, child: Text(l.debt_groups_heading, style: text.titleSmall)),
              CardNote(l.debt_groups_note),
              for (final row in groupsOf(plan, f)) _GroupRow(row: row),
            ],
            for (final g in plan.currencies) ...[
              const SizedBox(height: SpaceTokens.s3),
              _CompareCard(
                plan: plan,
                group: g,
                alternative: g.planCurrency ? alternative : null,
                f: f,
                offerAvalanche: offerAvalanche && g.planCurrency,
                saving: saving,
                onUseAvalanche: onUseAvalanche,
              ),
              if (savedOf(g.interestSaved, g.currency, f) case final lines
                  when lines.isNotEmpty) ...[
                const SizedBox(height: SpaceTokens.s3),
                Semantics(header: true, child: Text(l.debt_saved_heading, style: text.titleSmall)),
                for (final said in lines) Sentence(context.said(said)),
                if (g.beforeAfter case final BeforeAfter lines?)
                  ...beforeAfterCharts(context, lines, g.currency, f),
              ],
            ],
            if (past != null && past.paidTotal > 0)
              ...paidTable(context, past, live!.currency, muted, f, paidAll, onPaidAll),
          ],
        ),
      ),
    );
  }
}

/// One kind of debt: its name and month on one line, what is owed and what it saves under them.
class _GroupRow extends StatelessWidget {
  const _GroupRow({required this.row});

  final GroupRow row;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.ink2);
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            spacing: SpaceTokens.s2,
            alignment: WrapAlignment.spaceBetween,
            children: [
              Text(context.said(row.name), style: text.titleSmall),
              Text(context.said(row.when), style: text.titleSmall),
            ],
          ),
          Text(context.said(row.owed), style: muted),
          if (row.saves case final said?) Text(context.said(said), style: muted),
        ],
      ),
    );
  }
}

/// Interest paid so far, and what is still owed: each at its own minimum against the plan. The
/// plan's interest is held at its last figure once the plan clears; it stops growing, it does not
/// vanish.
List<Widget> beforeAfterCharts(
  BuildContext context,
  BeforeAfter lines,
  String currency,
  Formats f,
) {
  final l = context.l10n;
  ChartSeries series(String id, String name, List<SeriesPoint> points, {required bool baseline}) {
    final first = points.isEmpty ? null : points.first;
    final last = points.isEmpty ? null : points.last;
    return ChartSeries(
      id: id,
      name: name,
      compared: false,
      baseline: baseline,
      points: [for (final p in points) ChartPoint(p.month, p.balance)],
      said: first == null || last == null
          ? name
          : l.debt_chart_said(
              name,
              f.money(first.balance, currency),
              f.month(first.month),
              f.money(last.balance, currency),
              f.month(last.month),
            ),
    );
  }

  final plan = l.debt_saved_linePlan;
  final baseline = l.debt_saved_lineBaseline;
  return [
    const SizedBox(height: SpaceTokens.s3),
    Text(l.debt_saved_interestChart, style: Theme.of(context).textTheme.titleSmall),
    MonthsLineChart(
      label: l.debt_saved_interestChart,
      series: [
        series(
          'interest-plan',
          plan,
          heldFlat(lines.planInterest, lines.baselineInterest),
          baseline: false,
        ),
        series('interest-base', baseline, lines.baselineInterest, baseline: true),
      ],
    ),
    const SizedBox(height: SpaceTokens.s3),
    Text(l.debt_saved_balanceChart, style: Theme.of(context).textTheme.titleSmall),
    MonthsLineChart(
      label: l.debt_saved_balanceChart,
      series: [
        series('balance-plan', plan, lines.planBalance, baseline: false),
        series('balance-base', baseline, lines.baselineBalance, baseline: true),
      ],
    ),
  ];
}

/// Balance to zero: the plan in force and the same order at its minimums, what actually happened
/// before today, 1 year or All, and the same figures as a table for anybody who cannot see a line.
class _ChartCard extends StatefulWidget {
  const _ChartCard({
    required this.plan,
    required this.group,
    required this.f,
    required this.history,
    required this.now,
    required this.range,
    required this.onRange,
  });

  final Plan plan;
  final CurrencyGroup group;
  final Formats f;

  /// The plan's own history for this currency, or null: a release behind, a failure, or another
  /// currency. Null is the chart exactly as it was.
  final PlanHistory? history;
  final DateTime now;
  final PlanHistoryRange range;
  final void Function(PlanHistoryRange range) onRange;

  @override
  State<_ChartCard> createState() => _ChartCardState();
}

class _ChartCardState extends State<_ChartCard> {
  bool _table = false;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final group = widget.group;
    final f = widget.f;
    final live = widget.history;
    final today = todayOf(live, widget.now);
    final actual = actualSeries(live, f);
    // Once the Actual line is drawn before it, the projections start at today; without one they
    // are placed by month, as they always were.
    final projections = _linesOf(context, actual == null ? null : today);
    final lines = [?actual, ...projections];
    final stride = group.selected.seriesMonthStride;
    final assumes = group.minimumsOnly == null
        ? l.debt_chart_assumes(f.money(group.monthlyAmount, group.currency))
        : l.debt_chart_assumesWithExtra(
            f.money(group.monthlyAmount, group.currency),
            f.money(group.minimums, group.currency),
            f.money(group.surplus, group.currency),
          );
    final drawn = projections.any((line) => line.points.length >= 2);
    // A mark per debt replaces the single debt-free mark: the last debt's month is that month.
    final payoffs = payoffMarkersOf(widget.plan, group, f);
    final past = live == null ? null : historyViewOf(live, paidAll: false, f: f);
    final rows = _tableOf(group);
    return PlanCard(
      title: l.debt_chartHeading,
      children: [
        if (widget.plan.mixedCurrency) CardNote(l.debt_inCurrency(group.currency)),
        // 1 year | All, once there is a line to range over.
        if (past != null && past.ranges) ...[
          Semantics(
            label: l.debt_history_range_label,
            container: true,
            child: SegmentedButton<PlanHistoryRange>(
              segments: [
                ButtonSegment(
                  value: PlanHistoryRange.oneYear,
                  label: Text(l.debt_history_range_oneYear),
                ),
                ButtonSegment(value: PlanHistoryRange.all, label: Text(l.debt_history_range_all)),
              ],
              selected: {widget.range},
              showSelectedIcon: false,
              onSelectionChanged: (chosen) => widget.onRange(chosen.first),
            ),
          ),
          const SizedBox(height: SpaceTokens.s3),
        ],
        MonthsLineChart(
          label: l.debt_chartHeading,
          series: lines,
          marker: group.selected.debtFreeMonth == null || payoffs.isNotEmpty
              ? null
              : ChartMarker(
                  group.selected.debtFreeMonth!,
                  l.debt_chart_marker(f.month(group.selected.debtFreeMonth)),
                ),
          assumption: stride > 1 ? '$assumes ${l.debt_chart_stride(f.count(stride))}' : assumes,
          unavailable: drawn
              ? ''
              : l.debt_chart_noLine(context.message(projectionReasonKey(group.selected.reason))),
          markers: [
            if (live != null) ...[
              if (actual != null) ...milestoneMarkers(live.milestones, live.currency, f),
              todayMarker(today, f),
            ],
            for (final (month, said) in payoffs) ChartMarker(month, context.said(said)),
          ],
          markersLabel: live == null ? l.debt_chart_payoffMarkers : l.debt_history_markers,
        ),
        if (past?.note case final said?) CardNote(context.said(said)),
        if (rows.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Semantics(
              expanded: _table,
              child: TextButton(
                onPressed: () => setState(() => _table = !_table),
                child: Text(_table ? l.debt_chart_hideTable : l.debt_chart_showTable),
              ),
            ),
          ),
          if (_table) _tableView(context, rows),
        ],
      ],
    );
  }

  /// Every month either line names, the plan's figure and minimums only's side by side.
  List<({String month, String? plan, String? baseline})> _tableOf(CurrencyGroup group) {
    final plan = {for (final p in group.selected.series) p.month: p.balance};
    final baseline = {
      for (final p in group.minimumsOnly?.series ?? const <SeriesPoint>[]) p.month: p.balance,
    };
    final months = {...plan.keys, ...baseline.keys}.toList()..sort();
    return [
      for (final month in months) (month: month, plan: plan[month], baseline: baseline[month]),
    ];
  }

  Widget _tableView(
    BuildContext context,
    List<({String month, String? plan, String? baseline})> rows,
  ) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final currency = widget.group.currency;
    final withBaseline = widget.group.minimumsOnly != null;
    Widget cell(String? wire) => Expanded(
      child: Align(
        alignment: AlignmentDirectional.centerEnd,
        child: wire == null ? const SizedBox.shrink() : AmountText(Money.fromWire(wire, currency)),
      ),
    );
    return Semantics(
      container: true,
      label: l.debt_chart_tableCaption,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(l.debt_chart_tableCaption, style: muted),
          Row(
            children: [
              Expanded(child: Text(l.debt_chart_colMonth, style: muted)),
              Expanded(
                child: Text(l.debt_chart_legend_plan, style: muted, textAlign: TextAlign.end),
              ),
              if (withBaseline)
                Expanded(
                  child: Text(l.debt_chart_legend_minimums, style: muted, textAlign: TextAlign.end),
                ),
            ],
          ),
          for (final row in rows)
            Container(
              padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
              decoration: BoxDecoration(
                border: Border(bottom: BorderSide(color: c.line)),
              ),
              child: Row(
                children: [
                  Expanded(child: Text(widget.f.month(row.month))),
                  cell(row.plan),
                  if (withBaseline) cell(row.baseline),
                ],
              ),
            ),
        ],
      ),
    );
  }

  /// The plan in force, keyed *Your plan*, and the same order with no extra, keyed *Minimums only*.
  /// Both named orders side by side live under *More about this plan*.
  ///
  /// [today] places every projection on days from today (see [projectionPoints]); null leaves them
  /// by month.
  List<ChartSeries> _linesOf(BuildContext context, String? today) {
    final group = widget.group;
    final f = widget.f;
    ChartSeries line(StrategyProjection p, {required bool baseline}) {
      final name = baseline
          ? context.l10n.debt_chart_legend_minimums
          : context.l10n.debt_chart_legend_plan;
      final first = p.series.isEmpty ? null : p.series.first;
      final last = p.series.isEmpty ? null : p.series.last;
      return ChartSeries(
        id: '${group.currency}-${baseline ? 'baseline' : 'selected'}-${widget.plan.strategy}',
        name: name,
        compared: false,
        baseline: baseline,
        points: today == null
            ? [for (final point in p.series) ChartPoint(point.month, point.balance)]
            : projectionPoints(p.series, today),
        said: first == null || last == null
            ? context.l10n.debt_chart_saidNothing(
                name,
                context.message(projectionReasonKey(p.reason)),
              )
            : context.l10n.debt_chart_said(
                name,
                f.money(first.balance, group.currency),
                f.month(first.month),
                f.money(last.balance, group.currency),
                f.month(last.month),
              ),
      );
    }

    final minimumsOnly = group.minimumsOnly;
    return [
      line(group.selected, baseline: false),
      if (minimumsOnly != null) line(minimumsOnly, baseline: true),
    ];
  }
}

/// *Paid each month*: two columns, so it is the same table on a phone and a tablet. Capped at
/// twelve months with a show-all.
List<Widget> paidTable(
  BuildContext context,
  HistoryView past,
  String currency,
  TextStyle? muted,
  Formats f,
  bool paidAll,
  void Function(bool all) onPaidAll,
) {
  final l = context.l10n;
  final c = context.colors;
  final text = Theme.of(context).textTheme;
  final locale = context.localeName;
  return [
    const SizedBox(height: SpaceTokens.s4),
    Semantics(header: true, child: Text(l.debt_history_paidHeading, style: text.titleSmall)),
    const SizedBox(height: SpaceTokens.s1),
    Semantics(
      container: true,
      label: l.debt_history_paidCaption,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ExcludeSemantics(
            child: Padding(
              padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
              child: Row(
                children: [
                  Expanded(child: Text(l.debt_history_paidMonth, style: muted)),
                  Text(l.debt_history_paidAmount, style: muted),
                ],
              ),
            ),
          ),
          for (final row in past.paid)
            Container(
              decoration: BoxDecoration(
                border: Border(bottom: BorderSide(color: c.line)),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  FigureLine(
                    label: monthText(row.month, locale),
                    figure: AmountText(Money.fromWire(row.paid, currency)),
                  ),
                  // #68: the part of that month's money that fulfilled a planned extra.
                  if (paidPlannedExtraSaid(row, currency, f) case final said?)
                    Padding(
                      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s1),
                      child: Text(context.said(said), style: muted),
                    ),
                ],
              ),
            ),
        ],
      ),
    ),
    if (past.paidCapped) ...[
      const SizedBox(height: SpaceTokens.s3),
      Align(
        alignment: AlignmentDirectional.centerStart,
        child: Semantics(
          expanded: paidAll,
          child: OutlinedButton(
            onPressed: () => onPaidAll(!paidAll),
            child: Text(
              paidAll
                  ? l.debt_history_paidShowLess
                  : l.debt_history_paidShowAll(f.count(past.paidTotal)),
            ),
          ),
        ),
      ),
    ],
  ];
}

/// Highest rate first or smallest first, side by side — neither pre-blessed beyond showing which is
/// in use — then the sentence that compares them, the what-if, and *Use highest rate first*. Under
/// *More about this plan*.
class _CompareCard extends StatelessWidget {
  const _CompareCard({
    required this.plan,
    required this.group,
    required this.alternative,
    required this.f,
    required this.offerAvalanche,
    required this.saving,
    required this.onUseAvalanche,
  });

  final Plan plan;
  final CurrencyGroup group;
  final Plan? alternative;
  final Formats f;
  final bool offerAvalanche;
  final bool saving;
  final VoidCallback onUseAvalanche;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final own = selectedSaid(plan, group, f);
    final comparison = comparisonOf(group, f);
    final whatIf = whatIfSaid(plan, alternative, f);
    final cards = cardsOf(plan, group, f);
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(header: true, child: Text(l.debt_compareHeading, style: text.titleSmall)),
        if (snowballSameOf(plan, group)) CardNote(l.debt_chart_snowballSame),
        if (own != null) Sentence(context.said(own)),
        const SizedBox(height: SpaceTokens.s2),
        // Side by side everywhere, as the canvas settles; stacked only when text is large.
        LayoutBuilder(
          builder: (context, constraints) {
            final side = MediaQuery.textScalerOf(context).scale(10) <= 15;
            final children = [
              for (final card in cards) _StrategyCardView(card: card, group: group, f: f),
            ];
            return side
                ? IntrinsicHeight(
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Expanded(child: children[0]),
                        const SizedBox(width: SpaceTokens.s2),
                        Expanded(child: children[1]),
                      ],
                    ),
                  )
                : Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      children[0],
                      const SizedBox(height: SpaceTokens.s2),
                      children[1],
                    ],
                  );
          },
        ),
        if (comparison != null) ...[
          const SizedBox(height: SpaceTokens.s3),
          Sentence(context.said(comparison)),
        ],
        if (whatIf != null) CardNote(context.said(whatIf)),
        if (extraSavesOf(group, f) case final said?) CardNote(context.said(said)),
        if (returnedOf(group, f) case final said?) CardNote(context.said(said)),
        if (offerAvalanche) ...[
          const SizedBox(height: SpaceTokens.s3),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: saving ? null : onUseAvalanche,
              child: Text(l.debt_useAvalanche),
            ),
          ),
        ],
      ],
    );
  }
}

class _StrategyCardView extends StatelessWidget {
  const _StrategyCardView({required this.card, required this.group, required this.f});

  final StrategyCard card;
  final CurrencyGroup group;
  final Formats f;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Container(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        border: Border.all(color: card.selected ? c.brand : c.line, width: card.selected ? 2 : 1),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(context.message(card.strategy.messageKey), style: text.titleSmall),
              if (card.selected) Tag(l.debt_selected, strong: true),
            ],
          ),
          CardNote(context.message(card.rationaleKey)),
          const SizedBox(height: SpaceTokens.s2),
          Sentence(context.said(card.debtFree), style: text.bodyMedium),
          if (card.firstWin != null) CardNote(context.said(card.firstWin!)),
          CardNote(
            card.totalInterest == null
                ? l.debt_card_noInterest
                : l.debt_card_totalInterest(f.money(card.totalInterest!, group.currency)),
          ),
        ],
      ),
    );
  }
}

/// One rung of the ladder: its place, its name, its balance and where that figure came from, its
/// rate, what it is paying in the allocation rule's words, when it clears, and its progress.
class _RungCard extends StatelessWidget {
  const _RungCard({
    required this.row,
    required this.canWrite,
    required this.arranging,
    required this.saving,
    required this.onEdit,
    required this.onPayExtra,
    required this.onMove,
    this.onMore,
  });

  /// More: Remove from plan, and Follow the linked card where one may be followed. Null for a
  /// `VIEWER`.
  final VoidCallback? onMore;

  final LadderRow row;
  final bool canWrite;
  final bool arranging;
  final bool saving;
  final VoidCallback onEdit;
  final VoidCallback onPayExtra;
  final void Function(int by) onMove;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final debt = row.debt;
    final f = formatsOf(context);
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final chip = balanceChipOf(debt, f);
    return Container(
      margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: SpaceTokens.s3,
            children: [
              if (debt.rung != null)
                Semantics(
                  label: l.debt_rung(f.count(debt.rung!)),
                  excludeSemantics: true,
                  child: CircleAvatar(
                    radius: SizeTokens.avatarSm / 2,
                    backgroundColor: c.brandSoft,
                    foregroundColor: c.brand,
                    child: Text(f.count(debt.rung!), style: text.labelLarge),
                  ),
                ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Wrap(
                      spacing: SpaceTokens.s2,
                      runSpacing: SpaceTokens.s1,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Semantics(header: true, child: Text(debt.name, style: text.titleMedium)),
                        StatusChip(
                          tone: switch (chip.chip) {
                            BalanceChip.estimate => ChipTone.warning,
                            BalanceChip.bank => ChipTone.bank,
                            BalanceChip.byHand => ChipTone.byHand,
                          },
                          label: context.said(chip.said),
                        ),
                        if (row.rateSolved)
                          StatusChip(tone: ChipTone.warning, label: l.debt_source_SOLVED),
                      ],
                    ),
                    Text(
                      l.debt_rung_meta(context.said(row.rate), context.said(row.paying)),
                      style: muted,
                    ),
                    Text(
                      row.progress == null
                          ? context.said(row.clears)
                          : l.debt_rung_line(context.said(row.progress!), context.said(row.clears)),
                      style: muted,
                    ),
                    if (row.rollOver case final said?) Text(context.said(said), style: muted),
                    // A change already scheduled (ADR-0056); the rate and minimum are today's.
                    if (debt.nextTermsChange != null)
                      Text(l.terms_debt_changesFrom(f.month(debt.nextTermsChange)), style: muted),
                    if (debt.estimated)
                      Text(
                        context.said(row.balanceNote),
                        style: muted?.copyWith(fontStyle: FontStyle.italic, color: c.warning),
                      ),
                  ],
                ),
              ),
            ],
          ),
          if (progressFraction(debt) case final double fill) ...[
            const SizedBox(height: SpaceTokens.s2),
            ExcludeSemantics(
              child: ClipRRect(
                borderRadius: BorderRadius.circular(RadiusTokens.pill),
                child: LinearProgressIndicator(
                  value: fill,
                  minHeight: SizeTokens.barH,
                  backgroundColor: c.barTrack,
                  color: c.positive,
                ),
              ),
            ),
          ],
          const SizedBox(height: SpaceTokens.s2),
          AmountText(debt.money(debt.balance), style: text.titleLarge),
          const SizedBox(height: SpaceTokens.s2),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              TextButton(
                key: ValueKey('rung-open-${debt.rung ?? debt.id}'),
                onPressed: () => context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}'),
                child: Semantics(
                  label: '${l.debt_open} ${debt.name}',
                  excludeSemantics: true,
                  child: Text(l.debt_open),
                ),
              ),
              // Money on top of the plan, titled for the debt; for a card read from its ledger it
              // opens Pay a card (#172). A button, not a text link, so it is not missed.
              if (canWrite)
                OutlinedButton(
                  onPressed: onPayExtra,
                  child: Semantics(
                    label: l.debt_payExtra_named(debt.name),
                    excludeSemantics: true,
                    child: Text(l.debt_payExtra_action),
                  ),
                ),
              if (canWrite) TextButton(onPressed: onEdit, child: Text(l.debt_editTerms)),
              if (onMore != null)
                Semantics(
                  button: true,
                  label: '${l.debt_more} ${debt.name}',
                  excludeSemantics: true,
                  child: TextButton(
                    key: ValueKey('rung-more-${debt.id}'),
                    onPressed: onMore,
                    child: Text(l.debt_more),
                  ),
                ),
              // Buttons, not drag and drop: reachable without a gesture, and named for the debt.
              if (arranging && row.canMoveUp)
                OutlinedButton(
                  onPressed: saving ? null : () => onMove(-1),
                  child: Semantics(
                    label: l.debt_moveUpNamed(debt.name),
                    excludeSemantics: true,
                    child: Text(l.debt_moveUp),
                  ),
                ),
              if (arranging && row.canMoveDown)
                OutlinedButton(
                  key: ValueKey('rung-down-${debt.rung ?? debt.id}'),
                  onPressed: saving ? null : () => onMove(1),
                  child: Semantics(
                    label: l.debt_moveDownNamed(debt.name),
                    excludeSemantics: true,
                    child: Text(l.debt_moveDown),
                  ),
                ),
            ],
          ),
        ],
      ),
    );
  }
}
