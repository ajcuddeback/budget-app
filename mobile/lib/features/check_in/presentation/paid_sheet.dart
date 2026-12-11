import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/last_account.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// How an overdue bill was paid, as the check-in's *Mark paid* needs it (#115): an account to
/// record the payment from, or a transaction already recorded. Exactly one is set.
final class PaidPick {
  const PaidPick.account(String this.accountId) : transactionId = null;

  const PaidPick.transaction(String this.transactionId) : accountId = null;

  final String? accountId;
  final String? transactionId;
}

/// *Mark paid* in the weekly check-in asks how, like Mark paid on Budget: **Paid from** an account
/// (Finish records the payment) or **Use a transaction already recorded** (Finish links it).
/// Nothing is written until Finish, so choosing here only fills in the answer.
///
/// With no spending account it says to add one; a transaction already recorded can still be used.
Future<PaidPick?> showPaidSheet(BuildContext context, {required Item item}) =>
    showModalBottomSheet<PaidPick>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => PaidSheet(item: item),
    );

class PaidSheet extends ConsumerStatefulWidget {
  const PaidSheet({required this.item, super.key});

  final Item item;

  @override
  ConsumerState<PaidSheet> createState() => _PaidSheetState();
}

class _PaidSheetState extends ConsumerState<PaidSheet> {
  final _form = GlobalKey<FormState>();
  String? _paidFrom;
  bool _listing = false;
  bool _loading = false;
  BillTransactionCandidates? _found;
  AppError? _error;

  String get _currency => widget.item.amount?.currency ?? '';

  String _paidFromNow(List<Account> payable) {
    final chosen = _paidFrom;
    if (chosen != null) return chosen;
    final lastUsed = ref.read(lastAccountProvider.notifier).pick(AccountAction.billPayment, [
      for (final account in payable) account.id,
    ]);
    return payable.any((account) => account.id == lastUsed) ? lastUsed : '';
  }

  Future<void> _list() async {
    final billId = widget.item.billId;
    final dueDate = widget.item.dueDate;
    if (billId == null || dueDate == null) return;
    setState(() {
      _listing = true;
      _loading = true;
      _error = null;
    });
    try {
      final found = await ref.read(planLinkApiProvider).billTransactions(billId, dueDate.iso);
      if (mounted) setState(() => _found = found);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  void _addAccount() {
    final router = GoRouter.of(context);
    Navigator.of(context).pop();
    router.go('/accounts');
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    ref.watch(lastAccountProvider);
    final payable = payableAccounts(
      ref.watch(accountsProvider).data ?? const <Account>[],
      _currency,
    );
    final pickerOffered = ref.watch(planLinkSupportProvider).billPicker;
    final canList = widget.item.billId != null && widget.item.dueDate != null && pickerOffered;
    final found = _found;
    final button = ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48)));
    return SafeArea(
      child: SingleChildScrollView(
        padding: EdgeInsetsDirectional.only(
          start: SpaceTokens.s4,
          end: SpaceTokens.s4,
          top: SpaceTokens.s4,
          bottom: SpaceTokens.s4 + MediaQuery.viewInsetsOf(context).bottom,
        ),
        child: Form(
          key: _form,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Semantics(
                header: true,
                child: Text(
                  l.bills_phone_markPaidTitle(widget.item.billName ?? ''),
                  style: text.titleLarge,
                ),
              ),
              const SizedBox(height: SpaceTokens.s3),
              if (_error != null) ...[
                NoticeBanner(text: context.errorMessage(_error!)),
                const SizedBox(height: SpaceTokens.s3),
              ],
              if (!_listing) ...[
                if (payable.isEmpty)
                  Sentence(l.bills_phone_noSpendingAccount)
                else ...[
                  AccountChoiceField(
                    label: l.bills_paidFrom,
                    hint: l.checkIn_phone_paidFromHint,
                    accounts: payable,
                    value: _paidFromNow(payable),
                    allowNone: false,
                    validator: (value) =>
                        value == null || value.isEmpty ? l.validation_required : null,
                    onChanged: (chosen) => setState(() => _paidFrom = chosen),
                  ),
                  const SizedBox(height: SpaceTokens.s3),
                  FilledButton(
                    style: button,
                    onPressed: () {
                      if (!(_form.currentState?.validate() ?? false)) return;
                      Navigator.of(context).pop(PaidPick.account(_paidFromNow(payable)));
                    },
                    child: Text(l.checkIn_overdue_markPaid),
                  ),
                ],
                if (payable.isEmpty) ...[
                  const SizedBox(height: SpaceTokens.s3),
                  FilledButton(style: button, onPressed: _addAccount, child: Text(l.accounts_add)),
                ],
                if (canList) ...[
                  const SizedBox(height: SpaceTokens.s3),
                  OutlinedButton(
                    style: button,
                    onPressed: _list,
                    child: Text(l.bills_useTransaction),
                  ),
                ],
              ] else ...[
                Sentence(l.bills_useTransactionLede(widget.item.billName ?? '')),
                const SizedBox(height: SpaceTokens.s3),
                if (_loading)
                  Semantics(liveRegion: true, child: Text(l.common_loading))
                else if (found != null && found.transactions.isEmpty)
                  Text(l.bills_useTransactionNone, style: text.bodyMedium?.copyWith(color: c.muted))
                else if (found != null)
                  for (final pick in found.transactions) ...[
                    _TransactionRow(
                      pick: pick,
                      billName: widget.item.billName ?? '',
                      onUse: () => Navigator.of(context).pop(PaidPick.transaction(pick.id)),
                    ),
                    const SizedBox(height: SpaceTokens.s2),
                  ],
                if (found != null && found.truncated) CardNote(l.planLink_truncated),
                TextButton(
                  style: button,
                  onPressed: () => Navigator.of(context).pop(),
                  child: Text(l.common_cancel),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _TransactionRow extends StatelessWidget {
  const _TransactionRow({required this.pick, required this.billName, required this.onUse});

  final TransactionCandidate pick;
  final String billName;
  final VoidCallback onUse;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final date = context.date(pick.date);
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
              Text(pick.title, style: text.titleSmall),
              AmountText(pick.amount),
            ],
          ),
          Text('$date · ${pick.accountName}', style: text.bodySmall?.copyWith(color: c.muted)),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Semantics(
              button: true,
              label: l.bills_useTransactionUseFor(pick.title, date, billName),
              excludeSemantics: true,
              child: OutlinedButton(
                style: ButtonStyle(minimumSize: WidgetStateProperty.all(const Size(48, 48))),
                onPressed: onUse,
                child: Text(l.bills_useTransactionUse),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
