import 'dart:async';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/features/transactions/presentation/plan_candidate_options.dart';
import 'package:budget_owl/features/transactions/presentation/suggested_by_words.dart';
import 'package:budget_owl/shared/debt_box.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Pays a bill" (money out) or "Paycheck" (money in), on the entry form (#115).
///
/// **Optional, collapsed and quiet.** The options come from the server's `GET /api/plan-candidates`
/// for the form as it stands (the date, direction, account and payee), asked again a moment after
/// any of them changes. The list is the server's: a week either side of the date, short.
///
/// **Pre-filled only with the server's suggestion** (#115), which it makes only for a charge rule
/// or a payee named like the bill, never on the amount alone, and only while [prefill] holds (a new
/// transaction with no envelope chosen) and the person has not touched the field. The reason is the
/// field's hint. A re-read that no longer suggests it puts the field back on the new suggestion, or
/// on *Not linked*. Once the person chooses anything, *Not linked* included, it is theirs.
///
/// The choice goes back as [onChanged]: the body of `planLink`, built from what the server listed,
/// or null for nothing linked. The field is **hidden** (and reports null) when there is nothing to
/// choose **only** when the server has no such route (`404 request-rejected`), when the account is
/// in a foreign currency, or when the candidates cannot be read: a form that saves never waits for,
/// or fails on account of, this question. With nothing to choose it stays, disabled, and says so,
/// so the field does not come and go as the date moves.
class PlanLinkField extends ConsumerStatefulWidget {
  const PlanLinkField({
    required this.date,
    required this.outgoing,
    required this.accountId,
    required this.currency,
    required this.amount,
    required this.payeeName,
    required this.onChanged,
    this.prefill = false,
    this.onPending,
    this.accountName,
    super.key,
  });

  /// The chosen account's name, for "Remember: {payee} charges of about {amount} to {account}".
  final String? accountName;

  /// Whether the server's suggestion may be chosen for the person: a new transaction, no envelope.
  final bool prefill;

  final CalendarDate date;
  final bool outgoing;
  final String? accountId;
  final String? currency;

  /// The amount as typed, read only when the question is asked, for the informational "amount
  /// differs" tag. A change of it asks nothing again.
  final String Function() amount;
  final String payeeName;

  /// Told the `planLink` body when the choice changes, null when nothing is linked.
  final void Function(Map<String, Object>? body) onChanged;

  /// True while a choice is being re-checked against a form that changed under it (a moment after
  /// the date, direction, account or payee moves). A form should not save then: the link it would
  /// send is the one for the form as it was.
  final void Function({required bool pending})? onPending;

  @override
  ConsumerState<PlanLinkField> createState() => _PlanLinkFieldState();
}

class _PlanLinkFieldState extends ConsumerState<PlanLinkField> {
  static const _wait = Duration(milliseconds: 400);

  PlanCandidates? _candidates;
  String? _choice;
  bool _remember = false;
  bool _recordDebt = false;
  bool _open = false;

  /// The person has chosen, or ticked something, themselves: nothing is chosen for them again.
  bool _touched = false;

  /// [_choice] is the server's suggestion, chosen for the person.
  bool get _prefilled => widget.prefill && !_touched && _choice != null;
  Timer? _debounce;
  int _asked = 0;
  bool _pending = false;

  @override
  void initState() {
    super.initState();
    _schedule(Duration.zero);
  }

  @override
  void didUpdateWidget(PlanLinkField old) {
    super.didUpdateWidget(old);
    final moved =
        old.date != widget.date ||
        old.outgoing != widget.outgoing ||
        old.accountId != widget.accountId ||
        old.payeeName.trim() != widget.payeeName.trim();
    if (moved) {
      if (_choice != null) _setPending(pending: true);
      _schedule(_wait);
    }
  }

  void _setPending({required bool pending}) {
    if (_pending == pending) return;
    _pending = pending;
    // Not during a build: this is reached from didUpdateWidget.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _pending == pending) widget.onPending?.call(pending: pending);
    });
  }

  @override
  void dispose() {
    _debounce?.cancel();
    super.dispose();
  }

  void _schedule(Duration after) {
    _debounce?.cancel();
    _debounce = Timer(after, () => unawaited(_load()));
  }

  bool get _canRemember =>
      widget.outgoing &&
      widget.payeeName.trim().isNotEmpty &&
      _candidates?.billFor(_choice) != null;

  Map<String, Object>? get _body {
    final found = _candidates;
    final key = _choice;
    if (found == null || key == null) return null;
    final body = found.attachBody(
      key,
      rememberRule: _canRemember && _remember,
      recordDebt: _recordDebt,
    );
    return body.isEmpty ? null : body;
  }

  void _report() => widget.onChanged(_body);

  Future<void> _load() async {
    try {
      await _ask();
    } finally {
      if (mounted) _setPending(pending: false);
    }
  }

  Future<void> _ask() async {
    final accountId = widget.accountId;
    if (accountId == null || !ref.read(planLinkSupportProvider).formCandidates) {
      _clear();
      return;
    }
    final turn = ++_asked;
    try {
      final found = await ref
          .read(planLinkApiProvider)
          .formCandidates(
            date: widget.date,
            outgoing: widget.outgoing,
            amount: widget.amount().trim(),
            accountId: accountId,
            payeeName: widget.payeeName,
            currency: widget.currency,
          );
      if (!mounted || turn != _asked) return;
      setState(() {
        _candidates = found;
        if (widget.prefill && !_touched) {
          _choice = found.suggestion?.key;
          _recordDebt = _debtBoxFor(found, _choice);
        } else if (!found.offers(_choice)) {
          // A choice the new list does not offer is dropped, not carried to another bill.
          _choice = null;
          _remember = false;
          _recordDebt = false;
        }
      });
      _report();
    } on AppError {
      if (mounted && turn == _asked) _clear();
    }
  }

  void _clear() {
    if (!mounted) return;
    final had = _choice != null;
    setState(() {
      _candidates = null;
      _choice = null;
      _remember = false;
      _recordDebt = false;
    });
    if (had) _report();
  }

  void _choose(String? key) {
    setState(() {
      _touched = true;
      _choice = key;
      _remember = false;
      _recordDebt = _debtBoxFor(_candidates, key);
    });
    _report();
  }

  /// The debt box starts as it does everywhere a bill is marked paid (ADR-0086, debt_box.dart).
  static bool _debtBoxFor(PlanCandidates? found, String? key) {
    final bill = found?.billFor(key);
    return debtBoxTicked(
      offered: bill != null && bill.debtPrompt,
      loggedThisMonth: bill?.existingPayment,
    );
  }

  @override
  Widget build(BuildContext context) {
    final supported = ref.watch(planLinkSupportProvider.select((s) => s.formCandidates));
    final found = _candidates;
    if (!supported || found == null || found.reason == 'FOREIGN_CURRENCY') {
      return const SizedBox.shrink();
    }
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    if (!found.hasQuestion) {
      final title = widget.outgoing ? l.transactions_paysBill : l.transactions_paycheck;
      final none = widget.outgoing
          ? l.transactions_planNoneNear
          : l.transactions_planNoneNearIncome;
      return Padding(
        padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Semantics(
              label: '$title, $none',
              excludeSemantics: true,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Text(title, style: text.labelLarge?.copyWith(color: c.muted)),
                    Text(none, style: text.bodyMedium?.copyWith(color: c.muted)),
                  ],
                ),
              ),
            ),
            Text(l.transactions_planLater, style: text.bodySmall?.copyWith(color: c.muted)),
          ],
        ),
      );
    }
    final title = widget.outgoing ? l.transactions_paysBill : l.transactions_paycheck;
    final bill = found.billFor(_choice);
    final paycheck = found.income.where((one) => one.key == _choice).firstOrNull;
    final summary = bill != null
        ? l.transactions_planBillOption(
            bill.billName,
            context.date(bill.dueDate),
            context.money(bill.expectedAmount),
          )
        : paycheck != null && paycheck.receivedWithoutDeposit
        ? l.transactions_planIncomeOptionReceived(
            paycheck.incomeSourceName,
            context.date(paycheck.payDate),
            context.money(paycheck.plannedAmount),
          )
        : paycheck != null
        ? l.transactions_planIncomeOption(
            paycheck.incomeSourceName,
            context.date(paycheck.payDate),
            context.money(paycheck.plannedAmount),
          )
        : l.transactions_planNone;
    // Collapsed on a choice made for the person, the hint says why; opened, the chosen row's own
    // tag says it, and the hint is the plain one.
    final hint = _open
        ? (widget.outgoing ? l.transactions_planBillHint : l.transactions_planIncomeHint)
        : _prefilled
        ? found.suggestion?.by.reason(l)
        : null;

    return Padding(
      // The gap to the next field belongs to the field, so a hidden one leaves none.
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: true,
            expanded: _open,
            label: '$title, $summary',
            excludeSemantics: true,
            child: InkWell(
              onTap: () => setState(() => _open = !_open),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Row(
                  children: [
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(title, style: text.labelLarge),
                          Text(summary, style: text.bodyMedium?.copyWith(color: c.muted)),
                        ],
                      ),
                    ),
                    Icon(_open ? Icons.expand_less : Icons.expand_more, color: c.muted),
                  ],
                ),
              ),
            ),
          ),
          if (hint != null) Text(hint, style: text.bodySmall?.copyWith(color: c.muted)),
          if (_open)
            PlanCandidateOptions(
              candidates: found,
              choice: _choice,
              onChoice: _choose,
              outgoing: widget.outgoing,
              canRemember: _canRemember,
              payee: widget.payeeName.trim(),
              remember: _remember,
              onRemember: (on) {
                setState(() {
                  _touched = true;
                  _remember = on;
                });
                _report();
              },
              recordDebt: _recordDebt,
              onRecordDebt: (on) {
                setState(() {
                  _touched = true;
                  _recordDebt = on;
                });
                _report();
              },
              noneLabel: l.transactions_planNone,
              accountName: widget.accountName,
            ),
          Text(l.transactions_planLater, style: text.bodySmall?.copyWith(color: c.muted)),
        ],
      ),
    );
  }
}
