import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:material_ui/material_ui.dart';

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
    _choice = widget.candidates?.suggestedKey;
  }

  @override
  void didUpdateWidget(PlanLinkCard old) {
    super.didUpdateWidget(old);
    if (!identical(old.candidates, widget.candidates)) {
      _choice = widget.candidates?.suggestedKey;
      _remember = false;
      _recordDebt = false;
    }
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
    final lede = _outgoing
        ? l.planLink_billLede(figure, payee, context.date(_t.date))
        : l.planLink_incomeLede(figure, payee, context.date(_t.date));
    final asking = candidates != null && candidates.hasQuestion;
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
      final debt = _debt;
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            header: true,
            child: Text(
              _outgoing ? l.planLink_billLegend : l.planLink_incomeLegend,
              style: text.labelLarge,
            ),
          ),
          RadioGroup<String>(
            groupValue: _choice,
            onChanged: (key) => setState(() {
              _choice = key;
              _recordDebt = false;
            }),
            child: Column(
              children: [
                for (final bill in candidates.bills)
                  RadioListTile<String>(
                    value: bill.key,
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(
                      '${bill.billName} · ${l.planLink_dueOn(context.date(bill.dueDate), context.money(bill.expectedAmount))}',
                    ),
                    subtitle: _tags(
                      suggested: bill.suggested ? bill.suggestedBy : null,
                      overdue: bill.overdue,
                      differs: !bill.amountMatches,
                    ),
                  ),
                for (final paycheck in candidates.income)
                  RadioListTile<String>(
                    value: paycheck.key,
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(
                      '${paycheck.incomeSourceName} · ${l.planLink_expectedOn(context.date(paycheck.payDate), context.money(paycheck.plannedAmount))}',
                    ),
                    subtitle: _tags(
                      suggested: paycheck.suggested ? paycheck.suggestedBy : null,
                      overdue: false,
                      differs: !paycheck.amountMatches,
                    ),
                  ),
              ],
            ),
          ),
          if (candidates.truncated) CardNote(l.planLink_truncated),
          if (_canRemember)
            CheckboxListTile(
              value: _remember,
              contentPadding: EdgeInsetsDirectional.zero,
              controlAffinity: ListTileControlAffinity.leading,
              title: Text(l.planLink_remember(payee)),
              subtitle: Text(l.planLink_rememberHint(payee)),
              onChanged: (on) => setState(() => _remember = on ?? false),
            ),
          if (debt != null)
            CheckboxListTile(
              value: _recordDebt,
              contentPadding: EdgeInsetsDirectional.zero,
              controlAffinity: ListTileControlAffinity.leading,
              title: Text(l.planLink_recordDebt(debt)),
              onChanged: (on) => setState(() => _recordDebt = on ?? false),
            ),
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
      body = Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!unread) Text(l.planLink_none, style: text.bodyMedium?.copyWith(color: c.muted)),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              style: _tall,
              onPressed: widget.onDismiss,
              child: Text(l.common_close),
            ),
          ),
        ],
      );
    }

    return PlanCard(
      title: title,
      children: [
        // Not once it is linked: "Pick the bill it paid" would contradict "Counted in your plan".
        if (!_linked) Sentence(lede),
        if (widget.error != null) ...[
          const SizedBox(height: SpaceTokens.s3),
          NoticeBanner(text: widget.error!, icon: Icons.error_outline),
        ],
        if (!_linked || widget.error != null) const SizedBox(height: SpaceTokens.s3),
        body,
      ],
    );
  }

  static final ButtonStyle _tall = ButtonStyle(
    minimumSize: WidgetStateProperty.all(const Size(48, 48)),
  );

  Widget? _tags({required bool overdue, required bool differs, SuggestedBy? suggested}) {
    final l = context.l10n;
    if (suggested == null && !overdue && !differs) return null;
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
      child: Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s1,
        children: [
          if (suggested != null)
            Tag(
              suggested == SuggestedBy.ruleMatch
                  ? l.planLink_suggestedRule
                  : l.planLink_suggestedAmount,
              strong: true,
            ),
          if (overdue) Tag(l.planLink_overdue),
          if (differs) Tag(l.planLink_amountDiffers),
        ],
      ),
    );
  }
}
