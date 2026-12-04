import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Mark a paycheck received with what really arrived (ADR-0044). The amount opens on the plan —
/// the number to confirm or correct — and what is entered replaces the plan for this paycheck.
class ReceivePaycheckSheet extends ConsumerStatefulWidget {
  const ReceivePaycheckSheet({
    required this.name,
    required this.currency,
    required this.paycheck,
    this.accountName,
    super.key,
  });

  /// The income source's name and currency, for the title and the hint.
  final String name;
  final String currency;
  final Paycheck paycheck;

  /// The source's account, where the deposit would be recorded (#87); null when it has none or it
  /// could not be read, and then no choice is offered and `recordDeposit` is left out.
  final String? accountName;

  @override
  ConsumerState<ReceivePaycheckSheet> createState() => _ReceivePaycheckSheetState();
}

class _ReceivePaycheckSheetState extends ConsumerState<ReceivePaycheckSheet> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _amount = TextEditingController(
    text: trimAmount(widget.paycheck.receivedAmount ?? widget.paycheck.plannedAmount),
  );
  // A new receipt opens ticked; a received one reflects what it recorded.
  late bool _recordDeposit = !widget.paycheck.received || widget.paycheck.recordedTransaction;
  AppError? _error;
  bool _busy = false;

  /// A deposit that is only linked is not this sheet's to move: the server would refuse it.
  bool get _offersDeposit => widget.accountName != null && !widget.paycheck.linkedElsewhere;

  @override
  void dispose() {
    _amount.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(billsWriterProvider)
          .receive(
            widget.paycheck.incomeSourceId,
            widget.paycheck.payDate,
            _amount.text,
            recordDeposit: _offersDeposit ? _recordDeposit : null,
          );
      if (mounted) Navigator.of(context).pop(l.bills_income_receivedDone);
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
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.bills_income_receiveTitle(widget.name, context.date(widget.paycheck.payDate)),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.bills_income_receivedAmount,
            helperText: l.bills_income_receivedAmountHint(widget.currency),
            helperMaxLines: 3,
          ),
          validator: (value) => amountProblem(context, value),
        ),
        if (_offersDeposit)
          CheckboxListTile(
            value: _recordDeposit,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.bills_income_addToAccount(widget.accountName!)),
            onChanged: _busy ? null : (on) => setState(() => _recordDeposit = on ?? false),
          ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.bills_income_receive),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// Retire a source, asking for the last day it counts (ADR-0044): paychecks on or before it keep
/// counting, so retiring a job in January leaves December as it was. The date opens on today.
class RetireIncomeSheet extends ConsumerStatefulWidget {
  const RetireIncomeSheet({required this.source, super.key});

  final IncomeSource source;

  @override
  ConsumerState<RetireIncomeSheet> createState() => _RetireIncomeSheetState();
}

class _RetireIncomeSheetState extends ConsumerState<RetireIncomeSheet> {
  final _form = GlobalKey<FormState>();
  late CalendarDate _endDate = CalendarDate.of(ref.read(clockProvider)());
  AppError? _error;
  bool _busy = false;

  Future<void> _save() async {
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(billsWriterProvider).retireIncome(widget.source, _endDate);
      if (mounted) Navigator.of(context).pop(l.bills_income_retired);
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
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.bills_income_retireHeading(widget.source.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.bills_income_retireMessage),
        fieldGap,
        InkWell(
          onTap: () async {
            final picked = await showDatePicker(
              context: context,
              initialDate: _endDate.forPicker,
              firstDate: DateTime(1970),
              lastDate: DateTime(2100),
            );
            if (picked != null) setState(() => _endDate = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.bills_income_endDate,
              helperText: l.bills_income_endDateHint,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_endDate)),
          ),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.bills_retire),
        ),
        const OfflineNote(),
      ],
    );
  }
}
