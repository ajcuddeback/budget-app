import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/help_toggle.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/card_screen.dart' show openCard;
import 'package:nightjar/features/accounts/presentation/pay_a_card_sheet.dart';
import 'package:nightjar/features/assets/presentation/secured_equity_line.dart';
import 'package:nightjar/features/bank/presentation/bank_check_text.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/debt/domain/detail_view.dart';
import 'package:nightjar/features/debt/domain/follow_card.dart';
import 'package:nightjar/features/debt/domain/history.dart';
import 'package:nightjar/features/debt/domain/plan_view.dart';
import 'package:nightjar/features/debt/domain/planned_extra.dart';
import 'package:nightjar/features/debt/domain/planned_extra_view.dart';
import 'package:nightjar/features/debt/domain/terms.dart';
import 'package:nightjar/features/debt/presentation/confirm_estimate_sheet.dart';
import 'package:nightjar/features/debt/presentation/debt_formats.dart';
import 'package:nightjar/features/debt/presentation/debt_plan_screen.dart' show beforeAfterCharts;
import 'package:nightjar/features/debt/presentation/debt_sheet.dart';
import 'package:nightjar/features/debt/presentation/follow_card_sheet.dart';
import 'package:nightjar/features/debt/presentation/log_payment_sheet.dart';
import 'package:nightjar/features/debt/presentation/old_statement_sheet.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_actions.dart';
import 'package:nightjar/features/debt/presentation/planned_extra_sheet.dart';
import 'package:nightjar/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:nightjar/shared/said.dart';
import 'package:nightjar/shared/snapshots.dart';
import 'package:nightjar/shared/widgets/credit_usage_view.dart';
import 'package:nightjar/shared/widgets/grouped_row.dart' show RowAction, showRowActions;
import 'package:nightjar/shared/widgets/months_line_chart.dart';
import 'package:nightjar/shared/widgets/pay_link.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/terms_history_list.dart';
import 'package:nightjar/shared/year_month.dart';

/// One debt: what its terms are, and what has actually been paid against it (debt-plan.md,
/// `/debt-plan/{id}`). The route takes the **id**, never a slug: a slug would leak the name.
///
/// One region order: **terms → balance → chart → history**, the web's at both viewports, with the
/// mobile artboard's stepper between debts. Three labels on the terms, not two; the balance never
/// solved; the at-minimum line named as the comparison; every payment row saying how it got here,
/// in the server's order; and a `VIEWER` with every figure and no control.
class DebtDetailScreen extends ConsumerStatefulWidget {
  const DebtDetailScreen({required this.id, this.tab, this.follow, super.key});

  final String id;

  /// The `follow` query parameter (ADR-0092): a card's id from its row on Accounts, `ask` from a
  /// plan row's More, which open the follow sheet; or `done` after a follow landed here.
  final String? follow;

  /// The `tab` query parameter as written: possibly absent, possibly nonsense.
  final String? tab;

  @override
  ConsumerState<DebtDetailScreen> createState() => _DebtDetailScreenState();
}

typedef _Detail = ({DebtDetail detail, DebtPaymentPage payments});

enum _More { follow, remove }

class _DebtDetailScreenState extends ConsumerState<DebtDetailScreen> {
  String? _notice;
  AppError? _actionError;

  /// The follow sheet a link asked for, opened once the debt and the cards are read.
  late String? _followAsked = widget.follow == 'done' ? null : widget.follow;

  @override
  void initState() {
    super.initState();
    if (widget.follow == 'done') {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _said(context.l10n.debt_follow_done);
      });
    }
  }

  List<Debt> get _everyDebt => ref.read(allDebtsProvider).data?.debts ?? const [];

  /// **More**: the quiet actions — Follow the linked card where a card may be followed, and
  /// Remove from plan on every debt.
  Future<void> _more(Debt debt) async {
    final l = context.l10n;
    final cards = followCandidates(debt, _accounts, _everyDebt);
    final choice = await showRowActions<_More>(
      context,
      title: l.transactions_actionsFor(debt.name),
      online: canWriteNowFrom(ref),
      actions: [
        if (cards.isNotEmpty)
          RowAction(_More.follow, Icons.credit_card_outlined, l.debt_follow_action),
        RowAction(_More.remove, Icons.archive_outlined, l.debt_archive_remove),
      ],
    );
    if (choice == null || !mounted) return;
    switch (choice) {
      case _More.follow:
        await _follow(debt);
      case _More.remove:
        await _remove(debt);
    }
  }

  /// Remove from plan, after a confirm that says what happens.
  Future<void> _remove(Debt debt) async {
    if (_offline()) return;
    final l = context.l10n;
    final sure = await confirmAction(
      context,
      heading: l.debt_archive_confirmTitle(debt.name),
      message: l.debt_archive_confirmBody,
      action: l.debt_archive_remove,
    );
    if (!sure || !mounted) return;
    await _write(() => ref.read(debtWriterProvider).archive(debt), l.debt_archive_removed);
  }

  /// Put back: it returns to the plan. Losing nothing, it does not ask first.
  Future<void> _putBack(Debt debt) async {
    if (_offline()) return;
    final l = context.l10n;
    await _write(() => ref.read(debtWriterProvider).unarchive(debt), l.debt_archive_putBackDone);
  }

  Future<void> _write(Future<void> Function() request, String done) async {
    setState(() {
      _actionError = null;
      _notice = null;
    });
    try {
      await request();
      _said(done);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  /// Follow the linked card (ADR-0092): the sheet, then the card-backed debt that took over.
  Future<void> _follow(Debt debt, {String? start}) async {
    if (_offline()) return;
    final cards = followCandidates(debt, _accounts, _everyDebt);
    if (cards.isEmpty) return;
    final id = await openSheet(
      context,
      FollowCardSheet(debt: debt, cards: cards, start: start ?? suggestedCard(debt, cards)?.id),
    );
    if (id != null && mounted) context.go('/more/debt-plan/${Uri.encodeComponent(id)}?follow=done');
  }

  /// Opens the sheet a link asked for, once: the debt and both lists are read by now.
  void _openAskedFollow(Debt debt) {
    final asked = _followAsked;
    if (asked == null) return;
    if (ref.read(allDebtsProvider).data == null || ref.read(accountsProvider).data == null) return;
    _followAsked = null;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_follow(debt, start: asked));
    });
  }

  /// A refused remove, said beside the list: the confirm dialog has no room for a sentence.
  AppError? _keptError;

  /// A refused removal of a change of terms, said beside the list (ADR-0056).
  AppError? _termsError;

  /// A refused delete of a planned extra, said beside the list (#68).
  AppError? _extrasError;

  bool _offline() {
    if (canWriteNowFrom(ref)) return false;
    setState(() {
      _actionError = const AppError.offline();
      _notice = null;
    });
    return true;
  }

  List<Account> get _accounts => ref.read(accountsProvider).data ?? const [];

  Future<void> _edit(Debt debt) async {
    if (_offline()) return;
    final bills = ref.read(billsProvider(_activeBills(ref))).data?.content ?? const <Bill>[];
    _said(
      await openSheet(
        context,
        DebtSheet(debt: debt, accounts: _accounts, bills: bills, currency: debt.currency),
      ),
    );
  }

  Future<void> _log(Debt debt) async {
    if (_offline()) return;
    _said(await openSheet(context, LogPaymentSheet(debt: debt, accounts: _accounts)));
  }

  /// *Pay extra on {name}*: the same sheet, framed as money on top of the plan (#68). For a card
  /// the plan reads from its account it is *Pay a card* for that card, its planned extra counted
  /// (#172): the card's money is a transfer into it, never a debt payment.
  Future<void> _payExtra(Debt debt) async {
    if (_offline()) return;
    final card = debt.balanceFromAccount ? debt.accountId : null;
    if (card != null) {
      _said(await showPayACardSheet(context, cardId: card, countExtra: true));
      return;
    }
    _said(
      await openSheet(context, LogPaymentSheet(debt: debt, accounts: _accounts, payExtra: true)),
    );
  }

  String get _currentMonth => CalendarDate.of(ref.read(clockProvider)()).iso.substring(0, 7);

  Future<void> _addExtra(Debt debt) async {
    if (_offline()) return;
    setState(() => _extrasError = null);
    _said(
      await openSheet(
        context,
        PlannedExtraSheet(
          debtId: debt.id,
          debtName: debt.name,
          month: _currentMonth,
          currency: debt.currency,
        ),
      ),
    );
  }

  Future<void> _editExtra(Debt debt, PlannedExtra row) async {
    if (_offline()) return;
    setState(() => _extrasError = null);
    _said(
      await openSheet(
        context,
        PlannedExtraSheet(
          row: row,
          debtId: debt.id,
          debtName: debt.name,
          month: _currentMonth,
          currency: debt.currency,
        ),
      ),
    );
  }

  /// Asks first, then deletes the row, a past one too. Payments counted toward it stay, unlinked.
  Future<void> _removeExtra(PlannedExtra row) async {
    if (_offline()) return;
    final outcome = await confirmDeletePlannedExtra(context, ref, row);
    if (!mounted || (outcome.said == null && outcome.error == null)) return;
    setState(() {
      _extrasError = outcome.error;
      _notice = null;
    });
    _said(outcome.said);
  }

  Future<void> _addStatement(Debt debt) async {
    if (_offline()) return;
    setState(() => _keptError = null);
    _said(await openSheet(context, OldStatementSheet(debt: debt)));
  }

  /// Asks first, then removes the kept balance by its own id: an old statement, or a replaced one
  /// such as a mistyped date (#74). A refusal is said beside the list.
  Future<void> _removeStatement(Debt debt, KeptBalance kept) async {
    if (_offline()) return;
    final l = context.l10n;
    final old = kept.isOldStatement;
    final sure = await confirmAction(
      context,
      heading: old ? l.debt_balances_removeTitle : l.debt_balances_removeTitleOther,
      message: l.debt_balances_removeBody(
        context.money(debt.money(kept.balance)),
        context.date(CalendarDate.parse(kept.date)),
      ),
      action: l.debt_balances_remove,
      destructive: true,
    );
    if (!sure || !mounted) return;
    setState(() {
      _keptError = null;
      _notice = null;
    });
    try {
      await ref.read(debtWriterProvider).removePastBalance(debt, kept.id);
      _said(old ? l.debt_balances_removed : l.debt_balances_removedOther);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _keptError = error);
    }
  }

  /// Asks first, then removes one change of terms by its own id. The terms fall back to the row
  /// before it. A refusal (the first row, a paid-off debt) is said beside the list.
  Future<void> _removeTerms(Debt debt, String termsId) async {
    if (_offline()) return;
    final l = context.l10n;
    final sure = await confirmAction(
      context,
      heading: l.terms_debt_removeTitle,
      message: l.terms_debt_removeBody,
      action: l.terms_remove,
      destructive: true,
    );
    if (!sure || !mounted) return;
    setState(() {
      _termsError = null;
      _notice = null;
    });
    try {
      await ref.read(debtWriterProvider).removeTerms(debt, termsId);
      _said(l.terms_removed);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _termsError = error);
    }
  }

  Future<void> _confirm(Debt debt) async {
    if (_offline()) return;
    setState(() => _notice = null);
    final outcome = await Navigator.of(context, rootNavigator: true).push<ConfirmOutcome>(
      MaterialPageRoute(fullscreenDialog: true, builder: (_) => ConfirmEstimateSheet(debt: debt)),
    );
    if (!mounted) return;
    switch (outcome) {
      case Confirmed(:final notice):
        _said(notice);
      // One sheet hands over to the other without leaving the page.
      case LogInstead():
        await _log(debt);
      case null:
        break;
    }
  }

  void _said(String? notice) {
    if (notice != null && mounted) {
      setState(() {
        _notice = notice;
        _actionError = null;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final detail = ref.watch(debtDetailProvider(widget.id));
    final payments = ref.watch(debtPaymentsProvider(widget.id));
    // The siblings, for the stepper; the accounts, for "paid from"; the bills, for the edit sheet.
    final siblings = ref.watch(debtsProvider).data;
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    // Every debt, the archived too: Follow the linked card checks a card against them (ADR-0092).
    final every = ref.watch(allDebtsProvider).data?.debts ?? const <Debt>[];
    ref.watch(billsProvider(_activeBills(ref)));
    final page = combineSnapshots<_Detail>([
      detail,
      payments,
    ], () => (detail: detail.data!, payments: payments.data!));
    final error = _actionError;
    final debt = detail.data?.debt;
    if (debt != null && canWrite) _openAskedFollow(debt);

    return Screen(
      title: debt?.name ?? l.debt_title,
      leading: IconButton(
        tooltip: l.debt_detail_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/debt-plan'),
      ),
      onRefresh: () => Future.wait([
        ref.read(debtDetailProvider(widget.id).notifier).refresh(),
        ref.read(debtPaymentsProvider(widget.id).notifier).refresh(),
      ]),
      body: SnapshotView<_Detail>(
        snapshot: page,
        onRetry: () => unawaited(
          Future.wait([
            ref.read(debtDetailProvider(widget.id).notifier).refresh(),
            ref.read(debtPaymentsProvider(widget.id).notifier).refresh(),
          ]),
        ),
        builder: (context, data, stale) => _DetailBody(
          detail: data.detail,
          payments: data.payments,
          siblings: siblings,
          accounts: accounts,
          stale: stale,
          canWrite: canWrite,
          notice: _notice,
          tab: widget.tab,
          followCards: followCandidates(data.detail.debt, accounts, every),
          replacedBy: every
              .where((other) => other.replacesDebtId == data.detail.debt.id)
              .firstOrNull
              ?.id,
          onMore: () => _more(data.detail.debt),
          onFollow: () => _follow(data.detail.debt),
          onPutBack: () => _putBack(data.detail.debt),
          errorText: error == null
              ? null
              : writeErrorText(context, ref.watch(reachabilityProvider), error),
          onLog: () => _log(data.detail.debt),
          onPayExtra: () => _payExtra(data.detail.debt),
          onAddExtra: () => _addExtra(data.detail.debt),
          onEditExtra: (row) => _editExtra(data.detail.debt, row),
          onRemoveExtra: _removeExtra,
          extrasErrorText: _extrasError == null
              ? null
              : writeErrorText(context, ref.watch(reachabilityProvider), _extrasError!),
          onEdit: () => _edit(data.detail.debt),
          onConfirm: () => _confirm(data.detail.debt),
          onAddStatement: () => _addStatement(data.detail.debt),
          onRemoveStatement: (kept) => _removeStatement(data.detail.debt, kept),
          onRemoveTerms: (id) => _removeTerms(data.detail.debt, id),
          termsErrorText: _termsError == null
              ? null
              : writeErrorText(context, ref.watch(reachabilityProvider), _termsError!),
          keptErrorText: _keptError == null
              ? null
              : writeErrorText(context, ref.watch(reachabilityProvider), _keptError!),
        ),
      ),
    );
  }
}

BillsQuery _activeBills(WidgetRef ref) =>
    BillsQuery(currentPeriod(ref.read(clockProvider)()), includeInactive: false);

class _DetailBody extends ConsumerWidget {
  const _DetailBody({
    required this.detail,
    required this.payments,
    required this.siblings,
    required this.accounts,
    required this.stale,
    required this.canWrite,
    required this.notice,
    required this.tab,
    required this.followCards,
    required this.replacedBy,
    required this.onMore,
    required this.onFollow,
    required this.onPutBack,
    required this.errorText,
    required this.onLog,
    required this.onPayExtra,
    required this.onAddExtra,
    required this.onEditExtra,
    required this.onRemoveExtra,
    required this.extrasErrorText,
    required this.onEdit,
    required this.onConfirm,
    required this.onAddStatement,
    required this.onRemoveStatement,
    required this.onRemoveTerms,
    required this.keptErrorText,
    required this.termsErrorText,
  });

  final DebtDetail detail;
  final DebtPaymentPage payments;
  final DebtList? siblings;
  final List<Account> accounts;
  final Widget? stale;
  final bool canWrite;
  final String? notice;
  final String? tab;

  /// The cards this debt may follow (ADR-0092); empty for any other debt.
  final List<Account> followCards;

  /// The card-backed debt that took this archived one over, or null.
  final String? replacedBy;
  final VoidCallback onMore;
  final VoidCallback onFollow;
  final VoidCallback onPutBack;
  final String? errorText;
  final VoidCallback onLog;
  final VoidCallback onPayExtra;
  final VoidCallback onAddExtra;
  final void Function(PlannedExtra row) onEditExtra;
  final void Function(PlannedExtra row) onRemoveExtra;
  final String? extrasErrorText;
  final VoidCallback onEdit;
  final VoidCallback onConfirm;
  final VoidCallback onAddStatement;
  final void Function(KeptBalance kept) onRemoveStatement;
  final void Function(String termsId) onRemoveTerms;
  final String? keptErrorText;
  final String? termsErrorText;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final f = formatsOf(context);
    final debt = detail.debt;
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    final failure = errorText;
    final tabs = debtTabsOf(detail);
    // The URL first, then the tab last chosen this session, else Overview; hidden or unknown too.
    final wanted = DebtTab.named(tab) ?? ref.watch(debtTabProvider);
    final selected = wanted != null && tabs.contains(wanted) ? wanted : DebtTab.overview;
    String to(String id) => '/more/debt-plan/${Uri.encodeComponent(id)}?tab=${selected.name}';

    // The household's debts in rung order, for the stepper. A debt outside the ladder has no
    // position to step through.
    final ladder = [...?siblings?.debts.where((d) => d.rung != null)]
      ..sort((a, b) => a.rung!.compareTo(b.rung!));
    final at = ladder.indexWhere((d) => d.id == debt.id);
    final previous = at > 0 ? ladder[at - 1] : null;
    final next = at != -1 && at < ladder.length - 1 ? ladder[at + 1] : null;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Lede(context.said(namingOf(debt, f))),
        if (debt.payAtUrl != null)
          Gutter(
            child: PayLink(url: debt.payAtUrl, host: debt.payAtHost),
          ),
        if (previous != null || next != null)
          Gutter(
            child: Semantics(
              container: true,
              label: l.debt_detail_switcher,
              child: Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s1,
                children: [
                  if (previous != null)
                    OutlinedButton(
                      onPressed: () => context.go(to(previous.id)),
                      child: Text(l.debt_detail_previous(previous.name)),
                    ),
                  if (next != null)
                    OutlinedButton(
                      onPressed: () => context.go(to(next.id)),
                      child: Text(l.debt_detail_next(next.name)),
                    ),
                ],
              ),
            ),
          ),
        // A card read from its ledger is paid from the card's page (money-flow.md).
        if (debt.balanceFromAccount) Lede(l.debt_detail_fromCard),
        // Removed from the plan: still readable, out of every total, and put back here.
        if (debt.archived)
          _QuietCard(
            text: l.debt_archive_here,
            more: replacedBy == null
                ? null
                : TextButton(
                    onPressed: () =>
                        context.go('/more/debt-plan/${Uri.encodeComponent(replacedBy!)}'),
                    child: Text('${l.debt_follow_replacedBy} ${l.debt_follow_open}'),
                  ),
            action: canWrite
                ? OutlinedButton(onPressed: onPutBack, child: Text(l.debt_archive_putBack))
                : null,
          ),
        if (debt.replacesDebtId case final older?)
          Gutter(
            child: Wrap(
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(l.debt_follow_replaces),
                TextButton(
                  onPressed: () => context.go('/more/debt-plan/${Uri.encodeComponent(older)}'),
                  child: Text(l.debt_follow_open),
                ),
              ],
            ),
          ),
        // Follow the linked card (ADR-0092): offered here only when one card looks like this debt.
        if (suggestedCard(debt, followCards) case final card? when canWrite)
          _QuietCard(
            text: card.bank != null
                ? l.debt_follow_offerBank(card.name)
                : l.debt_follow_offerHand(card.name),
            action: OutlinedButton(onPressed: onFollow, child: Text(l.debt_follow_action)),
          ),
        if (canWrite)
          Gutter(
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              children: [
                if (!debt.balanceFromAccount)
                  FilledButton(onPressed: onLog, child: Text(l.debt_detail_logPayment)),
                // Money on top of the plan: not for a debt that is paid off and takes no more. A
                // card read from its ledger is paid with Pay a card, which this opens (#172).
                if (!debt.paidOff)
                  Semantics(
                    button: true,
                    label: l.debt_payExtra_named(debt.name),
                    excludeSemantics: true,
                    child: OutlinedButton(
                      onPressed: onPayExtra,
                      child: Text(l.debt_payExtra_action),
                    ),
                  ),
                OutlinedButton(onPressed: onEdit, child: Text(l.debt_editTerms)),
                if (debt.estimated)
                  OutlinedButton(onPressed: onConfirm, child: Text(l.debt_detail_confirmBalance)),
                if (!debt.archived)
                  Semantics(
                    button: true,
                    label: '${l.debt_more} ${debt.name}',
                    excludeSemantics: true,
                    child: TextButton(onPressed: onMore, child: Text(l.debt_more)),
                  ),
              ],
            ),
          ),
        if (stale != null) Gutter(child: stale!),
        if (notice != null) Gutter(child: NoticeBanner(text: notice!, success: true)),
        if (failure != null)
          Gutter(
            child: NoticeBanner(icon: Icons.error_outline, text: failure),
          ),
        Gutter(
          child: Text(
            context.said(summaryOf(debt, f)),
            style: text.titleMedium,
            textDirection: context.amountDirection,
          ),
        ),
        // A change already scheduled (ADR-0056); the terms below are today's.
        if (debt.nextTermsChange != null)
          Gutter(
            child: Text(
              l.terms_debt_changesFrom(f.month(debt.nextTermsChange)),
              style: text.bodySmall?.copyWith(color: c.ink2),
            ),
          ),
        _DebtTabBar(
          tabs: tabs,
          selected: selected,
          onSelect: (tab) {
            ref.read(debtTabProvider.notifier).tab = tab;
            context.go('/more/debt-plan/${Uri.encodeComponent(debt.id)}?tab=${tab.name}');
          },
        ),
        // The panel sits in the page's own scroll, so a long one scrolls with the header.
        ...switch (selected) {
          DebtTab.overview => [
            PlanCard(
              title: l.debt_detail_balanceHeading,
              children: [
                AmountText(debt.money(debt.balance), style: text.headlineMedium),
                Text(
                  context.message(balanceLabelKey(debt)),
                  style: text.bodyMedium?.copyWith(
                    color: debt.estimated ? c.warning : c.ink2,
                    fontStyle: debt.estimated ? FontStyle.italic : null,
                  ),
                ),
                // Kept by a loan at the bank (#165, bank-connections.md rule 32b): the bank's day
                // and the last check, a line each (#174, rule 33b); one line from an older server.
                if (debt.balanceSource == 'LINKED_STATEMENT' && debt.bankCheck != null)
                  for (final line in bankLines(
                    context,
                    figureDay: debt.balanceAsOf,
                    check: debt.bankCheck,
                    now: ref.watch(clockProvider)(),
                  ))
                    CardNote(line)
                else if (debt.balanceSource == 'LINKED_STATEMENT')
                  CardNote(context.said(balanceLineOf(debt, f)))
                else if (!debt.balanceFromAccount) ...[
                  // Kept by hand: say so, and what keeps it current (#174).
                  CardNote(debt.estimated ? l.debt_byHand_estimate : l.debt_byHand),
                  if (!debt.estimated && canWrite)
                    Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: TextButton(onPressed: onLog, child: Text(l.debt_detail_logPayment)),
                    ),
                ],
                const SizedBox(height: SpaceTokens.s2),
                switch (progressOf(debt, f)) {
                  final Said progress => Sentence(context.said(progress)),
                  null => CardNote(l.debt_noProgress),
                },
                SecuredEquityLine(debtId: debt.id),
                if (debt.estimated && canWrite) ...[
                  const SizedBox(height: SpaceTokens.s3),
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: OutlinedButton(
                      onPressed: onConfirm,
                      child: Text(l.debt_detail_confirmBalance),
                    ),
                  ),
                ],
                if (bothDatesOf(debt, f) case final said?) ...[
                  const SizedBox(height: SpaceTokens.s2),
                  Sentence(context.said(said), style: text.titleSmall),
                ],
                // The balance against the limit: the card's when held at one, else its own (#64).
                if (debt.creditUsage case final usage?) ...[
                  const SizedBox(height: SpaceTokens.s4),
                  CreditUsageView(usage: usage),
                ],
              ],
            ),
            _OverTimeCard(detail: detail, f: f),
          ],
          DebtTab.payments => [
            _HistoryCard(
              debt: debt,
              payments: payments,
              accounts: accounts,
              canWrite: canWrite,
              f: f,
              onLog: onLog,
            ),
            // Planned extra payments (#68): its own read, and never a reason to fail the page. A
            // server a release behind answers 404 and the card is simply absent.
            if (_extrasOf(ref.watch(plannedExtrasProvider(debt.id)))
                case final List<PlannedExtra> rows)
              _PlannedExtrasCard(
                debt: debt,
                rows: rows,
                currentMonth: CalendarDate.of(ref.watch(clockProvider)()).iso.substring(0, 7),
                canWrite: canWrite,
                errorText: extrasErrorText,
                f: f,
                onAdd: onAddExtra,
                onEdit: onEditExtra,
                onRemove: onRemoveExtra,
              ),
            // Its own read, and never a reason to fail the page: a server a release behind has
            // none, and then the card is simply absent.
            if (_keptOf(ref.watch(keptBalancesProvider(debt.id))) case final KeptBalancePage kept)
              _KeptBalancesCard(
                debt: debt,
                kept: kept,
                canWrite: canWrite,
                errorText: keptErrorText,
                f: f,
                onAdd: onAddStatement,
                onRemove: onRemoveStatement,
              ),
          ],
          DebtTab.schedule => [
            if (detail.knowsSchedule) _ScheduleCard(debt: debt, f: f),
            if (detail.interestSaved != null) _SavedCard(detail: detail, f: f),
          ],
          DebtTab.terms => [
            _TermsCard(debt: debt, f: f),
            if (debt.billPayment != null) _SplitCard(debt: debt, canWrite: canWrite, f: f),
            // Its own read, and never a reason to fail the page: a server a release behind has
            // none, and then the card is simply absent.
            if (_termsOf(ref.watch(debtTermsProvider(debt.id))) case final List<DebtTermsRow> rows)
              _ChangesOverTimeCard(
                debt: debt,
                rows: rows,
                canWrite: canWrite,
                errorText: termsErrorText,
                f: f,
                onRemove: onRemoveTerms,
              ),
          ],
        },
      ],
    );
  }
}

/// The kept balances to show, or null: a release behind (404), or a read that failed with nothing
/// cached. A stale copy is still shown — the debt page above it is labelled when its own is.
KeptBalancePage? _keptOf(Snapshot<KeptBalancePage> snapshot) =>
    snapshot.error?.status == 404 ? null : snapshot.data;

/// The planned extras to show, or null: a release behind (404), or a read that failed with nothing
/// cached. A stale copy is still shown.
List<PlannedExtra>? _extrasOf(Snapshot<PlannedExtraPage> snapshot) =>
    snapshot.error?.status == 404 ? null : snapshot.data?.content;

/// The history of terms to show, or null: a release behind (404), or a read that failed with
/// nothing cached. A stale copy is still shown.
List<DebtTermsRow>? _termsOf(Snapshot<List<DebtTermsRow>> snapshot) =>
    snapshot.error?.status == 404 ? null : snapshot.data;

/// The sections of one debt (#59). The name is what `?tab=` carries.
enum DebtTab {
  overview,
  payments,
  schedule,
  terms;

  static DebtTab? named(String? name) {
    for (final tab in values) {
      if (tab.name == name) return tab;
    }
    return null;
  }

  String label(BuildContext context) => context.message('debt.detail.tabs.$name');
}

/// The tabs this debt has. Schedule is there only when there is something to put in it: a server a
/// release behind sends neither the saving nor the schedule, and an empty tab would be a puzzle.
List<DebtTab> debtTabsOf(DebtDetail detail) {
  final hasSchedule = detail.interestSaved != null || detail.knowsSchedule;
  return [
    for (final tab in DebtTab.values)
      if (tab != DebtTab.schedule || hasSchedule) tab,
  ];
}

/// The tab last chosen, kept in memory for the app's lifetime and never written anywhere.
final class DebtTabNotifier extends Notifier<DebtTab?> {
  @override
  DebtTab? build() => null;

  DebtTab? get tab => state;

  set tab(DebtTab? tab) => state = tab;
}

final debtTabProvider = NotifierProvider<DebtTabNotifier, DebtTab?>(DebtTabNotifier.new);

/// A Material tab bar with no `TabBarView`: the panels live in the page's own scroll. Scrollable,
/// so a long label or a large text scale never squeezes one off screen; the indicator underlines
/// the selected tab, so it is not marked by colour alone.
class _DebtTabBar extends StatefulWidget {
  const _DebtTabBar({required this.tabs, required this.selected, required this.onSelect});

  final List<DebtTab> tabs;
  final DebtTab selected;
  final ValueChanged<DebtTab> onSelect;

  @override
  State<_DebtTabBar> createState() => _DebtTabBarState();
}

class _DebtTabBarState extends State<_DebtTabBar> with SingleTickerProviderStateMixin {
  late TabController _controller = _make();

  TabController _make() => TabController(
    length: widget.tabs.length,
    vsync: this,
    initialIndex: widget.tabs.indexOf(widget.selected).clamp(0, widget.tabs.length - 1),
  );

  @override
  void didUpdateWidget(_DebtTabBar old) {
    super.didUpdateWidget(old);
    if (old.tabs.length != widget.tabs.length) {
      _controller.dispose();
      _controller = _make();
    } else {
      final at = widget.tabs.indexOf(widget.selected);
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
    return Semantics(
      container: true,
      label: context.l10n.debt_detail_tabs_label,
      child: DecoratedBox(
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: c.line)),
        ),
        child: TabBar(
          controller: _controller,
          isScrollable: true,
          tabAlignment: TabAlignment.start,
          labelColor: c.ink,
          unselectedLabelColor: c.ink2,
          indicatorColor: c.brand,
          indicatorWeight: 3,
          dividerColor: c.line,
          labelStyle: Theme.of(context).textTheme.titleSmall,
          unselectedLabelStyle: Theme.of(context).textTheme.titleSmall,
          onTap: (index) => widget.onSelect(widget.tabs[index]),
          tabs: [
            for (final tab in widget.tabs)
              // The tab's own semantics carry its label, selected state and place (2 of 4).
              Tab(text: tab.label(context)),
          ],
        ),
      ),
    );
  }
}

/// 1. Loan terms — the solver panel, with its own count and its promise. Unmarked cells are the
/// household's word; `Solved` is the app's arithmetic; *from your plan* is the ladder's allocation.
class _TermsCard extends StatelessWidget {
  const _TermsCard({required this.debt, required this.f});

  final Debt debt;
  final Formats f;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final cells = termsOf(debt, f);
    return PlanCard(
      title: l.debt_terms_heading,
      children: [
        CardNote('${context.said(termCountOf(cells, f))} ${l.debt_terms_promise}'),
        HelpToggle(text: l.debt_terms_help, label: l.common_helpToggle),
        const SizedBox(height: SpaceTokens.s2),
        // The condensed grid of the mobile artboard: two cells a row, one at large text.
        LayoutBuilder(
          builder: (context, constraints) {
            final columns = MediaQuery.textScalerOf(context).scale(10) > 15 ? 1 : 2;
            final width = (constraints.maxWidth - SpaceTokens.s2 * (columns - 1)) / columns;
            return Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                for (final cell in cells)
                  SizedBox(
                    width: width,
                    child: Container(
                      padding: const EdgeInsetsDirectional.all(SpaceTokens.s2),
                      decoration: BoxDecoration(
                        color: c.surface,
                        borderRadius: BorderRadius.circular(RadiusTokens.sm),
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            context.message(cell.labelKey),
                            style: text.labelSmall?.copyWith(color: c.ink2),
                          ),
                          if (cell.missingKey != null)
                            Text(
                              context.message(cell.missingKey!),
                              style: text.bodyMedium?.copyWith(color: c.ink2),
                            )
                          else
                            Text(
                              cell.value,
                              textDirection: context.amountDirection,
                              style: text.titleSmall,
                            ),
                          if (cell.source == TermSource.solved)
                            Padding(
                              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                              child: Tag(l.debt_source_SOLVED, strong: true),
                            )
                          else if (cell.source == TermSource.fromPlan)
                            Padding(
                              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                              child: Tag(l.debt_source_FROM_PLAN),
                            ),
                        ],
                      ),
                    ),
                  ),
              ],
            );
          },
        ),
        CardNote(context.said(balanceLineOf(debt, f))),
        CardNote(l.debt_terms_balanceNeverSolved),
        if (originationOf(debt, f) case final said?) CardNote(context.said(said)),
      ],
    );
  }
}

/// What the linked bill pays: the split, once answered, or the question until it is. Until the
/// household says what the rest of a bill above the minimum is, only the minimum counts.
class _SplitCard extends ConsumerStatefulWidget {
  const _SplitCard({required this.debt, required this.canWrite, required this.f});

  final Debt debt;
  final bool canWrite;
  final Formats f;

  @override
  ConsumerState<_SplitCard> createState() => _SplitCardState();
}

class _SplitCardState extends ConsumerState<_SplitCard> {
  final _form = GlobalKey<FormState>();
  final _escrow = TextEditingController();
  final _insurance = TextEditingController();
  final _fees = TextEditingController();
  bool _busy = false;
  AppError? _error;

  @override
  void dispose() {
    for (final c in [_escrow, _insurance, _fees]) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(debtWriterProvider)
          .answerSplit(
            widget.debt,
            escrow: _escrow.text,
            insurance: _insurance.text,
            fees: _fees.text,
          );
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final debt = widget.debt;
    final f = widget.f;
    final question = splitQuestionOf(debt, f);
    final error = _error;
    TextFormField field(TextEditingController controller, String label) => TextFormField(
      controller: controller,
      keyboardType: const TextInputType.numberWithOptions(decimal: true),
      autocorrect: false,
      enableSuggestions: false,
      decoration: InputDecoration(labelText: label),
      validator: (value) => amountProblem(context, value, required: false),
    );
    return PlanCard(
      title: l.debt_split_heading,
      children: [
        if (question == null)
          for (final said in splitOf(debt, f)) Sentence(context.said(said))
        else ...[
          Sentence(context.said(question), style: Theme.of(context).textTheme.titleSmall),
          CardNote(l.debt_split_askNote),
          if (widget.canWrite)
            Form(
              key: _form,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  fieldGap,
                  field(_escrow, l.debt_field_escrow),
                  fieldGap,
                  field(_insurance, l.debt_field_insurance),
                  fieldGap,
                  field(_fees, l.debt_field_fees),
                  CardNote(l.debt_field_splitHint),
                  if (error != null)
                    NoticeBanner(
                      icon: Icons.error_outline,
                      text: writeErrorText(context, ref.watch(reachabilityProvider), error),
                    ),
                  const SizedBox(height: SpaceTokens.s2),
                  Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: FilledButton(
                      onPressed: _busy || !canWriteNow(ref) ? null : _save,
                      child: Text(_busy ? l.common_saving : l.debt_split_save),
                    ),
                  ),
                  const OfflineNote(),
                ],
              ),
            ),
        ],
      ],
    );
  }
}

/// Interest saved against the debt at its own minimum, with the subtraction written out, and the
/// interest paid so far drawn both ways.
class _SavedCard extends StatelessWidget {
  const _SavedCard({required this.detail, required this.f});

  final DebtDetail detail;
  final Formats f;

  @override
  Widget build(BuildContext context) {
    final debt = detail.debt;
    final lines = detail.beforeAfter;
    final charts = lines == null
        ? const <Widget>[]
        : beforeAfterCharts(context, lines, debt.currency, f);
    return PlanCard(
      title: context.l10n.debt_saved_heading,
      children: [
        for (final said in savedOf(detail.interestSaved, debt.currency, f))
          Sentence(context.said(said)),
        // The interest chart alone: the balance chart above already carries the at-minimum line.
        ...charts.take(3),
      ],
    );
  }
}

/// The schedule, read when opened: one line a year, each opening to its months.
class _ScheduleCard extends StatefulWidget {
  const _ScheduleCard({required this.debt, required this.f});

  final Debt debt;
  final Formats f;

  @override
  State<_ScheduleCard> createState() => _ScheduleCardState();
}

class _ScheduleCardState extends State<_ScheduleCard> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return PlanCard(
      title: l.debt_schedule_heading,
      children: [
        if (!_open)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: () => setState(() => _open = true),
              child: Text(l.debt_schedule_show),
            ),
          )
        else
          _ScheduleBody(debt: widget.debt, f: widget.f),
      ],
    );
  }
}

class _ScheduleBody extends ConsumerWidget {
  const _ScheduleBody({required this.debt, required this.f});

  final Debt debt;
  final Formats f;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final snapshot = ref.watch(debtScheduleProvider(debt.id));
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.ink2);
    return SnapshotView<DebtSchedule>(
      snapshot: snapshot,
      onRetry: () => unawaited(ref.read(debtScheduleProvider(debt.id).notifier).refresh()),
      builder: (context, schedule, stale) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ?stale,
          for (final said in scheduleNotesOf(schedule, f)) CardNote(context.said(said)),
          for (final year in schedule.years)
            ExpansionTile(
              tilePadding: EdgeInsetsDirectional.zero,
              childrenPadding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
              title: Text(
                context.said(scheduleYearOf(year, schedule.currency, f)),
                style: text.bodyMedium,
              ),
              children: [
                for (final month in year.months)
                  Padding(
                    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(f.month(month.month), style: text.titleSmall),
                              Text(
                                context.l10n.debt_history_split(
                                  f.money(month.interest, schedule.currency),
                                  f.money(month.principal, schedule.currency),
                                ),
                                style: muted,
                              ),
                              Text(
                                context.l10n.debt_history_after(
                                  f.money(month.closingBalance, schedule.currency),
                                ),
                                style: muted,
                              ),
                              // Only in a month that has one: the schedule's planned-extra column.
                              if (month.hasPlannedExtra)
                                Text(
                                  context.l10n.debt_schedule_plannedExtraLine(
                                    f.money(month.plannedExtra!, schedule.currency),
                                  ),
                                  style: muted,
                                ),
                            ],
                          ),
                        ),
                        const SizedBox(width: SpaceTokens.s2),
                        AmountText(Money.fromWire(month.paid, schedule.currency)),
                      ],
                    ),
                  ),
              ],
            ),
        ],
      ),
    );
  }
}

/// 3. Balance over time: what is being paid, against **the comparison** at the minimum.
class _OverTimeCard extends StatelessWidget {
  const _OverTimeCard({required this.detail, required this.f});

  final DebtDetail detail;
  final Formats f;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final debt = detail.debt;
    ChartSeries line(
      List<SeriesPoint> points,
      String name,
      String id, {
      required bool compared,
      bool accent2 = false,
    }) {
      final first = points.isEmpty ? null : points.first;
      final last = points.isEmpty ? null : points.last;
      return ChartSeries(
        id: id,
        name: name,
        compared: compared,
        accent2: accent2,
        points: [for (final p in points) ChartPoint(p.month, p.balance)],
        said: first == null || last == null
            ? l.debt_chart_saidNothing(
                name,
                context.message(projectionReasonKey(debt.projectionReason)),
              )
            : l.debt_chart_said(
                name,
                f.money(first.balance, debt.currency),
                f.month(first.month),
                f.money(last.balance, debt.currency),
                f.month(last.month),
              ),
      );
    }

    final pace = line(detail.pace, l.debt_chart_pace, 'pace', compared: false);
    // Paying the minimum is the plan here: one line, one story.
    final inPlan = detail.inYourPlan.isEmpty
        ? null
        : line(
            detail.inYourPlan,
            l.debt_chart_inYourPlan,
            'in-your-plan',
            compared: false,
            accent2: true,
          );
    final base = detail.atMinimumIsTheSameLine
        ? [pace]
        : [pace, line(detail.atMinimum, l.debt_chart_atMinimum, 'at-minimum', compared: true)];
    final lines = [...base, ?inPlan];
    // The two answers the page always drew; the plan line is on top of them, not one of them.
    final drawn = base.where((s) => s.points.length >= 2).length;
    final regular = f.money(debt.payment ?? debt.minimumPayment, debt.currency);
    final assumes = l.debt_chart_detailAssumes(regular);
    final buying = buyingOf(detail, f);
    return PlanCard(
      title: l.debt_detail_overTime,
      children: [
        MonthsLineChart(
          label: l.debt_detail_overTime,
          series: lines,
          marker: debt.payoffMonth == null
              ? null
              : ChartMarker(
                  debt.payoffMonth!,
                  l.debt_chart_clearsMarker(f.month(debt.payoffMonth)),
                ),
          assumption: detail.seriesMonthStride > 1
              ? '$assumes ${l.debt_chart_stride(f.count(detail.seriesMonthStride))}'
              : assumes,
          // A debt whose payment never covers its interest has no line: said, not an empty box.
          unavailable: drawn == 0
              ? l.debt_chart_noLine(context.message(projectionReasonKey(debt.projectionReason)))
              : '',
        ),
        if (buying != null) ...[
          const SizedBox(height: SpaceTokens.s2),
          Sentence(context.said(buying), style: Theme.of(context).textTheme.titleSmall),
        ],
        // Kinder than reality — said only where that line was drawn.
        if (inPlan != null) CardNote(l.debt_chart_inYourPlanNote(regular)),
        if (drawn > 1) ...[
          CardNote(l.debt_chart_atMinimumNote),
          HelpToggle(text: l.debt_chart_help, label: l.common_helpToggle),
        ],
      ],
    );
  }
}

/// *Changes over time* (ADR-0056): each change of terms, newest first, saying only what moved.
/// **Remove** is for a household member who can write, and not on a paid-off debt, whose terms the
/// server leaves alone (`debt-paid-off`) — the card says so instead. The server enforces both.
class _ChangesOverTimeCard extends StatelessWidget {
  const _ChangesOverTimeCard({
    required this.debt,
    required this.rows,
    required this.canWrite,
    required this.errorText,
    required this.f,
    required this.onRemove,
  });

  final Debt debt;
  final List<DebtTermsRow> rows;
  final bool canWrite;
  final String? errorText;
  final Formats f;
  final void Function(String termsId) onRemove;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final failure = errorText;
    return PlanCard(
      title: l.terms_debt_heading,
      children: [
        CardNote(l.terms_debt_lede),
        if (failure != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: failure),
          ),
        if (debt.paidOff && canWrite) CardNote(l.terms_debt_paidOff),
        TermsHistoryList(
          rows: debtTermsHistory(rows, f),
          label: l.terms_debt_heading,
          canRemove: canWrite && !debt.paidOff,
          onRemove: onRemove,
        ),
        if (rows.length < 2) CardNote(l.terms_none_yet),
      ],
    );
  }
}

/// *Planned extra payments* (#68, ADR-0057): money known in advance for one month, on top of the
/// minimums and the regular extra. Rows this month and later come first, then the months that have
/// passed as history. A past row is deletable and never editable; a row with payments counted
/// toward it keeps its month and debt (the sheet says so). A `VIEWER` reads the rows and has no
/// control; the server enforces both.
class _PlannedExtrasCard extends StatelessWidget {
  const _PlannedExtrasCard({
    required this.debt,
    required this.rows,
    required this.currentMonth,
    required this.canWrite,
    required this.errorText,
    required this.f,
    required this.onAdd,
    required this.onEdit,
    required this.onRemove,
  });

  final Debt debt;
  final List<PlannedExtra> rows;

  /// `YYYY-MM`: earlier rows are history.
  final String currentMonth;
  final bool canWrite;
  final String? errorText;
  final Formats f;
  final VoidCallback onAdd;
  final void Function(PlannedExtra row) onEdit;
  final void Function(PlannedExtra row) onRemove;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final failure = errorText;
    final locale = context.localeName;
    return PlanCard(
      title: l.plannedExtra_heading,
      // A paid-off debt takes no more money, so there is nothing to plan for it.
      action: canWrite && !debt.paidOff
          ? OutlinedButton(onPressed: onAdd, child: Text(l.plannedExtra_add))
          : null,
      children: [
        CardNote(l.plannedExtra_lede),
        if (failure != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: failure),
          ),
        if (rows.isEmpty)
          CardNote(l.plannedExtra_empty)
        else
          Semantics(
            container: true,
            label: l.plannedExtra_caption(debt.name),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (final row in plannedExtrasForList(rows, currentMonth))
                  _plannedExtraRow(context, row, muted, locale),
              ],
            ),
          ),
      ],
    );
  }

  Widget _plannedExtraRow(BuildContext context, PlannedExtra row, TextStyle? muted, String locale) {
    final l = context.l10n;
    final c = context.colors;
    final past = isPastMonth(row.month, currentMonth);
    final month = monthText(row.month, locale);
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: c.line)),
      ),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s1,
        children: [
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(month, style: Theme.of(context).textTheme.titleSmall),
              Text(context.said(plannedExtraProgressSaid(row, f)), style: muted),
              if (past) Text(l.plannedExtra_history, style: muted),
              if (row.note != null && row.note!.isNotEmpty) Text(row.note!, style: muted),
            ],
          ),
          Wrap(
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              AmountText(Money.fromWire(row.amount, row.currency)),
              ...plannedExtraButtons(
                context,
                month: row.month,
                canWrite: canWrite,
                past: past,
                onEdit: () => onEdit(row),
                onDelete: () => onRemove(row),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

/// *Kept balances* (#73): what the history is built from — the balance the debt started with, each
/// confirmation and its old statements — and the way to push it back with an old statement. Hidden
/// writes for a `VIEWER` and for a debt read from a card's ledger; the server enforces both.
class _KeptBalancesCard extends StatelessWidget {
  const _KeptBalancesCard({
    required this.debt,
    required this.kept,
    required this.canWrite,
    required this.errorText,
    required this.f,
    required this.onAdd,
    required this.onRemove,
  });

  final Debt debt;
  final KeptBalancePage kept;
  final bool canWrite;
  final String? errorText;
  final Formats f;
  final VoidCallback onAdd;
  final void Function(KeptBalance kept) onRemove;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final failure = errorText;
    return PlanCard(
      title: l.debt_balances_heading,
      // An old statement is added to a debt with an anchor of its own: a card's ledger has none.
      action: canWrite && !debt.balanceFromAccount
          ? OutlinedButton(onPressed: onAdd, child: Text(l.debt_balances_add))
          : null,
      children: [
        CardNote(l.debt_balances_lede),
        if (failure != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: failure),
          ),
        if (kept.content.isEmpty)
          CardNote(l.debt_balances_empty)
        else ...[
          Semantics(
            container: true,
            label: l.debt_balances_caption(debt.name),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (final balance in kept.content)
                  Container(
                    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                    decoration: BoxDecoration(
                      border: Border(bottom: BorderSide(color: c.line)),
                    ),
                    child: Wrap(
                      alignment: WrapAlignment.spaceBetween,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      spacing: SpaceTokens.s2,
                      runSpacing: SpaceTokens.s1,
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              context.date(CalendarDate.parse(balance.date)),
                              style: text.titleSmall,
                            ),
                            Text(
                              balance.isOldStatement
                                  ? l.debt_balances_PAST_STATEMENT
                                  : l.debt_balances_other,
                              style: muted,
                            ),
                          ],
                        ),
                        Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            AmountText(debt.money(balance.balance)),
                            if (balance.removable && canWrite) ...[
                              const SizedBox(width: SpaceTokens.s2),
                              Semantics(
                                label:
                                    (balance.isOldStatement
                                    ? l.debt_balances_removeLabel
                                    : l.debt_balances_removeLabelOther)(
                                      context.date(CalendarDate.parse(balance.date)),
                                    ),
                                button: true,
                                excludeSemantics: true,
                                child: OutlinedButton(
                                  onPressed: () => onRemove(balance),
                                  child: Text(l.debt_balances_remove),
                                ),
                              ),
                            ],
                          ],
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
          if (kept.hasMore) CardNote(l.debt_balances_more(f.count(kept.content.length))),
        ],
      ],
    );
  }
}

/// 4. Payment history, in the server's order, each row saying how it got here.
class _HistoryCard extends StatelessWidget {
  const _HistoryCard({
    required this.debt,
    required this.payments,
    required this.accounts,
    required this.canWrite,
    required this.f,
    required this.onLog,
  });

  final Debt debt;
  final DebtPaymentPage payments;
  final List<Account> accounts;
  final bool canWrite;
  final Formats f;
  final VoidCallback onLog;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: c.ink2);
    final names = {for (final a in accounts) a.id: a.name};
    final rows = payments.content;
    return PlanCard(
      title: l.debt_history_heading,
      action: canWrite && !debt.balanceFromAccount
          ? OutlinedButton(onPressed: onLog, child: Text(l.debt_history_add))
          : null,
      children: [
        if (rows.isEmpty)
          CardNote(l.debt_history_empty)
        else ...[
          CardNote(context.said(historyCountOf(rows, f))),
          for (final p in rows)
            Container(
              padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
              decoration: BoxDecoration(
                border: Border(bottom: BorderSide(color: c.line)),
              ),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(context.date(p.paidDate), style: text.titleSmall),
                        if (p.fromCardPayment case final card?) ...[
                          // Logged by a card payment (#66): it is undone there, not here.
                          Text(l.debt_history_fromCard(card.fromAccountName ?? ''), style: muted),
                          Sentence(l.debt_history_fromCardUndo, style: muted),
                          if (debt.accountId case final cardId?)
                            Align(
                              alignment: AlignmentDirectional.centerStart,
                              child: TextButton(
                                onPressed: () => openCard(context, cardId),
                                child: Text(l.debt_history_fromCardLink),
                              ),
                            ),
                        ] else
                          Text(context.message(provenanceKey(p.provenance)), style: muted),
                        Sentence(
                          l.debt_history_split(
                            context.money(p.money(p.interest)),
                            context.money(p.money(p.principal)),
                          ),
                          style: muted,
                        ),
                        Sentence(
                          l.debt_history_after(context.money(p.money(p.balanceAfter))),
                          style: muted,
                        ),
                        if (p.paidFromAccountId != null && names[p.paidFromAccountId] != null)
                          // A payment that also wrote its transaction says the stronger thing (#88).
                          Text(
                            p.recordedTransaction
                                ? l.debt_payment_takenFrom(names[p.paidFromAccountId]!)
                                : l.debt_history_paidFrom(names[p.paidFromAccountId]!),
                            style: muted,
                          ),
                        if (linkedPaymentSaid(p, f) case final said?)
                          Sentence(context.said(said), style: muted),
                        if (p.note != null) Text(p.note!, style: muted),
                      ],
                    ),
                  ),
                  const SizedBox(width: SpaceTokens.s2),
                  AmountText(p.money(p.amount)),
                ],
              ),
            ),
          if (payments.totalElements > rows.length)
            CardNote(l.debt_history_showAll(f.count(rows.length))),
        ],
        // The compounding rule in plain words, where somebody reading the splits meets it.
        CardNote(l.debt_history_compounding),
        HelpToggle(text: l.debt_history_help, label: l.common_helpToggle),
      ],
    );
  }
}

/// A quiet card on the debt's page: a line, then what to do about it (ADR-0092).
class _QuietCard extends StatelessWidget {
  const _QuietCard({required this.text, this.more, this.action});

  final String text;
  final Widget? more;
  final Widget? action;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s2,
      SpaceTokens.s4,
      SpaceTokens.s2,
    ),
    child: Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Sentence(text),
            ?more,
            if (action != null) ...[const SizedBox(height: SpaceTokens.s2), action!],
          ],
        ),
      ),
    ),
  );
}
