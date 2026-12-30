import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/transactions/domain/plan_link.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/features/transactions/presentation/plan_candidate_options.dart';
import 'package:nightjar/shared/debt_box.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// "Is this a bill?" / "Is this a paycheck you expected?" (#112): the card that attaches a
/// transaction already recorded to what it paid.
///
/// It opens on the server's `suggested` candidate and on nothing else: nothing here ranks, guesses
/// or works out an amount. Linking marks the occurrence paid, or the paycheck received, from the
/// transaction as recorded; it writes no second transaction and moves no money (ADR-0045).
///
/// Presentational: the section that owns it loads the candidates and sends the request.
class PlanLinkCard extends StatefulWidget {
  const PlanLinkCard({
    required this.transaction,
    required this.candidates,
    required this.onAttach,
    required this.onUnlink,
    required this.onDismiss,
    this.loading = false,
    this.busy = false,
    this.online = true,
    this.error,
    this.onWiden,
    super.key,
  });

  final Transaction transaction;

  /// Null while loading, or when they could not be read.
  final PlanCandidates? candidates;
  final bool loading;
  final bool busy;
  final bool online;

  /// A sentence already made from the failure, shown above the choices.
  final String? error;
  final void Function(Map<String, Object> body) onAttach;
  final VoidCallback onUnlink;
  final VoidCallback onDismiss;

  /// "Show every paycheck" (0.10.2): the owner re-reads the candidates over the wider window.
  /// Null offers nothing.
  final VoidCallback? onWiden;

  @override
  State<PlanLinkCard> createState() => _PlanLinkCardState();
}

class _PlanLinkCardState extends State<PlanLinkCard> {
  String? _choice;
  bool _remember = false;
  bool _recordDebt = false;

  @override
  void initState() {
    super.initState();
    _choice = widget.candidates?.suggestion?.key;
    _recordDebt = _debtBoxFor(_choice);
  }

  @override
  void didUpdateWidget(PlanLinkCard old) {
    super.didUpdateWidget(old);
    if (!identical(old.candidates, widget.candidates)) {
      _choice = widget.candidates?.suggestion?.key;
      _remember = false;
      _recordDebt = _debtBoxFor(_choice);
    }
  }

  /// The debt box starts as it does everywhere a bill is marked paid (ADR-0086, debt_box.dart):
  /// ticked for a bill that pays a debt, unless a payment is already logged for that date. Before
  /// 0.8.2 it started unticked here, and the AutoFin loan's bank row never reached the loan.
  bool _debtBoxFor(String? key) {
    final bill = widget.candidates?.billFor(key);
    return debtBoxTicked(
      offered: bill != null && bill.debtPrompt,
      loggedThisMonth: bill?.existingPayment,
    );
  }

  Transaction get _t => widget.transaction;
  bool get _outgoing => _t.outgoing;
  bool get _linked => _t.linkedToPlan || widget.candidates?.reason == 'ALREADY_PLANNED';
  bool get _canUnlink => _t.linkedToPlan || (_linked && !_outgoing);

  /// "Remember this for {payee}" is for a bill, and only a transaction with a payee can have a rule.
  bool get _canRemember => _outgoing && _t.payeeName != null;

  String? get _debt {
    final bill = widget.candidates?.billFor(_choice);
    return bill != null && bill.debtPrompt ? bill.debtName : null;
  }

  void _submit() {
    final candidates = widget.candidates;
    if (widget.busy || candidates == null || _choice == null) return;
    final body = candidates.attachBody(
      _choice,
      rememberRule: _canRemember && _remember,
      recordDebt: _debt != null && _recordDebt,
    );
    if (body.isNotEmpty) widget.onAttach(body);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final candidates = widget.candidates;
    final payee = _t.payeeName ?? _t.accountName;
    final figure = context.money(Money(_t.amount.amount.abs(), _t.amount.currency));
    final title = _linked
        ? l.planLink_linkedTitle
        : _outgoing
        ? l.planLink_billTitle
        : l.planLink_incomeTitle;
    // Money in asks one short question, the sheet's own title (0.10.2): no lede, no legend.
    final lede = _outgoing ? l.planLink_billLede(figure, payee, context.date(_t.date)) : null;
    final asking = candidates != null && candidates.hasQuestion;
    // Money in, until the wider list is the one shown (0.10.2).
    final widen = widget.onWiden;
    final canWiden =
        widen != null &&
        !_outgoing &&
        candidates != null &&
        candidates.kind == PlanLinkKind.income &&
        !candidates.wider;
    final showAll = canWiden
        ? Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              style: _tall,
              onPressed: widget.busy ? null : widen,
              child: Text(l.planLink_showAllPaychecks),
            ),
          )
        : null;
    final text = Theme.of(context).textTheme;

    final Widget body;
    if (widget.loading) {
      body = Semantics(liveRegion: true, child: Text(l.common_loading));
    } else if (_linked) {
      final bill = _t.bill;
      final paycheck = _t.income;
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Sentence(
            bill != null
                ? l.planLink_linkedBill(bill.name, context.date(bill.dueDate))
                : paycheck != null
                ? l.planLink_linkedIncome(paycheck.name, context.date(paycheck.payDate))
                : l.planLink_linkedOther,
          ),
          const SizedBox(height: SpaceTokens.s3),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              if (_canUnlink)
                OutlinedButton(
                  style: _tall,
                  onPressed: widget.busy || !widget.online ? null : widget.onUnlink,
                  child: Text(widget.busy ? l.common_saving : l.planLink_unlink),
                ),
              TextButton(
                style: _tall,
                onPressed: widget.busy ? null : widget.onDismiss,
                child: Text(l.common_close),
              ),
            ],
          ),
          if (_canUnlink && !widget.online) const OfflineNote(),
        ],
      );
    } else if (asking) {
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (_outgoing)
            Semantics(header: true, child: Text(l.planLink_billLegend, style: text.labelLarge)),
          PlanCandidateOptions(
            candidates: candidates,
            choice: _choice,
            onChoice: (key) => setState(() {
              _choice = key;
              _recordDebt = _debtBoxFor(key);
            }),
            paid: Money(_t.amount.amount.abs(), _t.amount.currency),
            accountName: _t.accountName,
            outgoing: _outgoing,
            canRemember: _canRemember,
            payee: payee,
            remember: _remember,
            onRemember: (on) => setState(() => _remember = on),
            recordDebt: _recordDebt,
            onRecordDebt: (on) => setState(() => _recordDebt = on),
          ),
          ?showAll,
          const SizedBox(height: SpaceTokens.s2),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              FilledButton(
                style: _tall,
                onPressed: widget.busy || !widget.online || _choice == null ? null : _submit,
                child: Text(
                  widget.busy
                      ? l.common_saving
                      : _outgoing
                      ? l.planLink_linkBill
                      : candidates.replaceFor(_choice) != null
                      ? l.planLink_useBankDeposit
                      : l.planLink_linkIncome,
                ),
              ),
              TextButton(
                style: _tall,
                onPressed: widget.busy ? null : widget.onDismiss,
                child: Text(l.planLink_notNow),
              ),
            ],
          ),
          if (!widget.online) const OfflineNote(),
        ],
      );
    } else {
      // Candidates that could not be read are an error already shown, not "nothing near this date".
      final unread = candidates == null;
      // Money in says what it can do next (0.10.2): the wider list, or where to add the income.
      final none = _outgoing || candidates?.kind != PlanLinkKind.income
          ? l.planLink_none
          : candidates!.wider
          ? l.planLink_noneWider
          : l.planLink_noneIncome;
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!unread) Text(none, style: text.bodyMedium?.copyWith(color: c.ink2)),
          const SizedBox(height: SpaceTokens.s2),
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              if (canWiden)
                FilledButton(
                  style: _tall,
                  onPressed: widget.busy ? null : widen,
                  child: Text(l.planLink_showAllPaychecks),
                ),
              TextButton(style: _tall, onPressed: widget.onDismiss, child: Text(l.common_close)),
            ],
          ),
        ],
      );
    }

    final children = [
      // Not once it is linked: "Pick the bill it paid" would contradict "Counted in your plan".
      if (!_linked && lede != null) ...[Sentence(lede), const SizedBox(height: SpaceTokens.s3)],
      if (widget.error != null) ...[
        NoticeBanner(text: widget.error!, icon: Icons.error_outline),
        const SizedBox(height: SpaceTokens.s3),
      ],
      body,
    ];
    // Money in, not yet linked (0.10.2): the sheet's title asks "Which paycheck is this?", so
    // the list stands under it with no card title repeating the question.
    if (!_outgoing && !_linked) {
      return Padding(
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s4,
          SpaceTokens.s2,
          SpaceTokens.s4,
          SpaceTokens.s2,
        ),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: children),
      );
    }
    return PlanCard(title: title, children: children);
  }

  static final ButtonStyle _tall = ButtonStyle(
    minimumSize: WidgetStateProperty.all(const Size(48, 48)),
  );
}
