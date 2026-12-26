import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart' show Routes;
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart' show BreakdownPlannedExtra;
import 'package:budget_owl/features/debt/domain/planned_extra_view.dart';
import 'package:budget_owl/features/debt/presentation/planned_extra_actions.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart' show periodName;
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/shared/figures.dart' show signOf;
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

enum _Part { bills, envelopes, debtPayments, goals, overPlan, notInPlan }

/// **Committed this month**'s four parts (ADR-0049), each opening the items it adds up. A part at
/// zero with items behind it says why, each linked to where it is changed; a bill is on this
/// screen already. Every figure is the server's.
class CommittedParts extends StatefulWidget {
  const CommittedParts({
    required this.summary,
    this.canWrite = false,
    this.pastMonth = false,
    this.laterMonth = false,
    this.onEditExtra,
    this.onDeleteExtra,
    super.key,
  });

  final PeriodSummary summary;

  /// Members only: a `VIEWER` is offered no Edit or Delete on a planned extra (#124). The server
  /// enforces the role regardless.
  final bool canWrite;

  /// The month on screen has passed: a planned extra there can be deleted, never changed.
  final bool pastMonth;

  /// The month on screen is after this one, so *Let the plan decide* names its rung *in* that month
  /// and not *now* (#134).
  final bool laterMonth;
  final void Function(BreakdownPlannedExtra extra)? onEditExtra;
  final void Function(BreakdownPlannedExtra extra)? onDeleteExtra;

  @override
  State<CommittedParts> createState() => _CommittedPartsState();
}

class _CommittedPartsState extends State<CommittedParts> {
  _Part? _open;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final parts = widget.summary.breakdown!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _part(context, _Part.bills, l.bills_committed_bills, parts.bills),
        _part(context, _Part.envelopes, l.bills_committed_envelopes, parts.envelopes),
        _part(context, _Part.debtPayments, l.bills_committed_debtPayments, parts.debtPayments),
        _part(context, _Part.goals, l.bills_committed_goals, parts.goals),
        // ADR-0064 (#108): each only when it counts something. Absent from an older server.
        if (parts.overPlan case final OverPlanLine over when _positive(over.amount))
          _spentPast(context, over),
        if (parts.notInPlan case final NotInPlanLine outside when _positive(outside.amount))
          _spentOutside(context, outside),
        // #161: a plain line, only when something was moved.
        if (widget.summary.movedToInvestments case final String moved when _positive(moved))
          _box([
            ConstrainedBox(
              key: const ValueKey('committed-moved'),
              constraints: const BoxConstraints(minHeight: 48),
              child: Row(
                children: [
                  const SizedBox(width: 20 + SpaceTokens.s2),
                  Expanded(child: Text(l.bills_summary_movedToInvestments)),
                  Text(context.money(widget.summary.money(moved))),
                ],
              ),
            ),
          ]),
      ],
    );
  }

  static bool _positive(String amount) => (signOf(amount) ?? 0) > 0;

  Widget _header(BuildContext context, _Part key, String label, String amount) {
    final open = _open == key;
    return Semantics(
      button: true,
      expanded: open,
      child: InkWell(
        onTap: () => setState(() => _open = open ? null : key),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Row(
            children: [
              Icon(open ? Icons.expand_less : Icons.expand_more, size: 20),
              const SizedBox(width: SpaceTokens.s2),
              Expanded(child: Text(label)),
              Text(context.money(widget.summary.money(amount))),
            ],
          ),
        ),
      ),
    );
  }

  Widget _box(List<Widget> children) => DecoratedBox(
    decoration: BoxDecoration(
      border: Border(top: BorderSide(color: context.colors.divider)),
    ),
    child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: children),
  );

  Widget _spentPast(BuildContext context, OverPlanLine line) {
    final l = context.l10n;
    final s = widget.summary;
    final muted = TextStyle(color: context.colors.muted);
    return _box([
      _header(context, _Part.overPlan, l.bills_committed_overPlan, line.amount),
      if (_open == _Part.overPlan)
        for (final item in line.items)
          _row(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  item.archived
                      ? '${item.name} (${l.bills_committed_overPlan_archived})'
                      : item.name,
                ),
                Text(
                  l.bills_committed_overPlan_item(
                    context.money(s.money(item.spent)),
                    context.money(s.money(item.allocated)),
                  ),
                  style: muted,
                ),
              ],
            ),
            Text(context.money(s.money(item.amount))),
          ),
    ]);
  }

  Widget _spentOutside(BuildContext context, NotInPlanLine line) {
    final l = context.l10n;
    final s = widget.summary;
    final muted = TextStyle(color: context.colors.muted);
    return _box([
      _header(context, _Part.notInPlan, l.bills_committed_notInPlan, line.amount),
      if (_open == _Part.notInPlan) ...[
        for (final item in line.items)
          _row(
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _TransactionLink(
                  transactionId: item.transactionId,
                  label: item.payeeName ?? l.bills_committed_notInPlan_noPayee,
                ),
                Text(
                  item.accountName == null
                      ? context.date(item.date)
                      : l.bills_phone_notInPlanWhere(context.date(item.date), item.accountName!),
                  style: muted,
                ),
              ],
            ),
            Text(context.money(s.money(item.amount))),
          ),
        if (line.truncated && line.itemCount > line.items.length)
          _row(
            Text(
              l.bills_committed_notInPlan_more((line.itemCount - line.items.length).toString()),
              style: muted,
            ),
            const SizedBox.shrink(),
          ),
        if (_positive(line.goalWithdrawals))
          _row(
            Text(l.bills_committed_notInPlan_goalWithdrawals),
            Text(context.money(s.money(line.goalWithdrawals))),
          ),
      ],
    ]);
  }

  Widget _part(BuildContext context, _Part key, String label, CommittedLine line) {
    final l = context.l10n;
    final s = widget.summary;
    final open = _open == key;
    final zero = sameAmount(line.amount, '0');
    return DecoratedBox(
      decoration: BoxDecoration(
        border: Border(top: BorderSide(color: context.colors.divider)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: true,
            expanded: open,
            child: InkWell(
              onTap: () => setState(() => _open = open ? null : key),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Row(
                  children: [
                    Icon(open ? Icons.expand_less : Icons.expand_more, size: 20),
                    const SizedBox(width: SpaceTokens.s2),
                    Expanded(child: Text(label)),
                    Text(context.money(s.money(line.amount))),
                  ],
                ),
              ),
            ),
          ),
          if (zero && line.notCounted.isNotEmpty && key == _Part.envelopes) ...[
            // "No envelopes for July 2026 — add one", then any repeat that starts later.
            CardNote(l.bills_committed_noEnvelopes(_monthName(context))),
            _row(_envelopesLink(context, l.bills_committed_addEnvelope), const SizedBox.shrink()),
            ..._notCounted(context, key, line.notCounted),
          ] else if (zero && line.notCounted.isNotEmpty) ...[
            CardNote(l.bills_committed_zeroWhy),
            ..._notCounted(context, key, line.notCounted),
          ],
          if (open) ...[
            if (line.items.isEmpty &&
                line.planExtra == null &&
                (line.plannedExtras?.isEmpty ?? true))
              CardNote(l.bills_committed_none),
            for (final item in line.items)
              _row(
                Text(
                  item.billName == null
                      ? item.name
                      : l.bills_committed_paidBy(item.name, item.billName!),
                ),
                Text(context.money(s.money(item.amount))),
              ),
            if (line.planExtra case final String extra)
              _row(Text(l.bills_committed_planExtra), Text(context.money(s.money(extra)))),
            // #68: each planned extra in this month is its own row, counted whether or not it is
            // paid yet. What the plan cannot spend is said, not hidden.
            for (final planned in line.plannedExtras ?? const <BreakdownPlannedExtra>[]) ...[
              _row(
                Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      context.said(
                        committedExtraLabel(
                          planned,
                          month: widget.laterMonth ? _monthName(context) : null,
                        ),
                      ),
                    ),
                    if (committedExtraUncounted(planned))
                      Text(
                        l.bills_committed_plannedExtraNotCounted,
                        style: TextStyle(color: context.colors.muted),
                      ),
                  ],
                ),
                Text(context.money(s.money(planned.counted))),
              ),
              if (widget.canWrite && widget.onDeleteExtra != null)
                Padding(
                  padding: const EdgeInsetsDirectional.only(
                    start: SpaceTokens.s6,
                    top: SpaceTokens.s1,
                  ),
                  child: Align(
                    alignment: AlignmentDirectional.centerStart,
                    child: PlannedExtraControls(
                      month: s.period,
                      canWrite: true,
                      debtName: planned.debtName,
                      past: widget.pastMonth || widget.onEditExtra == null,
                      onEdit: () => widget.onEditExtra?.call(planned),
                      onDelete: () => widget.onDeleteExtra!(planned),
                    ),
                  ),
                ),
            ],
            if (!zero && line.notCounted.isNotEmpty) ...[
              CardNote(l.bills_committed_notCounted),
              ..._notCounted(context, key, line.notCounted),
            ],
            if (key == _Part.envelopes)
              _row(
                _envelopesLink(context, l.bills_committed_envelopesFor(_monthName(context))),
                const SizedBox.shrink(),
              ),
          ],
        ],
      ),
    );
  }

  Iterable<Widget> _notCounted(BuildContext context, _Part key, List<NotCountedItem> items) sync* {
    final l = context.l10n;
    final muted = TextStyle(color: context.colors.muted);
    for (final item in items) {
      final from = item.repeatsFrom;
      if (key == _Part.envelopes && from != null) {
        yield _row(
          _envelopesLink(
            context,
            l.bills_committed_repeatsFrom(item.name, periodName(from, context.localeName)),
            period: from,
          ),
          const SizedBox.shrink(),
        );
        continue;
      }
      final why = switch (item.reason) {
        'NOTHING_THIS_MONTH' => l.bills_committed_reason_NOTHING_THIS_MONTH,
        'OTHER_CURRENCY' => l.bills_committed_reason_OTHER_CURRENCY,
        'ARCHIVED' => l.bills_committed_reason_ARCHIVED,
        'PAID_OFF_BY_PLAN' => l.bills_committed_reason_PAID_OFF_BY_PLAN,
        _ => '',
      };
      final path = switch (key) {
        _Part.bills => null,
        _Part.envelopes => _envelopesPath(widget.summary.period),
        _Part.debtPayments => '/more/debt-plan/${Uri.encodeComponent(item.id)}',
        _Part.goals => '/more/goals/${Uri.encodeComponent(item.id)}',
        _Part.overPlan || _Part.notInPlan => null,
      };
      yield _row(
        path == null
            ? Text(item.name)
            : TextButton(
                style: TextButton.styleFrom(
                  padding: EdgeInsets.zero,
                  alignment: AlignmentDirectional.centerStart,
                ),
                onPressed: () => context.go(path),
                child: Text(item.name),
              ),
        Text(why, style: muted),
      );
    }
  }

  static String _envelopesPath(String period) =>
      '/more/envelopes?period=${Uri.encodeQueryComponent(period)}';

  String _monthName(BuildContext context) => periodName(widget.summary.period, context.localeName);

  /// A link to the Envelopes screen on [period], this summary's month unless named.
  Widget _envelopesLink(BuildContext context, String label, {String? period}) => TextButton(
    style: TextButton.styleFrom(
      padding: EdgeInsets.zero,
      alignment: AlignmentDirectional.centerStart,
    ),
    onPressed: () => context.go(_envelopesPath(period ?? widget.summary.period)),
    child: Text(label),
  );

  Widget _row(Widget start, Widget end) => Padding(
    padding: const EdgeInsetsDirectional.only(start: SpaceTokens.s6, top: SpaceTokens.s1),
    child: Row(
      children: [
        Expanded(child: start),
        const SizedBox(width: SpaceTokens.s2),
        // Not flexible: a flexible end would split the free space with the start and sit mid-row.
        end,
      ],
    ),
  );
}

/// A transaction the plan does not own, opening in the ledger where it can be read and filed.
class _TransactionLink extends ConsumerWidget {
  const _TransactionLink({required this.transactionId, required this.label});

  final String transactionId;
  final String label;

  @override
  Widget build(BuildContext context, WidgetRef ref) => Semantics(
    hint: context.l10n.bills_phone_notInPlanOpen,
    child: TextButton(
      style: TextButton.styleFrom(
        padding: EdgeInsets.zero,
        alignment: AlignmentDirectional.centerStart,
        minimumSize: const Size(0, 48),
      ),
      onPressed: () {
        ref.read(ledgerFocusProvider.notifier).transaction = transactionId;
        context.go(Routes.transactions);
      },
      child: Text(label, textAlign: TextAlign.start),
    ),
  );
}
