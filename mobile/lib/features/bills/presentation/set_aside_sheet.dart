import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/account_choice.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/presentation/sheet_write.dart';
import 'package:nightjar/features/transactions/data/transactions_repository.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// **Set aside** for a bill saving up (#212, ADR-0093): the amount (this month's remainder, which
/// may be changed), from which account (never a card), and the date (this month). Or **Already
/// moved it? Link it**, which lists only money that came into the savings account and nothing else
/// has taken, so no purchase can be linked (D9). The server records or links it, and checks again.
class SetAsideSheet extends ConsumerStatefulWidget {
  const SetAsideSheet({required this.bill, required this.saveUp, super.key});

  final Bill bill;
  final SaveUp saveUp;

  @override
  ConsumerState<SetAsideSheet> createState() => _SetAsideSheetState();
}

class _SetAsideSheetState extends ConsumerState<SetAsideSheet> with SheetWrite {
  final _form = GlobalKey<FormState>();
  late final CalendarDate _today = CalendarDate.of(ref.read(clockProvider)());
  late CalendarDate _date = _today;
  late final TextEditingController _amount = TextEditingController(
    text: trimAmount(widget.saveUp.toSetAside),
  );

  /// The account From shows, and exactly the one sent. Chosen once, when the list first has an
  /// account in it, and after that only by the person: a list read again while the sheet is open
  /// never changes it, so money never moves from an account they did not see (review of #212, L3).
  String? _from;
  bool _fromSeeded = false;
  bool _linking = false;
  String? _picked;

  @override
  void dispose() {
    _amount.dispose();
    super.dispose();
  }

  /// Open accounts in the bill's currency, never a card: the savings account itself last.
  List<Account> get _fromAccounts => [
    for (final account in payableAccounts(
      ref.watch(accountsProvider).data ?? const <Account>[],
      widget.bill.currency,
    ))
      if (account.type != 'CREDIT_CARD') account,
  ];

  /// The account to open on: the bill's own, else the first that is not the savings account.
  String? _firstFrom(List<Account> accounts) {
    final others = accounts.where((a) => a.id != widget.saveUp.accountId).toList();
    final own = widget.bill.paidFromAccountId;
    if (others.any((a) => a.id == own)) return own;
    return others.firstOrNull?.id ??
        accounts.where((a) => a.id == widget.saveUp.accountId).firstOrNull?.id;
  }

  /// What From shows: [_from] while the list still has it; else nothing, so it is asked again
  /// (an account archived meanwhile) rather than sent unseen.
  String? _shown(List<Account> accounts) => accounts.any((a) => a.id == _from) ? _from : null;

  /// The first of this month: a set-aside is dated in it (M4).
  CalendarDate get _firstOfMonth => _today.addDays(1 - _today.day);

  /// What Link it reads: the savings account's rows this month and the 7 days before it.
  LedgerQuery get _linkQuery =>
      LedgerQuery(accountId: widget.saveUp.accountId, from: _firstOfMonth.addDays(-7), to: _today);

  Future<void> _save(List<Account> accounts) async {
    final l = context.l10n;
    if (_linking) {
      final picked = _picked;
      if (picked == null) return;
      await write(() async {
        await ref
            .read(billsWriterProvider)
            .setAside(widget.bill.id, setAsideLinkBody(_today, picked));
        return l.bills_setAside_done;
      });
      return;
    }
    if (!(_form.currentState?.validate() ?? false)) return;
    final from = _shown(accounts);
    if (from == null) return;
    await write(() async {
      await ref
          .read(billsWriterProvider)
          .setAside(
            widget.bill.id,
            setAsideBody(_today, date: _date, amount: _amount.text, fromAccountId: from),
          );
      return l.bills_setAside_done;
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final accounts = _fromAccounts;
    if (!_fromSeeded && accounts.isNotEmpty) {
      _fromSeeded = true;
      _from = _firstFrom(accounts);
    }
    return SheetFrame(
      title: l.bills_setAside_title(widget.bill.name),
      busy: busy,
      formKey: _form,
      error: failure,
      children: [
        if (!_linking) ...[
          TextFormField(
            controller: _amount,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(labelText: l.bills_setAside_amount),
            validator: (value) => aboveZeroProblem(context, value),
          ),
          fieldGap,
          DropdownButtonFormField<String>(
            initialValue: _shown(accounts),
            isExpanded: true,
            decoration: InputDecoration(labelText: l.bills_setAside_from),
            items: [
              for (final account in accounts)
                DropdownMenuItem(value: account.id, child: Text(account.name)),
            ],
            onChanged: (id) => setState(() => _from = id),
            validator: (id) => id == null ? l.validation_required : null,
          ),
          fieldGap,
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: busy
                  ? null
                  : () async {
                      final picked = await showDatePicker(
                        context: context,
                        initialDate: _date.forPicker,
                        firstDate: _firstOfMonth.forPicker,
                        lastDate: _today.forPicker,
                      );
                      if (picked != null) setState(() => _date = CalendarDate.of(picked));
                    },
              child: Text('${l.bills_setAside_date} · ${context.date(_date)}'),
            ),
          ),
          fieldGap,
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: busy ? null : () => setState(() => _linking = true),
              child: Text(l.bills_setAside_linkIt),
            ),
          ),
        ] else ...[
          Text(l.bills_setAside_which, style: Theme.of(context).textTheme.titleSmall),
          ..._linkRows(context),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: busy
                  ? null
                  : () => setState(() {
                      _linking = false;
                      _picked = null;
                    }),
              child: Text(l.bills_setAside_recordIt),
            ),
          ),
        ],
        fieldGap,
        FilledButton(
          onPressed: busy || !online || (_linking && _picked == null)
              ? null
              : () => _save(accounts),
          child: Text(
            busy
                ? l.common_saving
                : _linking
                ? l.bills_setAside_link
                : l.bills_saveUp_setAside,
          ),
        ),
        const OfflineNote(),
      ],
    );
  }

  List<Widget> _linkRows(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(ledgerProvider(_linkQuery));
    final rows = snapshot.data?.content;
    if (rows == null) {
      return [if (snapshot.loading) const LinearProgressIndicator() else fieldGap];
    }
    final offered = [
      for (final row in rows)
        if (linkableIntoSavings(row)) row,
    ];
    if (offered.isEmpty) return [CardNote(l.bills_setAside_noRows(widget.saveUp.accountName))];
    return [
      RadioGroup<String>(
        groupValue: _picked,
        onChanged: (id) => setState(() => _picked = id),
        child: Column(
          children: [
            for (final row in offered)
              RadioListTile<String>(
                value: row.id,
                contentPadding: EdgeInsetsDirectional.zero,
                title: Text(row.payeeName ?? row.accountName),
                subtitle: Text('${context.money(row.amount)} · ${context.date(row.date)}'),
              ),
          ],
        ),
      ),
    ];
  }
}

/// Whether *Link it* may offer a row (#212, D9): money in, and taken by nothing else. A transfer's
/// arriving leg qualifies; spending never does, so a purchase cannot hide in a bill's savings.
bool linkableIntoSavings(Transaction row) =>
    row.amount.amount.sign > 0 &&
    row.goalName == null &&
    row.savedForName == null &&
    row.bill == null &&
    row.income == null &&
    row.envelope == null &&
    row.debtPayment == null &&
    row.investment == null &&
    !row.balanceCorrection;
