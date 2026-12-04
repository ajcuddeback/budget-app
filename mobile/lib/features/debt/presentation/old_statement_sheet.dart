import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Add an old statement: what the debt owed on an earlier date (debt-plan.md, "Old statements").
///
/// It extends the debt's history and **never changes today's balance or the plan** — the sheet says
/// so, because "add a balance" reads as "change the balance". The amount stays a string from the
/// keystroke to the server (ADR-0006), and the date rules mirror the server's so a person hears
/// about a mistake before a round trip; the server still decides, and what it refuses is said in
/// words (`past-balance-limit-reached`, `debt-balance-from-account`, a field it did not accept).
class OldStatementSheet extends ConsumerStatefulWidget {
  const OldStatementSheet({required this.debt, super.key});

  final Debt debt;

  @override
  ConsumerState<OldStatementSheet> createState() => _OldStatementSheetState();
}

class _OldStatementSheetState extends ConsumerState<OldStatementSheet> {
  final _form = GlobalKey<FormState>();
  final _balance = TextEditingController();
  CalendarDate? _date;
  AppError? _error;
  Set<String> _refused = const {};
  bool _busy = false;

  late final CalendarDate _today = CalendarDate.of(ref.read(clockProvider)());

  @override
  void dispose() {
    _balance.dispose();
    super.dispose();
  }

  Future<void> _pick() async {
    final latest = latestStatement(widget.debt.anchorDate, _today);
    final picked = await showDatePicker(
      context: context,
      initialDate: (_date ?? latest).forPicker,
      firstDate: earliestStatement.forPicker,
      lastDate: latest.forPicker,
    );
    if (picked != null) {
      setState(() {
        _date = CalendarDate.of(picked);
        _refused = _refused.difference({'date'});
      });
      _form.currentState?.validate();
    }
  }

  String? _dateProblem() {
    final l = context.l10n;
    if (_refused.contains('date')) return l.validation_server;
    return switch (statementDateProblem(
      _date,
      currentBalanceOn: widget.debt.anchorDate,
      today: _today,
    )) {
      StatementDateProblem.required => l.debt_oldStatement_error_dateRequired,
      StatementDateProblem.tooEarly => l.debt_oldStatement_error_dateTooEarly,
      StatementDateProblem.future => l.debt_oldStatement_error_dateFuture,
      StatementDateProblem.tooLate => l.debt_oldStatement_error_dateTooLate,
      null => null,
    };
  }

  Future<void> _save() async {
    final date = _date;
    if (_busy || !(_form.currentState?.validate() ?? false) || date == null) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
      _refused = const {};
    });
    try {
      await ref
          .read(debtWriterProvider)
          .addPastBalance(widget.debt, PastBalanceForm(date: date, balance: _balance.text));
      if (mounted) Navigator.of(context).pop(l.debt_balances_added(context.date(date)));
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) {
        setState(() {
          _error = error;
          _refused = error.fields.toSet();
        });
        _form.currentState?.validate();
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final debt = widget.debt;
    return SheetFrame(
      title: l.debt_oldStatement_title(debt.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.debt_oldStatement_lede(debt.name)),
        fieldGap,
        // Keyed: the error banner is inserted above the fields when a save is refused, and a field
        // that moved down the list would be rebuilt without the sentence the server just earned it.
        FormField<CalendarDate>(
          key: const ValueKey('statement-date'),
          validator: (_) => _dateProblem(),
          builder: (field) => Semantics(
            button: true,
            label: l.debt_oldStatement_date,
            child: InkWell(
              onTap: _busy ? null : _pick,
              child: InputDecorator(
                decoration: InputDecoration(
                  labelText: l.debt_oldStatement_date,
                  helperText: l.debt_oldStatement_dateHint(context.date(debt.anchorDate)),
                  helperMaxLines: 3,
                  errorText: field.errorText,
                  suffixIcon: const Icon(Icons.calendar_today_outlined),
                ),
                child: Text(_date == null ? '' : context.date(_date!)),
              ),
            ),
          ),
        ),
        fieldGap,
        TextFormField(
          key: const ValueKey('statement-balance'),
          controller: _balance,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          onChanged: (_) {
            if (_refused.contains('balance')) {
              setState(() => _refused = _refused.difference({'balance'}));
            }
          },
          decoration: InputDecoration(
            labelText: l.debt_oldStatement_balance,
            helperText: l.debt_oldStatement_balanceHint,
            helperMaxLines: 3,
          ),
          validator: (value) =>
              _refused.contains('balance') ? l.validation_server : amountProblem(context, value),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.debt_oldStatement_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
