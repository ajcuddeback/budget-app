import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// "Use a deposit already recorded" (#115): receive a paycheck from money in that is already in
/// the ledger, rather than recording a second deposit beside it. The server lists them
/// (`deposit-candidates`); a server a release behind has the ledger read instead.
///
/// Picking a row only names it: the server marks the paycheck received from that deposit as it
/// stands, so no amount is typed or worked out here, and nothing is written but the link. Pops with
/// the notice to show.
class UseDepositSheet extends ConsumerStatefulWidget {
  const UseDepositSheet({
    required this.name,
    required this.currency,
    required this.incomeSourceId,
    required this.payDate,
    this.accountId,
    super.key,
  });

  final String name;
  final String currency;
  final String incomeSourceId;
  final CalendarDate payDate;

  /// The source's own account, to narrow the list to it as the server allows.
  final String? accountId;

  @override
  ConsumerState<UseDepositSheet> createState() => _UseDepositSheetState();
}

class _UseDepositSheetState extends ConsumerState<UseDepositSheet> {
  List<TransactionCandidate>? _found;
  bool _loading = true;
  bool _busy = false;
  AppError? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    try {
      final found = await ref
          .read(planLinkApiProvider)
          .deposits(
            widget.incomeSourceId,
            widget.payDate,
            currency: widget.currency,
            accountId: widget.accountId,
          );
      if (mounted) setState(() => _found = found);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _use(TransactionCandidate pick) async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(billsWriterProvider)
          .linkDeposit(widget.incomeSourceId, widget.payDate, pick.id);
      if (mounted) Navigator.of(context).pop(l.bills_income_receivedDone);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Closes this sheet and the paycheck's under it, then opens Transactions to record the deposit.
  void _openTransactions() {
    final router = GoRouter.of(context);
    // Opened from the paycheck's sheet, which is pushed on the same navigator beneath this one.
    final navigator = Navigator.of(context, rootNavigator: true)..pop();
    if (navigator.canPop()) navigator.pop();
    router.go('/transactions');
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final found = _found;
    return SheetFrame(
      title: l.bills_income_useDeposit,
      busy: _busy,
      error: _error,
      children: [
        Sentence(l.bills_phone_useDepositLede(widget.name)),
        fieldGap,
        if (_loading)
          Semantics(liveRegion: true, child: Text(l.common_loading))
        else if (found != null && found.isEmpty) ...[
          Text(l.bills_phone_useDepositNone, style: text.bodyMedium?.copyWith(color: c.muted)),
          fieldGap,
          Sentence(l.bills_income_recordDepositFirst),
          fieldGap,
          OutlinedButton(
            style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
            onPressed: _busy ? null : _openTransactions,
            child: Text(l.bills_income_openTransactions),
          ),
        ] else if (found != null)
          for (final pick in found) ...[
            _DepositRow(
              pick: pick,
              name: widget.name,
              enabled: !_busy && online,
              onUse: () => _use(pick),
            ),
            const SizedBox(height: SpaceTokens.s2),
          ],
        const OfflineNote(),
      ],
    );
  }
}

class _DepositRow extends StatelessWidget {
  const _DepositRow({
    required this.pick,
    required this.name,
    required this.enabled,
    required this.onUse,
  });

  final TransactionCandidate pick;
  final String name;
  final bool enabled;
  final VoidCallback onUse;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final date = context.date(pick.date);
    final title = pick.title;
    return Container(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s3),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        border: Border.all(color: c.divider),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Text(title, style: text.titleSmall),
              AmountText(pick.amount),
            ],
          ),
          Text('$date · ${pick.accountName}', style: text.bodySmall?.copyWith(color: c.muted)),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Semantics(
              button: true,
              label: l.bills_useTransactionUseFor(title, date, name),
              excludeSemantics: true,
              enabled: enabled,
              child: OutlinedButton(
                style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
                onPressed: enabled ? onUse : null,
                child: Text(l.bills_useTransactionUse),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
