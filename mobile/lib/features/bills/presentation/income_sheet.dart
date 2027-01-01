import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/bills/domain/requests.dart';
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// Hours per week, as the server bounds them: at most three digits and two decimal places.
final _hours = RegExp(r'^\d{1,3}(\.\d{1,2})?$');

/// Describe money arriving on a schedule (bills-and-income.md, "Income is a plan too").
///
/// **The amount is what arrives each time, not the month's total** — a fortnightly wage lands two
/// or three times and the server works the month out. **Hourly pay is a take-home rate and a
/// weekly hours range** (ADR-0044); the plan counts the low end. **Changed pay asks "from when?"**:
/// each paycheck uses the terms in effect on its date, so the months before keep theirs. There is
/// no "source of truth" control: a phone asserting its typed number was derived from history would
/// lie.
class IncomeSheet extends ConsumerStatefulWidget {
  const IncomeSheet({required this.accounts, required this.currency, this.source, super.key});

  final IncomeSource? source;
  final List<Account> accounts;
  final String currency;

  @override
  ConsumerState<IncomeSheet> createState() => _IncomeSheetState();
}

class _IncomeSheetState extends ConsumerState<IncomeSheet> {
  final _form = GlobalKey<FormState>();
  late final CalendarDate _today = CalendarDate.of(ref.read(clockProvider)());
  late final TextEditingController _name = TextEditingController(text: widget.source?.name ?? '');
  late bool _hourly = widget.source?.hourly ?? false;
  late final TextEditingController _amount = TextEditingController(
    text: widget.source == null || widget.source!.hourly ? '' : trimAmount(widget.source!.amount),
  );
  late final TextEditingController _rate = _figure(widget.source?.hourlyRate);
  late final TextEditingController _minHours = _figure(widget.source?.minHours);
  late final TextEditingController _maxHours = _figure(widget.source?.maxHours);
  late CalendarDate? _startDate = widget.source?.startDate;

  /// Null is "from the next paycheck"; a date is "from a date".
  CalendarDate? _effectiveFrom;
  late ScheduleForm _schedule = widget.source == null
      ? const ScheduleForm()
      : ScheduleForm.of(widget.source!.schedule);
  late String? _accountId = widget.source?.accountId;
  AppError? _error;
  bool _busy = false;

  static TextEditingController _figure(String? wire) =>
      TextEditingController(text: wire == null ? '' : trimAmount(wire));

  @override
  void dispose() {
    _name.dispose();
    _amount.dispose();
    _rate.dispose();
    _minHours.dispose();
    _maxHours.dispose();
    super.dispose();
  }

  IncomeForm get _value => IncomeForm(
    name: _name.text,
    amount: _amount.text,
    hourly: _hourly,
    hourlyRate: _rate.text,
    minHours: _minHours.text,
    maxHours: _maxHours.text,
    startDate: _startDate,
    effectiveFrom: _effectiveFrom,
    schedule: _schedule,
    accountId: _accountId,
  );

  /// Asked only when editing pay: a new source's terms have always applied.
  bool get _asksFromWhen {
    final source = widget.source;
    return source != null && payTermsChanged(source, _value);
  }

  Future<CalendarDate?> _pick(CalendarDate current) async {
    final picked = await showDatePicker(
      context: context,
      initialDate: current.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    return picked == null ? null : CalendarDate.of(picked);
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = _value;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final writer = ref.read(billsWriterProvider);
      final source = widget.source;
      if (source == null) {
        await writer.createIncome(form);
        if (mounted) Navigator.of(context).pop(l.bills_income_created);
      } else {
        final sent = await writer.updateIncome(source, form, _today);
        if (mounted) Navigator.of(context).pop(sent ? l.bills_income_updated : null);
      }
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String? _hoursProblem(BuildContext context, String? value) {
    final text = (value ?? '').trim();
    if (text.isEmpty) return context.l10n.validation_required;
    return _hours.hasMatch(text) ? null : context.l10n.validation_amount;
  }

  Widget _dateField({
    required String label,
    required String text,
    required VoidCallback onTap,
    String? hint,
    VoidCallback? onClear,
  }) => InkWell(
    onTap: onTap,
    child: InputDecorator(
      decoration: InputDecoration(
        labelText: label,
        helperText: hint,
        helperMaxLines: 3,
        suffixIcon: onClear == null
            ? const Icon(Icons.calendar_today_outlined)
            : IconButton(
                tooltip: MaterialLocalizations.of(context).deleteButtonTooltip,
                icon: const Icon(Icons.clear),
                onPressed: onClear,
              ),
      ),
      child: Text(text),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final open = widget.accounts.where((a) => !a.archived).toList();
    final accountId = _accountId;
    final startDate = _startDate;
    final effectiveFrom = _effectiveFrom;
    final oneTime = _schedule.kind == ScheduleKind.oneTime;
    return SheetFrame(
      title: widget.source == null ? l.bills_income_addTitle : l.bills_income_editTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _name,
          maxLength: 80,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(
            labelText: l.bills_income_name,
            helperText: l.bills_income_nameHint,
          ),
          validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
        ),
        fieldGap,
        Text(l.bills_income_payKind, style: Theme.of(context).textTheme.labelLarge),
        RadioGroup<bool>(
          groupValue: _hourly,
          onChanged: (next) => setState(() => _hourly = next ?? false),
          child: Column(
            children: [
              RadioListTile<bool>(
                value: false,
                contentPadding: EdgeInsetsDirectional.zero,
                title: Text(l.bills_income_payKind_FIXED),
              ),
              // One payment has no weeks of hours: the server refuses Hourly for one-time (#104).
              if (!oneTime)
                RadioListTile<bool>(
                  value: true,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.bills_income_payKind_HOURLY),
                ),
            ],
          ),
        ),
        if (oneTime)
          Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
            child: Text(
              l.bills_income_oneTimeFixed,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
            ),
          ),
        if (_hourly) ...[
          TextFormField(
            key: const ValueKey('income-rate'),
            controller: _rate,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            onChanged: (_) => setState(() {}),
            decoration: InputDecoration(
              labelText: l.bills_income_hourlyRate,
              // Take-home, said so: the budget needs what lands in the account, not gross pay.
              helperText: l.bills_income_hourlyRateHint(widget.currency),
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value),
          ),
          fieldGap,
          Text(l.bills_income_hours, style: Theme.of(context).textTheme.labelLarge),
          const SizedBox(height: SpaceTokens.s2),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: TextFormField(
                  key: const ValueKey('income-min-hours'),
                  controller: _minHours,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  onChanged: (_) => setState(() {}),
                  decoration: InputDecoration(labelText: l.bills_income_minHours),
                  validator: (value) => _hoursProblem(context, value),
                ),
              ),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(
                child: TextFormField(
                  key: const ValueKey('income-max-hours'),
                  controller: _maxHours,
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  onChanged: (_) => setState(() {}),
                  decoration: InputDecoration(labelText: l.bills_income_maxHours),
                  validator: (value) => _hoursProblem(context, value),
                ),
              ),
            ],
          ),
          const SizedBox(height: SpaceTokens.s1),
          Text(
            l.bills_income_hoursHint,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
          ),
        ] else
          TextFormField(
            key: const ValueKey('income-amount'),
            controller: _amount,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            onChanged: (_) => setState(() {}),
            decoration: InputDecoration(
              labelText: l.bills_income_amount,
              helperText: l.bills_income_amountHint(widget.currency),
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value),
          ),
        if (_asksFromWhen) ...[
          fieldGap,
          Text(l.bills_income_fromWhen, style: Theme.of(context).textTheme.labelLarge),
          RadioGroup<bool>(
            groupValue: effectiveFrom != null,
            onChanged: (dated) => setState(() => _effectiveFrom = dated ?? false ? _today : null),
            child: Column(
              children: [
                RadioListTile<bool>(
                  value: false,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.bills_income_fromNext),
                ),
                RadioListTile<bool>(
                  value: true,
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.bills_income_fromDate),
                ),
              ],
            ),
          ),
          if (effectiveFrom != null)
            _dateField(
              label: l.bills_income_fromDate,
              text: context.date(effectiveFrom),
              hint: l.bills_income_fromWhenHint,
              onTap: () async {
                final picked = await _pick(effectiveFrom);
                if (picked != null) setState(() => _effectiveFrom = picked);
              },
            )
          else
            Text(
              l.bills_income_fromWhenHint,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink2),
            ),
        ],
        fieldGap,
        ScheduleFields(
          heading: l.bills_income_schedule,
          value: _schedule,
          income: true,
          onChanged: (next) => setState(() {
            _schedule = next;
            if (next.kind == ScheduleKind.oneTime) _hourly = false;
          }),
        ),
        // The date is a one-time source's own start, and the first payday is the start of one every
        // few months, so neither asks for a start date.
        if (!oneTime && _schedule.kind != ScheduleKind.everyNMonths) ...[
          fieldGap,
          _dateField(
            label: l.bills_income_startDate,
            text: startDate == null ? '' : context.date(startDate),
            hint: l.bills_income_startDateHint,
            onTap: () async {
              final picked = await _pick(startDate ?? _today);
              if (picked != null) setState(() => _startDate = picked);
            },
            onClear: startDate == null ? null : () => setState(() => _startDate = null),
          ),
        ],
        fieldGap,
        DropdownButtonFormField<String?>(
          initialValue: accountId,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.bills_income_account),
          items: [
            DropdownMenuItem<String?>(child: Text(l.bills_income_noAccount)),
            for (final a in open) DropdownMenuItem<String?>(value: a.id, child: Text(a.name)),
            // A source landing in an account since archived keeps it, and is not changed by an
            // edit that does not touch it.
            if (accountId != null && open.every((a) => a.id != accountId))
              DropdownMenuItem<String?>(
                value: accountId,
                child: Text(widget.source?.accountName ?? ''),
              ),
          ],
          onChanged: (id) => setState(() => _accountId = id),
        ),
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
