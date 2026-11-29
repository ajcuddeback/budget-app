import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/account_choice.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/requests.dart';
import 'package:budget_owl/features/bills/presentation/schedule_fields.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Set a bill up, or change your mind about one (bills-and-income.md, UI).
///
/// - **Amounts are text with a decimal keyboard**, sent as typed — never a number field (ADR-0006).
/// - **Changing the schedule's kind clears the parameters that stopped applying.**
/// - **A tolerance appears only when the amount varies**, and the two are sent together.
/// - **An edit sends only what changed**; an untouched sheet sends nothing.
class BillSheet extends ConsumerStatefulWidget {
  const BillSheet({
    required this.categories,
    required this.currency,
    this.accounts = const [],
    this.bill,
    super.key,
  });

  final Bill? bill;
  final List<Category> categories;

  /// Every account; "Paid from" offers the open ones in [currency].
  final List<Account> accounts;
  final String currency;

  @override
  ConsumerState<BillSheet> createState() => _BillSheetState();
}

class _BillSheetState extends ConsumerState<BillSheet> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _name = TextEditingController(text: widget.bill?.name ?? '');
  late final TextEditingController _amount = TextEditingController(
    text: widget.bill == null ? '' : trimAmount(widget.bill!.expectedAmount),
  );
  late final TextEditingController _tolerance = TextEditingController(
    text: widget.bill?.tolerance == null ? '' : trimAmount(widget.bill!.tolerance!),
  );
  late ScheduleForm _schedule = widget.bill == null
      ? const ScheduleForm()
      : ScheduleForm.of(widget.bill!.schedule);
  late String? _categoryId = widget.bill?.categoryId;
  late bool _varies = widget.bill?.amountVaries ?? false;
  late CalendarDate? _startDate = widget.bill?.startDate;
  late String? _paidFrom = widget.bill?.paidFromAccountId;
  late final TextEditingController _payUrl = TextEditingController(text: widget.bill?.payUrl ?? '');

  /// "This bill pays off a debt": null for no, else whether it creates one (true) or links one.
  bool? _debtCreates;
  String? _debtId;
  DebtType? _debtType;
  final TextEditingController _debtName = TextEditingController();
  final TextEditingController _debtBalance = TextEditingController();
  final TextEditingController _debtApr = TextEditingController();
  late CalendarDate _debtBalanceDate = CalendarDate.of(DateTime.now());
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _name.dispose();
    _amount.dispose();
    _tolerance.dispose();
    _payUrl.dispose();
    _debtName.dispose();
    _debtBalance.dispose();
    _debtApr.dispose();
    super.dispose();
  }

  BillDebtForm? get _debt => switch (_debtCreates) {
    null => null,
    true => BillDebtForm.create(
      name: _debtName.text,
      type: _debtType!.wire,
      balance: _debtBalance.text,
      balanceDate: _debtBalanceDate,
      apr: _debtApr.text,
    ),
    false => BillDebtForm.link(_debtId!),
  };

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = BillForm(
      name: _name.text,
      expectedAmount: _amount.text,
      schedule: _schedule,
      categoryId: _categoryId,
      amountVaries: _varies,
      tolerance: _varies ? _tolerance.text : '',
      startDate: _startDate,
      paidFromAccountId: _paidFrom,
      debt: _debt,
      payUrl: _payUrl.text,
    );
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final writer = ref.read(billsWriterProvider);
      final bill = widget.bill;
      if (bill == null) {
        await writer.createBill(form);
        if (mounted) Navigator.of(context).pop(l.bills_created);
      } else {
        final sent = await writer.updateBill(bill, form);
        if (mounted) Navigator.of(context).pop(sent ? l.bills_updated : null);
      }
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// "This bill pays off a debt": create it from the bill, or link one no bill pays yet. A bill
  /// already paying a debt names it instead; the link is changed on the debt.
  List<Widget> _debtFields(BuildContext context) {
    final l = context.l10n;
    final linked = widget.bill?.debtName;
    if (linked != null) return [Text(l.bills_debt_linked(linked)), fieldGap];
    final creates = _debtCreates;
    // Read only once linking is chosen: the debts are this choice's alone.
    final linkable = creates != false
        ? const <Debt>[]
        : [
            for (final debt in ref.watch(debtsProvider).data?.debts ?? const <Debt>[])
              if (debt.billId == null && !debt.archived && !debt.balanceFromAccount) debt,
          ];
    String? required(String? value) => (value ?? '').trim().isEmpty ? l.validation_required : null;
    return [
      CheckboxListTile(
        value: creates != null,
        contentPadding: EdgeInsetsDirectional.zero,
        controlAffinity: ListTileControlAffinity.leading,
        title: Text(l.bills_debt_paysOff),
        onChanged: (on) => setState(() {
          _debtCreates = (on ?? false) ? true : null;
          // Prefilled from the bill: the name, editable. The minimum is the bill's amount.
          if (_debtCreates == true && _debtName.text.isEmpty) _debtName.text = _name.text;
        }),
      ),
      if (creates != null) ...[
        SegmentedButton<bool>(
          segments: [
            ButtonSegment(value: true, label: Text(l.bills_debt_create)),
            ButtonSegment(value: false, label: Text(l.bills_debt_link)),
          ],
          selected: {creates},
          onSelectionChanged: (chosen) => setState(() => _debtCreates = chosen.first),
        ),
        fieldGap,
      ],
      if (creates == true) ...[
        Text(l.bills_debt_createHint, style: Theme.of(context).textTheme.bodySmall),
        fieldGap,
        TextFormField(
          controller: _debtName,
          maxLength: 60,
          decoration: InputDecoration(labelText: l.debt_field_name),
        ),
        fieldGap,
        DropdownButtonFormField<DebtType>(
          initialValue: _debtType,
          isExpanded: true,
          hint: Text(l.bills_choose),
          decoration: InputDecoration(labelText: l.debt_field_type),
          items: [
            for (final type in DebtType.values)
              DropdownMenuItem(value: type, child: Text(context.message(type.messageKey))),
          ],
          onChanged: (type) => setState(() => _debtType = type),
          validator: (type) => type == null ? l.validation_required : null,
        ),
        fieldGap,
        TextFormField(
          controller: _debtBalance,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l.debt_field_balance),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await showDatePicker(
              context: context,
              initialDate: _debtBalanceDate.forPicker,
              firstDate: DateTime(1970),
              lastDate: DateTime.now(),
            );
            if (picked != null) setState(() => _debtBalanceDate = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.debt_field_balanceDate,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_debtBalanceDate)),
          ),
        ),
        fieldGap,
        TextFormField(
          controller: _debtApr,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(labelText: l.debt_field_apr),
          validator: required,
        ),
        fieldGap,
      ],
      if (creates == false) ...[
        DropdownButtonFormField<String>(
          initialValue: _debtId,
          isExpanded: true,
          hint: Text(l.bills_choose),
          decoration: InputDecoration(
            labelText: l.bills_debt_which,
            helperText: linkable.isEmpty ? l.bills_debt_noneToLink : null,
            helperMaxLines: 3,
          ),
          items: [
            for (final debt in linkable) DropdownMenuItem(value: debt.id, child: Text(debt.name)),
          ],
          onChanged: (id) => setState(() => _debtId = id),
          validator: (id) => id == null ? l.validation_required : null,
        ),
        fieldGap,
      ],
    ];
  }

  Widget _paidFromField(BuildContext context) {
    final l = context.l10n;
    final payable = payableAccounts(widget.accounts, widget.currency);
    final bill = widget.bill;
    // The bill's own account when it is archived: still named, so keeping it changes nothing.
    final archived = bill != null && bill.paidFromAccountArchived ? bill : null;
    return DropdownButtonFormField<String?>(
      initialValue: _paidFrom,
      isExpanded: true,
      decoration: InputDecoration(
        labelText: l.bills_paidFrom,
        helperText: l.bills_billPaidFromHint,
        helperMaxLines: 3,
      ),
      items: [
        DropdownMenuItem<String?>(child: Text(l.bills_paidFromNone)),
        for (final account in payable)
          DropdownMenuItem<String?>(value: account.id, child: Text(account.name)),
        if (archived != null)
          DropdownMenuItem<String?>(
            value: archived.paidFromAccountId,
            child: Text(l.bills_paidFromArchived(archived.paidFromAccountName ?? '')),
          ),
      ],
      onChanged: (id) => setState(() => _paidFrom = id),
    );
  }

  Widget _startField(BuildContext context) {
    final l = context.l10n;
    final start = _startDate;
    return InkWell(
      onTap: () async {
        final picked = await showDatePicker(
          context: context,
          initialDate: (start ?? CalendarDate.of(DateTime.now())).forPicker,
          firstDate: DateTime(1970),
          lastDate: DateTime(2100),
        );
        if (picked != null) setState(() => _startDate = CalendarDate.of(picked));
      },
      child: InputDecorator(
        decoration: InputDecoration(
          labelText: l.bills_startsOn,
          helperText: l.bills_startsOnHint,
          helperMaxLines: 3,
          suffixIcon: start == null
              ? const Icon(Icons.calendar_today_outlined)
              : IconButton(
                  tooltip: MaterialLocalizations.of(context).deleteButtonTooltip,
                  icon: const Icon(Icons.clear),
                  onPressed: () => setState(() => _startDate = null),
                ),
        ),
        child: Text(start == null ? '' : context.date(start)),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final choosable = pickableCategories(widget.categories);
    final categoryId = _categoryId;
    return SheetFrame(
      title: widget.bill == null ? l.bills_addTitle : l.bills_editTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _name,
          maxLength: 80,
          decoration: InputDecoration(labelText: l.bills_name, helperText: l.bills_nameHint),
          validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
        ),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.bills_expectedAmount,
            helperText: l.bills_expectedAmountHint(widget.currency),
          ),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        ScheduleFields(
          heading: l.bills_schedule,
          value: _schedule,
          firstPayment: true,
          onChanged: (next) => setState(() => _schedule = next),
        ),
        // A fortnightly bill starts on its first payment, so it has no separate "Starts on".
        if (_schedule.kind != ScheduleKind.fortnightly) ...[fieldGap, _startField(context)],
        fieldGap,
        _paidFromField(context),
        fieldGap,
        PayUrlField(controller: _payUrl),
        fieldGap,
        ..._debtFields(context),
        DropdownButtonFormField<String?>(
          initialValue: categoryId,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.bills_category),
          items: [
            // First, and named: a bill with no category is ordinary, not a missing choice.
            DropdownMenuItem<String?>(child: Text(l.bills_noCategory)),
            for (final c in choosable)
              DropdownMenuItem<String?>(
                value: c.id,
                child: Text(
                  c.parentName == null
                      ? c.name
                      : l.transactions_categoryTrail(c.parentName!, c.name),
                ),
              ),
            if (categoryId != null && choosable.every((c) => c.id != categoryId))
              DropdownMenuItem<String?>(
                value: categoryId,
                child: Text(widget.bill?.categoryName ?? ''),
              ),
          ],
          onChanged: (id) => setState(() => _categoryId = id),
        ),
        fieldGap,
        CheckboxListTile(
          value: _varies,
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(l.bills_amountVaries),
          subtitle: Text(l.bills_amountVariesHint),
          onChanged: (on) => setState(() {
            _varies = on ?? false;
            if (!_varies) _tolerance.clear();
          }),
        ),
        if (_varies) ...[
          fieldGap,
          TextFormField(
            controller: _tolerance,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.bills_tolerance,
              helperText: l.bills_toleranceHint(widget.currency),
              helperMaxLines: 4,
            ),
            validator: (value) => amountProblem(context, value),
          ),
        ],
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
